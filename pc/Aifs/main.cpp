#include <QGuiApplication>
#include <QQmlApplicationEngine>
#include <QQmlContext>
#include <QQuickStyle>
#include <QIcon>
#include <QFile>
#include <QDateTime>
#include <QDir>
#include <QFileInfo>
#include <QMutex>
#include <QWaitCondition>
#include <QDeadlineTimer>
#include <QTimer>
#include <QTextStream>
#include <QSettings>
#include <QRandomGenerator>
#include <QStandardPaths>
#include <QDirIterator>
#include <QWindow>
#include <thread>
#include <utility>
#include <atomic>
#include <chrono>
#include <csignal>
#include <cstdio>
#include <cstring>
#ifdef Q_OS_WIN
#include <windows.h>
#include <tlhelp32.h>
#include <shellapi.h>
#include <shlobj.h>
#include <objbase.h>
#pragma comment(lib, "ole32.lib")
#pragma comment(lib, "shell32.lib")
#pragma comment(lib, "uuid.lib")
#endif
#include "videoplayer.h"
// #include "webrtcclient.h"  // ⭐ 废弃，改用 GstPlayer WebRTCBin
#include "capturemanager.h"
#include "slowmotionplayer.h"
#include "imageprovider.h"
#include "eventbus.h"
#include "gpupipeline.h"
#include "gstplayer.h"
#include "httpclient.h"
#include "websocketclient.h"
#include "rcbackend.h"
#include "rcframesource.h"
#include "screengrab.h"
#include "rcinputarea.h"
#include "netproxy.h"
#include <QJsonDocument>
#include <QJsonObject>
#include <QProcess>
#include "shortcutstore.h"
#include "qrcodegenerator.h"
#include "autoupdater.h"
#include "p2ploguploader.h"
#include "gzlog.h"
#include "rchostservice.h"   // remote control: this PC being controlled (works without login)
#include "zjcinstaller.h"   // ⭐ zjc_worker 分离后按需下载安装 + 上报
#include "guardinstaller.h" // ⭐ 网络守护：netdiag --guard 装成开机自启系统任务

// ⭐ Qt WebEngine（Chromium 内核）—— 仅当 CMake 检测到 WebEngine 时启用（HAVE_WEBENGINE）
#ifdef HAVE_WEBENGINE
#include <QtWebEngineQuick/QtWebEngineQuick>
#include "kernelbridge.h"
#include "webframesource.h"   // ⭐ 网页内核截图/慢放帧源
#endif

// GStreamer
#include <gst/gst.h>

// 全局日志文件
static QFile *g_logFile = nullptr;

// ⭐ §23.11 P0-2：phoenix 日志写盘异步化。
//   旧实现在调用线程（多为 GUI 主线程）同步 write+flush——磁盘忙时（恰逢 H264 支路
//   每 12s 的大块写盘）一次 flush 可挂主线程近 1 秒，就是「渲=0 队列堆 30+」的冻结源。
//   现 handler 只把行推入内存队列立即返回，后台专职线程批量写文件+flush。
static QMutex g_logQueueMutex;
static QWaitCondition g_logQueueCond;
static QStringList g_logQueue;
static bool g_logThreadStop = false;
static std::thread *g_logThread = nullptr;

// 后台日志写线程：批量取队列 → 写 stderr + 文件（磁盘阻塞只影响本线程）
static void logWriterLoop()
{
    for (;;) {
        QStringList batch;
        {
            QMutexLocker lock(&g_logQueueMutex);
            while (g_logQueue.isEmpty() && !g_logThreadStop) {
                g_logQueueCond.wait(&g_logQueueMutex, QDeadlineTimer(200));
            }
            batch.swap(g_logQueue);
            if (batch.isEmpty() && g_logThreadStop) {
                return;
            }
        }
        QByteArray blob;
        blob.reserve(batch.size() * 128);
        for (const QString &line : std::as_const(batch)) {
            blob += line.toUtf8();
        }
        fwrite(blob.constData(), 1, static_cast<size_t>(blob.size()), stderr);
        fflush(stderr);
        if (g_logFile && g_logFile->isOpen()) {
            g_logFile->write(blob);
            g_logFile->flush();
        }
    }
}

static void startLogWriterThread()
{
    if (!g_logThread) {
        g_logThreadStop = false;
        g_logThread = new std::thread(logWriterLoop);
    }
}

// 停止日志线程并冲刷剩余日志（程序退出/Fatal 前调用）
static void stopLogWriterThread()
{
    if (!g_logThread) return;
    {
        QMutexLocker lock(&g_logQueueMutex);
        g_logThreadStop = true;
    }
    g_logQueueCond.wakeAll();
    g_logThread->join();
    delete g_logThread;
    g_logThread = nullptr;
}

// 自定义日志处理函数 - 入队即返回（不在调用线程碰磁盘）
void customMessageHandler(QtMsgType type, const QMessageLogContext &context, const QString &msg)
{
    QString timestamp = QDateTime::currentDateTime().toString("yyyy-MM-dd hh:mm:ss.zzz");
    QString typeStr;
    
    switch (type) {
        case QtDebugMsg:    typeStr = "DEBUG"; break;
        case QtInfoMsg:     typeStr = "INFO "; break;
        case QtWarningMsg:  typeStr = "WARN "; break;
        case QtCriticalMsg: typeStr = "ERROR"; break;
        case QtFatalMsg:    typeStr = "FATAL"; break;
    }
    
    QString logLine = QString("[%1] [%2] %3\n").arg(timestamp, typeStr, msg);
    
    {
        QMutexLocker lock(&g_logQueueMutex);
        g_logQueue.append(logLine);
    }
    g_logQueueCond.wakeOne();
    
    // Fatal：排干队列（后台线程负责真正落盘）后中止
    if (type == QtFatalMsg) {
        stopLogWriterThread();
        abort();
    }
}

// ⭐ §23.12 冻结取证看门狗：把「渲=0 主线程冻结」的来源一锤定音。
//   三件套：主线程 100ms 心跳（QTimer 写原子时间戳）+ 后台纯睡眠参照线程（不碰磁盘/锁）
//   + 看门狗线程。主线程心跳断 >500ms = 冻结；恢复后比对参照线程同窗是否也停：
//   都停 = 整机/整进程停顿（磁盘IO风暴/杀毒/远控/换页，应用代码无关）；
//   只有主线程停 = 应用内同步阻塞（需进一步抓主线程栈）。
//   结果写 freeze_diag.txt（Append）+ qWarning + P2P 日志上报。
static std::atomic<qint64> g_mainHeartbeatMs{0};
static std::atomic<qint64> g_refHeartbeatMs{0};
static std::atomic<bool> g_watchdogStop{false};
static std::thread *g_refThread = nullptr;
static std::thread *g_watchdogThread = nullptr;

void updateMainHeartbeat()
{
    g_mainHeartbeatMs.store(QDateTime::currentMSecsSinceEpoch());
}

#ifdef Q_OS_WIN
// ⭐ §23.13 冻结时主线程栈捕获（定位「应用内同步调用堵主线程」的具体函数）。
//   安全套路：SuspendThread → GetThreadContext → 仅 memcpy 拷 RSP 起 32KB 栈内存 → ResumeThread。
//   挂起窗口内零分配/零锁（若在挂起窗口调 dbghelp/malloc，对方若正持堆锁会整程序死锁）；
//   符号解析放在恢复之后离线做（dbghelp 只在看门狗线程用，天然串行）。
#include <dbghelp.h>
#pragma comment(lib, "dbghelp.lib")

// 闪退取证：任意线程未处理异常 / abort → exe 目录 crash\ 写 Phoenix_时间.dmp + .txt（异常码、出事模块）。
//   崩溃时堆可能已坏：这里只用栈上缓冲 + Win32 API，不碰 Qt / 日志线程。
static wchar_t g_crashDir[MAX_PATH] = {0};
static volatile LONG g_crashWritten = 0;
static wchar_t g_qqjtPath[MAX_PATH] = {0};      // qqjt.txt：崩溃位置也补一份进去，和 Q 键抓拍的步骤放在一起看
static volatile LONG g_qqjtWritten = 0;

static void appendText(HANDLE f, const char *text, int n)
{
    DWORD w = 0;
    if (f != INVALID_HANDLE_VALUE && n > 0) WriteFile(f, text, (DWORD)n, &w, nullptr);
}

// 出事的地方一层层是谁调的：模块名+偏移，对着 Phoenix.pdb 能查到哪一行。不分配内存
static void appendStack(HANDLE f, const CONTEXT *crashed)
{
#ifdef _M_X64
    __try {
        CONTEXT ctx = *crashed;
        for (int i = 0; i < 40 && ctx.Rip; ++i) {
            HMODULE hm = nullptr;
            char mod[MAX_PATH] = "?";
            if (GetModuleHandleExA(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                                   (LPCSTR)ctx.Rip, &hm)) {
                GetModuleFileNameA(hm, mod, MAX_PATH);
            }
            const char *name = strrchr(mod, '\\');
            char line[MAX_PATH + 64];
            appendText(f, line, sprintf_s(line, "    #%02d %s+0x%llX\r\n", i, name ? name + 1 : mod,
                                          hm ? (unsigned long long)(ctx.Rip - (DWORD64)hm) : (unsigned long long)ctx.Rip));
            DWORD64 base = 0;
            PRUNTIME_FUNCTION fn = RtlLookupFunctionEntry(ctx.Rip, &base, nullptr);
            if (fn) {
                void *handlerData = nullptr;
                DWORD64 frame = 0;
                RtlVirtualUnwind(UNW_FLAG_NHANDLER, base, ctx.Rip, fn, &ctx, &handlerData, &frame, nullptr);
            } else {                                    // 没有栈信息的小函数，或者跳到了空地址：返回地址就在栈顶
                ctx.Rip = *(DWORD64 *)ctx.Rsp;
                ctx.Rsp += 8;
            }
        }
    } __except (EXCEPTION_EXECUTE_HANDLER) {            // 栈坏了，能写几层算几层
    }
#else
    (void)f;
    (void)crashed;
#endif
}

static void writeQqjtCrash(EXCEPTION_POINTERS *ep, const char *why)
{
    if (!g_qqjtPath[0] || InterlockedExchange(&g_qqjtWritten, 1) != 0) return;
    HANDLE f = CreateFileW(g_qqjtPath, FILE_APPEND_DATA, FILE_SHARE_READ | FILE_SHARE_WRITE, nullptr, OPEN_ALWAYS,
                           FILE_ATTRIBUTE_NORMAL, nullptr);
    if (f == INVALID_HANDLE_VALUE) return;
    SYSTEMTIME st;
    GetLocalTime(&st);
    const EXCEPTION_RECORD *rec = ep ? ep->ExceptionRecord : nullptr;
    const bool access = rec && rec->ExceptionCode == EXCEPTION_ACCESS_VIOLATION && rec->NumberParameters >= 2;
    char line[256];
    appendText(f, line, sprintf_s(line, "[%02d-%02d %02d:%02d:%02d.%03d] T%lu !!!!! CRASH %s code=0x%08lX addr=%p %s%p\r\n",
                                  st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond, st.wMilliseconds,
                                  (unsigned long)GetCurrentThreadId(), why, (unsigned long)(rec ? rec->ExceptionCode : 0),
                                  rec ? rec->ExceptionAddress : nullptr,
                                  !access ? "" : rec->ExceptionInformation[0] == 1 ? "write " : "read ",
                                  access ? (void *)rec->ExceptionInformation[1] : nullptr));
    if (ep) {
        appendStack(f, ep->ContextRecord);
    } else {
        CONTEXT here;
        RtlCaptureContext(&here);
        appendStack(f, &here);
    }
    CloseHandle(f);
}

// 堆被写坏时 Windows 直接结束程序，走不到下面的 phoenixUnhandledFilter，只能在这里先记一笔。别的异常不管
static LONG CALLBACK heapCorruptionHandler(EXCEPTION_POINTERS *ep)
{
    if (ep->ExceptionRecord->ExceptionCode == 0xC0000374) writeQqjtCrash(ep, "heap-corruption");
    return EXCEPTION_CONTINUE_SEARCH;
}

static void writeCrashFiles(EXCEPTION_POINTERS *ep, const char *why)
{
    writeQqjtCrash(ep, why);                            // 先写这份小的：写转储可能卡住
    if (!g_crashDir[0] || InterlockedExchange(&g_crashWritten, 1) != 0) return;
    SYSTEMTIME st;
    GetLocalTime(&st);
    wchar_t dmpPath[MAX_PATH], txtPath[MAX_PATH];
    swprintf_s(dmpPath, L"%s\\Phoenix_%04d%02d%02d_%02d%02d%02d.dmp", g_crashDir,
               st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond);
    swprintf_s(txtPath, L"%s\\Phoenix_%04d%02d%02d_%02d%02d%02d.txt", g_crashDir,
               st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond);

    HANDLE f = CreateFileW(dmpPath, GENERIC_WRITE, 0, nullptr, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (f != INVALID_HANDLE_VALUE) {
        MINIDUMP_EXCEPTION_INFORMATION mei;
        mei.ThreadId = GetCurrentThreadId();
        mei.ExceptionPointers = ep;
        mei.ClientPointers = FALSE;
        MiniDumpWriteDump(GetCurrentProcess(), GetCurrentProcessId(), f,
                          (MINIDUMP_TYPE)(MiniDumpWithIndirectlyReferencedMemory | MiniDumpWithThreadInfo
                                          | MiniDumpWithUnloadedModules),
                          ep ? &mei : nullptr, nullptr, nullptr);
        CloseHandle(f);
    }

    const DWORD code = ep ? ep->ExceptionRecord->ExceptionCode : 0;
    void *addr = ep ? ep->ExceptionRecord->ExceptionAddress : nullptr;
    char mod[MAX_PATH] = "?";
    HMODULE hm = nullptr;
    if (addr && GetModuleHandleExA(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                                   (LPCSTR)addr, &hm)) {
        GetModuleFileNameA(hm, mod, MAX_PATH);
    }
    char line[1024];
    const int n = sprintf_s(line, "%04d-%02d-%02d %02d:%02d:%02d %s code=0x%08lX addr=%p module=%s offset=0x%llX thread=%lu\r\n",
                            st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond, why,
                            (unsigned long)code, addr, mod,
                            hm ? (unsigned long long)((const char *)addr - (const char *)hm) : 0ull,
                            (unsigned long)GetCurrentThreadId());
    HANDLE t = CreateFileW(txtPath, GENERIC_WRITE, 0, nullptr, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (t != INVALID_HANDLE_VALUE) {
        DWORD w = 0;
        if (n > 0) WriteFile(t, line, (DWORD)n, &w, nullptr);
        CloseHandle(t);
    }
}

static LONG WINAPI phoenixUnhandledFilter(EXCEPTION_POINTERS *ep)
{
    writeCrashFiles(ep, "unhandled-exception");
    return EXCEPTION_CONTINUE_SEARCH;
}

static void phoenixAbortHandler(int)
{
    writeCrashFiles(nullptr, "abort");
}

static void installCrashHandler(const QString &appDir)
{
    QDir crashDir(appDir + "/crash");
    crashDir.mkpath(".");
    const QString native = QDir::toNativeSeparators(crashDir.absolutePath());
    if (native.size() >= MAX_PATH - 40) return;
    native.toWCharArray(g_crashDir);
    g_crashDir[native.size()] = 0;
    const QString qqjt = QDir::toNativeSeparators(appDir + "/qqjt.txt");
    if (qqjt.size() < MAX_PATH) {
        qqjt.toWCharArray(g_qqjtPath);
        g_qqjtPath[qqjt.size()] = 0;
    }
    AddVectoredExceptionHandler(0, heapCorruptionHandler);
    SetUnhandledExceptionFilter(phoenixUnhandledFilter);
    signal(SIGABRT, phoenixAbortHandler);
    // dmp 只留最近 5 个（每个几 MB~几十 MB）
    const QFileInfoList dumps = crashDir.entryInfoList({"Phoenix_*.dmp"}, QDir::Files, QDir::Time);
    for (int i = 5; i < dumps.size(); ++i) QFile::remove(dumps[i].absoluteFilePath());
}

static HANDLE g_mainThreadHandle = nullptr;   // 主线程句柄（main() 里 DuplicateHandle 得到）
static constexpr int STACK_SNAP_BYTES = 32 * 1024;
static quint8 g_stackSnapBuf[STACK_SNAP_BYTES];
static DWORD64 g_snapRip = 0, g_snapRsp = 0;
static int g_snapBytes = 0;
static bool g_snapValid = false;

// 挂起主线程拍一份原始栈（只 memcpy，不解析）。
static void captureMainThreadStackRaw()
{
    g_snapValid = false;
    if (!g_mainThreadHandle) return;
    if (SuspendThread(g_mainThreadHandle) == (DWORD)-1) return;

    CONTEXT ctx;
    ZeroMemory(&ctx, sizeof(ctx));
    ctx.ContextFlags = CONTEXT_CONTROL | CONTEXT_INTEGER;
    if (GetThreadContext(g_mainThreadHandle, &ctx)) {
#ifdef _M_X64
        g_snapRip = ctx.Rip;
        g_snapRsp = ctx.Rsp;
#else
        g_snapRip = ctx.Eip;
        g_snapRsp = ctx.Esp;
#endif
        // 用 VirtualQuery 夹取可读范围后 memcpy（栈顶向高地址方向拷）
        MEMORY_BASIC_INFORMATION mbi;
        SIZE_T want = STACK_SNAP_BYTES;
        if (VirtualQuery(reinterpret_cast<LPCVOID>(g_snapRsp), &mbi, sizeof(mbi)) == sizeof(mbi)
            && (mbi.State & MEM_COMMIT)) {
            const DWORD64 regionEnd = reinterpret_cast<DWORD64>(mbi.BaseAddress) + mbi.RegionSize;
            const DWORD64 avail = regionEnd > g_snapRsp ? (regionEnd - g_snapRsp) : 0;
            if (avail < want) want = static_cast<SIZE_T>(avail);
            if (want > 0) {
                memcpy(g_stackSnapBuf, reinterpret_cast<const void*>(g_snapRsp), want);
                g_snapBytes = static_cast<int>(want);
                g_snapValid = true;
            }
        }
    }
    ResumeThread(g_mainThreadHandle);
}

// 恢复后离线解析快照：RIP + 栈里疑似返回地址（落在任意已加载模块代码里的 qword）。
static QString resolveFrozenStack()
{
    if (!g_snapValid) return QStringLiteral("(栈快照捕获失败)");

    static bool symInited = false;
    if (!symInited) {
        // SYMOPT_LOAD_LINES：Phoenix.pdb 在场时能给出 源文件:行号（§23.14）
        SymSetOptions(SYMOPT_DEFERRED_LOADS | SYMOPT_UNDNAME | SYMOPT_LOAD_LINES);
        SymInitialize(GetCurrentProcess(), nullptr, TRUE);
        symInited = true;
    }

    auto describe = [](DWORD64 addr) -> QString {
        // 模块名 + RVA
        HMODULE mod = nullptr;
        QString modStr = QStringLiteral("?");
        if (GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS
                               | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                               reinterpret_cast<LPCWSTR>(addr), &mod) && mod) {
            wchar_t path[MAX_PATH];
            if (GetModuleFileNameW(mod, path, MAX_PATH)) {
                modStr = QFileInfo(QString::fromWCharArray(path)).fileName();
            }
            modStr += QString("+0x%1").arg(addr - reinterpret_cast<DWORD64>(mod), 0, 16);
        } else {
            return QString();  // 不在任何模块内 → 不是代码地址
        }
        // 符号名（系统/Qt DLL 有导出符号；Phoenix.exe 需 PDB 在 exe 同级）。
        // §23.14 修复：必须用显式 W 版——UNICODE 工程里 SymFromAddr 可能映射到宽版，
        // 返回 UTF-16 却按 char* 读会在第 2 字节(0) 截断，符号只剩首字母（Z/W/Q/N/R）。
        alignas(SYMBOL_INFOW) char symBuf[sizeof(SYMBOL_INFOW) + 256 * sizeof(WCHAR)] = {};
        SYMBOL_INFOW *sym = reinterpret_cast<SYMBOL_INFOW*>(symBuf);
        sym->SizeOfStruct = sizeof(SYMBOL_INFOW);
        sym->MaxNameLen = 255;
        DWORD64 disp = 0;
        if (SymFromAddrW(GetCurrentProcess(), addr, &disp, sym)) {
            QString out = modStr + QStringLiteral("!") + QString::fromWCharArray(sym->Name)
                          + QString("+0x%1").arg(disp, 0, 16);
            // PDB 在场时补 源文件:行号（直接定位到函数内具体语句）
            IMAGEHLP_LINEW64 lineInfo;
            ZeroMemory(&lineInfo, sizeof(lineInfo));
            lineInfo.SizeOfStruct = sizeof(lineInfo);
            DWORD lineDisp = 0;
            if (SymGetLineFromAddrW64(GetCurrentProcess(), addr, &lineDisp, &lineInfo)) {
                out += QString(" [%1:%2]")
                       .arg(QFileInfo(QString::fromWCharArray(lineInfo.FileName)).fileName())
                       .arg(lineInfo.LineNumber);
            }
            return out;
        }
        return modStr;
    };

    QStringList frames;
    const QString ripDesc = describe(g_snapRip);
    frames << QStringLiteral("  [RIP] ") + (ripDesc.isEmpty() ? QString("0x%1(非模块)").arg(g_snapRip, 0, 16) : ripDesc);

    const int qwords = g_snapBytes / 8;
    const quint64 *stack = reinterpret_cast<const quint64*>(g_stackSnapBuf);
    int found = 0;
    for (int i = 0; i < qwords && found < 14; i++) {
        const quint64 v = stack[i];
        if (v < 0x10000 || v > 0x7FFFFFFFFFFFULL) continue;  // 明显不是用户态代码地址
        const QString d = describe(v);
        if (!d.isEmpty()) {
            frames << QStringLiteral("  [+0x") + QString::number(i * 8, 16) + QStringLiteral("] ") + d;
            found++;
        }
    }
    return frames.join(QStringLiteral("\n"));
}
#else
static void captureMainThreadStackRaw() {}
static QString resolveFrozenStack() { return QString(); }
#endif

static void freezeDiagWrite(const QString &line)
{
    static bool headerWritten = false;
    QFile f(QCoreApplication::applicationDirPath() + "/freeze_diag.txt");
    if (f.open(QIODevice::WriteOnly | QIODevice::Append | QIODevice::Text)) {
        QTextStream ts(&f);
        if (!headerWritten) {
            ts << "\n===== [" << QDateTime::currentDateTime().toString("yyyy-MM-dd hh:mm:ss")
               << "] 冻结取证会话开始（判定说明：后台心跳同窗也停=整机停顿；后台正常=应用内主线程阻塞）=====\n";
            headerWritten = true;
        }
        ts << line << "\n";
    }
}

static void startFreezeWatchdog()
{
    const qint64 now = QDateTime::currentMSecsSinceEpoch();
    g_mainHeartbeatMs.store(now);
    g_refHeartbeatMs.store(now);

    // 参照线程：只睡眠+写时间戳，不碰任何磁盘/锁。若它也停 = 整个进程被挂起。
    g_refThread = new std::thread([]() {
        while (!g_watchdogStop.load()) {
            std::this_thread::sleep_for(std::chrono::milliseconds(100));
            g_refHeartbeatMs.store(QDateTime::currentMSecsSinceEpoch());
        }
    });

    g_watchdogThread = new std::thread([]() {
        bool inFreeze = false;
        qint64 freezeStartMs = 0;
        qint64 maxRefGap = 0;
        qint64 maxSelfGap = 0;
        qint64 lastPoll = QDateTime::currentMSecsSinceEpoch();
        // §23.13：冻结期间的主线程栈样本（最多 3 份，间隔 ≥400ms）
        QStringList stackSamples;
        qint64 lastStackSampleMs = 0;
        while (!g_watchdogStop.load()) {
            std::this_thread::sleep_for(std::chrono::milliseconds(100));
            const qint64 pollNow = QDateTime::currentMSecsSinceEpoch();
            const qint64 selfGap = pollNow - lastPoll;
            lastPoll = pollNow;
            const qint64 mainAge = pollNow - g_mainHeartbeatMs.load();
            const qint64 refAge = pollNow - g_refHeartbeatMs.load();

            if (!inFreeze) {
                if (mainAge > 500) {
                    inFreeze = true;
                    freezeStartMs = g_mainHeartbeatMs.load();
                    maxRefGap = refAge;
                    maxSelfGap = selfGap;
                    stackSamples.clear();
                    // §23.13：立即拍第一份主线程栈（挂起→memcpy→恢复，解析在恢复后做）
                    captureMainThreadStackRaw();
                    stackSamples << resolveFrozenStack();
                    lastStackSampleMs = pollNow;
                }
            } else {
                maxRefGap = qMax(maxRefGap, refAge);
                maxSelfGap = qMax(maxSelfGap, selfGap);
                if (mainAge >= 300 && stackSamples.size() < 3
                    && pollNow - lastStackSampleMs >= 400) {
                    captureMainThreadStackRaw();
                    stackSamples << resolveFrozenStack();
                    lastStackSampleMs = pollNow;
                }
                if (mainAge < 300) {
                    // 冻结结束，出报告
                    inFreeze = false;
                    const qint64 durMs = pollNow - freezeStartMs;
                    const bool wholeProcess = (maxRefGap > 400 || maxSelfGap > 400);
                    const QString verdict = wholeProcess
                        ? QStringLiteral("整机/整进程停顿(后台线程同窗也停) → 查磁盘IO风暴/杀毒扫描/远控软件/内存换页，与应用代码无关")
                        : QStringLiteral("仅主线程阻塞(后台线程正常) → 应用内同步调用堵住主线程");
                    QString line = QString("[%1] 主线程冻结 %2ms | 后台心跳最大间隔=%3ms 看门狗自身最大间隔=%4ms | 判定: %5")
                        .arg(QDateTime::currentDateTime().toString("hh:mm:ss.zzz"))
                        .arg(durMs).arg(maxRefGap).arg(maxSelfGap).arg(verdict);
                    for (int s = 0; s < stackSamples.size(); s++) {
                        line += QString("\n  --- 冻结时主线程栈样本 #%1 ---\n%2")
                            .arg(s + 1).arg(stackSamples[s]);
                    }
                    freezeDiagWrite(line);
                    qWarning().noquote() << "🧊 [freeze]" << line;
                    P2PLogUploader::instance()->append(QStringLiteral("pc-gstream-p2p"),
                                                       QStringLiteral("[freeze] ") + line);
                    stackSamples.clear();
                }
            }
        }
    });
}

static void stopFreezeWatchdog()
{
    g_watchdogStop.store(true);
    if (g_refThread) { g_refThread->join(); delete g_refThread; g_refThread = nullptr; }
    if (g_watchdogThread) { g_watchdogThread->join(); delete g_watchdogThread; g_watchdogThread = nullptr; }
}

// ⭐ 清理 frames 目录（启动、退出、切换账号时调用）
void clearFramesDirectory()
{
    QString framesDir = QCoreApplication::applicationDirPath() + "/captures/frames";
    QDir dir(framesDir);
    
    if (!dir.exists()) {
        qDebug() << "🗑️ frames 目录不存在，无需清理";
        return;
    }
    
    QStringList files = dir.entryList(QStringList() << "*.jpg" << "*.jpeg" << "*.h264", QDir::Files);
    int count = files.count();
    
    for (const QString &file : files) {
        dir.remove(file);
    }
    
    qDebug() << "🗑️ 清理 frames 目录:" << framesDir << "删除" << count << "个文件";
}

// ⭐ 子进程名称（守护进程）
static const char *ZJC_WORKER_NAME = "zjc_worker.exe";

// ⭐ 终止所有同名子进程
void killSubprocess(const char *processName)
{
#ifdef Q_OS_WIN
    HANDLE hSnapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (hSnapshot == INVALID_HANDLE_VALUE) return;

    PROCESSENTRY32W pe;
    pe.dwSize = sizeof(pe);

    QString targetName = QString::fromLocal8Bit(processName);

    if (Process32FirstW(hSnapshot, &pe)) {
        do {
            QString exeName = QString::fromWCharArray(pe.szExeFile);
            if (exeName.compare(targetName, Qt::CaseInsensitive) == 0) {
                HANDLE hProcess = OpenProcess(PROCESS_TERMINATE, FALSE, pe.th32ProcessID);
                if (hProcess) {
                    TerminateProcess(hProcess, 0);
                    CloseHandle(hProcess);
                    fprintf(stderr, "[SubProcess] Terminated %s (PID: %lu)\n",
                            processName, pe.th32ProcessID);
                }
            }
        } while (Process32NextW(hSnapshot, &pe));
    }
    CloseHandle(hSnapshot);
#endif
}

// ⭐ 启动子进程（分离模式，主程序退出后继续运行）
void launchSubprocess(const QString &appDir, const char *processName)
{
#ifdef Q_OS_WIN
    QString exePath = appDir + "/" + QString::fromLocal8Bit(processName);
    // 转为原生路径
    QString nativePath = QDir::toNativeSeparators(exePath);

    STARTUPINFOW si;
    PROCESS_INFORMATION pi;
    ZeroMemory(&si, sizeof(si));
    si.cb = sizeof(si);
    si.dwFlags = STARTF_USESHOWWINDOW;
    si.wShowWindow = SW_HIDE;  // 隐藏窗口
    ZeroMemory(&pi, sizeof(pi));

    // 使用 CREATE_NEW_PROCESS_GROUP | DETACHED_PROCESS 让子进程独立运行
    std::wstring wPath = nativePath.toStdWString();
    BOOL ok = CreateProcessW(
        wPath.c_str(),    // 可执行文件路径
        NULL,             // 命令行参数
        NULL, NULL,       // 安全属性
        FALSE,            // 不继承句柄
        CREATE_NEW_PROCESS_GROUP | DETACHED_PROCESS,
        NULL,             // 使用父进程环境
        QDir::toNativeSeparators(appDir).toStdWString().c_str(),  // 工作目录
        &si, &pi
    );

    if (ok) {
        fprintf(stderr, "[SubProcess] Launched %s (PID: %lu)\n",
                processName, pi.dwProcessId);
        CloseHandle(pi.hThread);
        CloseHandle(pi.hProcess);
    } else {
        fprintf(stderr, "[SubProcess] Failed to launch %s (error: %lu)\n",
                processName, GetLastError());
    }
#endif
}

// ⭐ 早期诊断日志（Qt 日志系统初始化前使用）
static QFile *g_earlyLogFile = nullptr;

void earlyLog(const char *msg) {
    fprintf(stderr, "%s\n", msg);
    fflush(stderr);
    if (g_earlyLogFile && g_earlyLogFile->isOpen()) {
        g_earlyLogFile->write(msg);
        g_earlyLogFile->write("\n");
        g_earlyLogFile->flush();
    }
}

#ifdef Q_OS_WIN
// ============================================================================
// 自启项 / 快捷方式维护。§93d 的主进程随机改名 8.6.3 起已取消（见 restoreFixedExeNameWin），
//   这些函数留着把老机器上随机名留下的入口指回 Phoenix.exe。任何一步失败都直接 return，绝不阻断启动。
// ============================================================================
static void winEnsureRunKey(const QString &exePath) {
    HKEY hKey;
    if (RegOpenKeyExW(HKEY_CURRENT_USER,
            L"Software\\Microsoft\\Windows\\CurrentVersion\\Run", 0, KEY_SET_VALUE, &hKey) == ERROR_SUCCESS) {
        QString val = "\"" + QDir::toNativeSeparators(exePath) + "\"";
        RegSetValueExW(hKey, L"Phoenix", 0, REG_SZ,
            reinterpret_cast<const BYTE*>(val.utf16()),
            (DWORD)((val.size() + 1) * sizeof(wchar_t)));
        RegCloseKey(hKey);
    }
}

static void winRepointRunEntries(const QString &oldPath, const QString &newPath) {
    const HKEY roots[2] = { HKEY_CURRENT_USER, HKEY_LOCAL_MACHINE };
    for (HKEY root : roots) {
        HKEY hKey;
        if (RegOpenKeyExW(root, L"Software\\Microsoft\\Windows\\CurrentVersion\\Run", 0,
                KEY_QUERY_VALUE | KEY_SET_VALUE, &hKey) != ERROR_SUCCESS) continue;
        DWORD idx = 0;
        for (;;) {
            wchar_t name[256]; BYTE data[2048];
            DWORD nlen = 256, dlen = sizeof(data), type = 0;
            LONG r = RegEnumValueW(hKey, idx++, name, &nlen, nullptr, &type, data, &dlen);
            if (r == ERROR_NO_MORE_ITEMS) break;
            if (r != ERROR_SUCCESS) continue;
            if (type != REG_SZ && type != REG_EXPAND_SZ) continue;
            QString d = QString::fromWCharArray(reinterpret_cast<wchar_t*>(data));
            if (d.contains(oldPath, Qt::CaseInsensitive)) {
                QString nd = d; nd.replace(oldPath, newPath, Qt::CaseInsensitive);
                RegSetValueExW(hKey, name, 0, type,
                    reinterpret_cast<const BYTE*>(nd.utf16()),
                    (DWORD)((nd.size() + 1) * sizeof(wchar_t)));
            }
        }
        RegCloseKey(hKey);
    }
}

// §111 返回「保存失败」的快捷方式数（多为公共目录 Public/All Users 非管理员写不进）→ >0 时上层提权再补一次。
static int winRepointShortcuts(const QString &oldPath, const QString &newPath, const QString &installDir) {
    if (FAILED(CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED))) return 0;
    QStringList dirs;
    dirs << QStandardPaths::writableLocation(QStandardPaths::DesktopLocation);
    wchar_t buf[MAX_PATH];
    const int csidls[] = { CSIDL_STARTUP, CSIDL_COMMON_STARTUP, CSIDL_COMMON_DESKTOPDIRECTORY,
                           CSIDL_PROGRAMS, CSIDL_COMMON_PROGRAMS };
    for (int c : csidls)
        if (SHGetFolderPathW(nullptr, c, nullptr, 0, buf) == S_OK) dirs << QString::fromWCharArray(buf);
    // 任务栏 / 开始菜单固定的图标（User Pinned\TaskBar、StartMenu）也是 .lnk，随机名时代最容易变死链
    const QString appData = qEnvironmentVariable("APPDATA");
    if (!appData.isEmpty()) dirs << appData + "/Microsoft/Internet Explorer/Quick Launch";

    const QString dirNorm = QDir::toNativeSeparators(installDir);
    const QString newNative = QDir::toNativeSeparators(newPath);
    int needElevate = 0;
    bool touchedAny = false;
    for (const QString &d : dirs) {
        if (d.isEmpty() || !QDir(d).exists()) continue;
        // Qt 把 .lnk 当符号链接：目标已不存在的（死链，正是要修的）只有带 QDir::System 才会列出来
        QDirIterator it(d, QStringList() << "*.lnk", QDir::Files | QDir::System | QDir::Hidden, QDirIterator::Subdirectories);
        while (it.hasNext()) {
            QString lnk = it.next();
            IShellLinkW *sl = nullptr;
            if (FAILED(CoCreateInstance(CLSID_ShellLink, nullptr, CLSCTX_INPROC_SERVER,
                    IID_IShellLinkW, reinterpret_cast<void**>(&sl)))) continue;
            IPersistFile *pf = nullptr;
            if (SUCCEEDED(sl->QueryInterface(IID_IPersistFile, reinterpret_cast<void**>(&pf)))) {
                if (SUCCEEDED(pf->Load(reinterpret_cast<const wchar_t*>(QDir::toNativeSeparators(lnk).utf16()), STGM_READWRITE))) {
                    wchar_t tgt[MAX_PATH]; WIN32_FIND_DATAW fd;
                    if (sl->GetPath(tgt, MAX_PATH, &fd, 0) == S_OK) {
                        QString t = QDir::toNativeSeparators(QString::fromWCharArray(tgt));
                        bool isOld = (t.compare(oldPath, Qt::CaseInsensitive) == 0);
                        bool isCur = (t.compare(newNative, Qt::CaseInsensitive) == 0);
                        // 本安装目录内、指向已不存在的 exe（被改名删掉的 Phoenix.exe，或上一代随机名）→ 死链，也修
                        bool isDeadInDir = false;
                        if (!isOld && !isCur && !t.isEmpty()) {
                            QFileInfo tf(t);
                            if (QDir::toNativeSeparators(tf.absolutePath()).compare(dirNorm, Qt::CaseInsensitive) == 0
                                && !tf.exists())
                                isDeadInDir = true;
                        }
                        // isCur：目标已对但图标可能仍指旧 exe（现象②）→ 顺手重写图标。
                        if (isOld || isDeadInDir || isCur) {
                            sl->SetPath(reinterpret_cast<const wchar_t*>(newNative.utf16()));
                            sl->SetIconLocation(reinterpret_cast<const wchar_t*>(newNative.utf16()), 0);
                            HRESULT hr = pf->Save(reinterpret_cast<const wchar_t*>(QDir::toNativeSeparators(lnk).utf16()), TRUE);
                            if (SUCCEEDED(hr)) touchedAny = true;
                            else needElevate++;   // 多半是公共目录写权限不足，交给提权子实例补修
                        }
                    }
                }
                pf->Release();
            }
            sl->Release();
        }
    }
    if (touchedAny) SHChangeNotify(SHCNE_ASSOCCHANGED, SHCNF_IDLIST, nullptr, nullptr); // 刷图标缓存
    CoUninitialize();
    return needElevate;
}

// 8.6.3 起不再随机改名：随机名让更新后桌面 / 任务栏快捷方式指向已删掉的旧随机名而失灵。
//   始终以 Phoenix.exe 运行；老机器上一代随机名留下的自启项、快捷方式（含任务栏固定）全部指回 Phoenix.exe。
static void restoreFixedExeNameWin(int argc, char *argv[]) {
    wchar_t selfW[MAX_PATH];
    if (!GetModuleFileNameW(nullptr, selfW, MAX_PATH)) return;
    const QString selfPath = QDir::toNativeSeparators(QString::fromWCharArray(selfW));
    const QFileInfo fi(selfPath);
    const QString dir  = fi.absolutePath();
    const QString base = fi.fileName();
    {
        // \build\ = Qt Creator 影子构建输出；\release\ = pack.bat 打包暂存目录：都不碰注册表 / 快捷方式
        const QString lp = selfPath.toLower();
        if (lp.contains("\\build\\") || lp.contains("\\release\\")) return;
    }
    const QString fixedPath = QDir::toNativeSeparators(dir + "/Phoenix.exe");
    QSettings s("Acard", "Phoenix");
    const QString oldRnd = s.value("randomExeName").toString();

    if (base.compare("Phoenix.exe", Qt::CaseInsensitive) == 0) {
        winEnsureRunKey(fixedPath);
        if (oldRnd.isEmpty()) return;   // 从没随机过 / 已迁移过
        const QString oldPath = QDir::toNativeSeparators(dir + "/" + oldRnd);
        winRepointRunEntries(oldPath, fixedPath);
        const int pending = winRepointShortcuts(oldPath, fixedPath, dir);
        if (pending > 0) {
            // 公共桌面 / 公共开始菜单非管理员写不进 → 提权子实例只补修快捷方式
            const QString args = QString("--repoint-shortcuts \"%1\" \"%2\" \"%3\"").arg(oldPath, fixedPath, dir);
            ShellExecuteW(nullptr, L"runas", reinterpret_cast<const wchar_t*>(fixedPath.utf16()),
                          reinterpret_cast<const wchar_t*>(args.utf16()),
                          reinterpret_cast<const wchar_t*>(QDir::toNativeSeparators(dir).utf16()), SW_HIDE);
        }
        QFile::remove(oldPath);   // 残留的旧随机名 exe（更新脚本通常已删）
        s.remove("randomExeName");
        s.sync();
        return;
    }

    // 还在以随机名运行（老自启项 / 旧快捷方式拉起的）→ 自己改回 Phoenix.exe，指回入口后用 Phoenix.exe 重启
    if (QFile::exists(fixedPath)) {
        // 目录里已有 Phoenix.exe（新版已换入）→ 入口全指过去，直接拉起它，旧随机名留给它启动时删
        s.setValue("randomExeName", base);
        s.sync();
    } else if (!MoveFileExW(reinterpret_cast<const wchar_t*>(selfPath.utf16()),
                            reinterpret_cast<const wchar_t*>(fixedPath.utf16()), MOVEFILE_REPLACE_EXISTING)) {
        winEnsureRunKey(selfPath);   // 改不回去（被占用）→ 本次照旧以当前名运行，自启仍指向自己
        return;
    } else {
        s.remove("randomExeName");
        s.sync();
    }
    winEnsureRunKey(fixedPath);
    winRepointRunEntries(selfPath, fixedPath);
    const int pending = winRepointShortcuts(selfPath, fixedPath, dir);
    if (pending > 0) {
        const QString args = QString("--repoint-shortcuts \"%1\" \"%2\" \"%3\"").arg(selfPath, fixedPath, dir);
        ShellExecuteW(nullptr, L"runas", reinterpret_cast<const wchar_t*>(fixedPath.utf16()),
                      reinterpret_cast<const wchar_t*>(args.utf16()),
                      reinterpret_cast<const wchar_t*>(QDir::toNativeSeparators(dir).utf16()), SW_HIDE);
    }
    QString params;
    for (int i = 1; i < argc; ++i)
        params += (params.isEmpty() ? "" : " ") + QString("\"%1\"").arg(QString::fromLocal8Bit(argv[i]));
    HINSTANCE h = ShellExecuteW(nullptr, L"open", reinterpret_cast<const wchar_t*>(fixedPath.utf16()),
        params.isEmpty() ? nullptr : reinterpret_cast<const wchar_t*>(params.utf16()),
        reinterpret_cast<const wchar_t*>(QDir::toNativeSeparators(dir).utf16()), SW_SHOWNORMAL);
    if (reinterpret_cast<INT_PTR>(h) > 32)
        ExitProcess(0);
}

#endif // Q_OS_WIN

// §93d 窗口标题随机化：把含 "金凤凰"/"Phoenix" 指纹的顶层窗口标题换成本机随机中性标题，
//   防竞品按窗口标题匹配来整形/杀窗。只动带指纹的窗口，功能性弹窗标题（相机设定等）不受影响。
static void applyRandomWindowTitle()
{
    static QString rndTitle;
    if (rndTitle.isEmpty()) {
        QSettings s("Acard", "Phoenix");
        rndTitle = s.value("randomWindowTitle").toString();
        // 迁移掉旧的固定前缀 "Media Center"（可被通配匹配）→ 整名随机、跨机无共同特征
        if (rndTitle.isEmpty() || rndTitle.startsWith("Media Center")) {
            static const char *words[] = {
                "Media","Player","Viewer","Monitor","Console","Manager","Studio","Panel",
                "Center","Station","Desk","Board","Suite","Hub","Works","View","Cast","Frame"
            };
            const int N = (int)(sizeof(words) / sizeof(words[0]));
            QRandomGenerator g = QRandomGenerator::securelySeeded();
            QString t = QString::fromLatin1(words[g.bounded(N)]);
            if (g.bounded(2)) t += " " + QString::fromLatin1(words[g.bounded(N)]);
            t += " " + QString::number(g.generate() & 0xFFF, 16);
            rndTitle = t;
            s.setValue("randomWindowTitle", rndTitle);
            s.sync();
        }
    }
    const auto wins = QGuiApplication::topLevelWindows();
    for (QWindow *w : wins) {
        const QString t = w->title();
        if (t.contains(QString::fromUtf8("\xe9\x87\x91\xe5\x87\xa4\xe5\x87\xb0")) /* 金凤凰 */
            || t.contains("Phoenix", Qt::CaseInsensitive)) {
            w->setTitle(rndTitle);
        }
    }
}

int main(int argc, char *argv[])
{
#ifdef Q_OS_WIN
    // §111 提权子实例入口：被 restoreFixedExeNameWin 以 runas 拉起时只补修公共目录快捷方式后立即退出。
    //   用 CommandLineToArgvW 取宽字符参数，避免中文安装路径经 argv(local 8-bit) 乱码。
    {
        int wargc = 0;
        LPWSTR *wargv = CommandLineToArgvW(GetCommandLineW(), &wargc);
        if (wargv) {
            for (int i = 1; i + 3 < wargc; ++i) {
                if (wcscmp(wargv[i], L"--repoint-shortcuts") == 0) {
                    QString o  = QString::fromWCharArray(wargv[i + 1]);
                    QString n  = QString::fromWCharArray(wargv[i + 2]);
                    QString dd = QString::fromWCharArray(wargv[i + 3]);
                    winRepointShortcuts(o, n, dd);
                    LocalFree(wargv);
                    return 0;
                }
            }
            LocalFree(wargv);
        }
    }
    // 8.6.3：不再随机改名，固定 Phoenix.exe；老机器的随机名入口指回 Phoenix.exe（任何失败都不阻断启动）
    restoreFixedExeNameWin(argc, argv);
#endif
    // ⭐ 设置 GStreamer 环境变量（必须在 gst_init 之前）
    // 优先使用应用目录的 runtime/gstreamer，否则使用 C 盘安装
    QString appDir;
    {
        // Windows: 使用 GetModuleFileName 获取精确路径
        #ifdef Q_OS_WIN
        wchar_t path[MAX_PATH];
        GetModuleFileNameW(NULL, path, MAX_PATH);
        appDir = QFileInfo(QString::fromWCharArray(path)).absolutePath();
        #else
        appDir = QFileInfo(QString::fromLocal8Bit(argv[0])).absolutePath();
        #endif
    }
#ifdef Q_OS_WIN
    installCrashHandler(appDir);
#endif
    
    // ⭐ 创建早期诊断日志文件（写入到应用目录）
    g_earlyLogFile = new QFile(appDir + "/gst_bootstrap.log");
    g_earlyLogFile->open(QIODevice::WriteOnly | QIODevice::Truncate | QIODevice::Text);
    
    QString gstRoot;
    
    // 检查本地 GStreamer（发布版本）
    QString localGst = appDir + "/runtime/gstreamer";
    QString localBin = localGst + "/bin";
    bool hasLocalGst = QDir(localBin).exists();
    
    // 诊断输出（同时写入 stderr 和 gst_bootstrap.log）
    earlyLog(QString("[GStreamer] appDir: %1").arg(appDir).toUtf8().constData());
    earlyLog(QString("[GStreamer] checking: %1").arg(localBin).toUtf8().constData());
    earlyLog(QString("[GStreamer] localBin exists: %1").arg(hasLocalGst ? "YES" : "NO").toUtf8().constData());
    
    if (hasLocalGst) {
        gstRoot = localGst;
        earlyLog(QString("[GStreamer] Using LOCAL: %1").arg(gstRoot).toUtf8().constData());
    } else {
        // 使用 C 盘安装（开发版本）
        gstRoot = "C:/Program Files/gstreamer/1.0/msvc_x86_64";
        earlyLog(QString("[GStreamer] Using SYSTEM: %1").arg(gstRoot).toUtf8().constData());
    }
    
    // ⭐⭐⭐ 关键！使用 Windows 原生路径格式（与 Java 版本一致）
    QString pluginPath = QDir::toNativeSeparators(gstRoot + "/lib/gstreamer-1.0");
    QString pluginScanner = QDir::toNativeSeparators(gstRoot + "/libexec/gstreamer-1.0/gst-plugin-scanner.exe");
    QString gstBin = QDir::toNativeSeparators(gstRoot + "/bin");
    QString gstLib = QDir::toNativeSeparators(gstRoot + "/lib");
    
    // ⭐⭐⭐ 关键！与 Java 版本一致：设置 GST_REGISTRY（插件缓存文件）
    // 使用用户目录下的缓存（与 Java 完全一致）
    QString registryPath = QDir::toNativeSeparators(
        QDir::homePath() + "/.gst-registry-1.0.bin"
    );
    
    qputenv("GST_PLUGIN_PATH", pluginPath.toLocal8Bit());
    qputenv("GST_PLUGIN_SYSTEM_PATH", pluginPath.toLocal8Bit());
    qputenv("GST_PLUGIN_SCANNER", pluginScanner.toLocal8Bit());
    qputenv("GST_REGISTRY", registryPath.toLocal8Bit());  // ⭐ 与 Java 一致
    
    // 添加 GStreamer bin 和 lib 到 PATH（插件依赖 DLL）
    // ⭐⭐⭐ 关键！bin 和 lib 都要添加到 PATH 最前面（与 Java 一致）
    QString currentPath = qEnvironmentVariable("PATH");
    qputenv("PATH", (gstBin + ";" + gstLib + ";" + currentPath).toLocal8Bit());
    
    // ⭐ 打印详细的环境变量诊断信息
    earlyLog(QString("[GStreamer] GST_PLUGIN_PATH: %1").arg(pluginPath).toUtf8().constData());
    earlyLog(QString("[GStreamer] GST_REGISTRY: %1").arg(registryPath).toUtf8().constData());
    earlyLog(QString("[GStreamer] PATH prepend: %1;%2").arg(gstBin, gstLib).toUtf8().constData());
    earlyLog(QString("[GStreamer] Plugin dir exists: %1").arg(QDir(pluginPath).exists() ? "YES" : "NO").toUtf8().constData());
    earlyLog(QString("[GStreamer] gstlibav.dll exists: %1").arg(QFile::exists(pluginPath + "\\gstlibav.dll") ? "YES" : "NO").toUtf8().constData());
    earlyLog(QString("[GStreamer] gstnvcodec.dll exists: %1").arg(QFile::exists(pluginPath + "\\gstnvcodec.dll") ? "YES" : "NO").toUtf8().constData());
    earlyLog(QString("[GStreamer] gstd3d11.dll exists: %1").arg(QFile::exists(pluginPath + "\\gstd3d11.dll") ? "YES" : "NO").toUtf8().constData());
    earlyLog(QString("[GStreamer] gst-plugin-scanner exists: %1").arg(QFile::exists(pluginScanner) ? "YES" : "NO").toUtf8().constData());
    earlyLog(QString("[GStreamer] gstBin dir exists: %1").arg(QDir(gstBin).exists() ? "YES" : "NO").toUtf8().constData());
    
    // ⭐ 删除旧的注册表缓存，强制重新扫描插件（解决缓存不一致问题）
    if (QFile::exists(registryPath)) {
        QFile::remove(registryPath);
        earlyLog("[GStreamer] Removed old registry cache, will rescan plugins");
    }
    
    // ⭐ 2026-07-23（§44）：子进程改用自己的专属账号（PC_<设备号>/123456），不再共用主进程真人账号。
    //   历史做法是把 Phoenix 登录的真人账号+本机保存的密码同步到
    //   %ProgramData%\zjc_worker\zjc_auth.json，让 zjc_worker 用同一账号登录。问题：真人在别处
    //   改过密码后，本机保存的旧密码被同步给子进程 → 子进程登录「密码错误」→ 拿不到 token →
    //   连不上 WS → pc:online 不写 → 子进程离线（PC登录日志里大量 zjc_worker/subprocess 密码错误）。
    //   现改为：主进程只负责「清掉塞进去的真人账号凭证」，子进程读不到凭证会 auto-register 自己的
    //   PC_<设备号>/123456 专属账号（后端对 PC_*/zjc_* 账号做密码校准，自愈）。仅当文件里是真人账号
    //   时才删；若已是专属账号（PC_/zjc_ 前缀，子进程自己写的）则保留，避免每次启动逼子进程重注册。
    auto clearHumanZjcCreds = []() {
#ifdef Q_OS_WIN
        wchar_t pdPath[MAX_PATH];
        ExpandEnvironmentStringsW(L"%ProgramData%\\zjc_worker\\zjc_auth.json", pdPath, MAX_PATH);
        QString pdFile = QString::fromWCharArray(pdPath);
        QFile f(pdFile);
        if (f.open(QIODevice::ReadOnly)) {
            const QByteArray data = f.readAll();
            f.close();
            const QString u  = QJsonDocument::fromJson(data).object().value("username").toString();
            const QString ul = u.toLower();
            const bool dedicated = ul.startsWith("pc_") || ul.startsWith("zjc_");
            if (!dedicated) {
                QFile::remove(pdFile);
                qDebug() << "[AuthSync] 已删除子进程凭证里的真人账号，改用专属账号。原账号:" << u;
            }
        }
#endif
    };
    clearHumanZjcCreds();

    // ⭐ zjc_worker 已从主工程分离（第三十二章）：不再随 Phoenix 打包/放主进程目录，
    //   改由 ZjcInstaller 在应用启动后按需从服务器下载安装（查版本→缺失/过旧则下载→
    //   注册服务→上报安装状态）。见 main() 尾部 ZjcInstaller::ensureInstalledAsync 调用。
    //   子进程账号已与主进程解耦：主进程不再同步真人账号，子进程用自己的 PC_<设备号> 专属账号。

    // ⭐ 初始化 GStreamer（必须在 Qt 之前，否则太慢）
    earlyLog("[GStreamer] Calling gst_init()...");
    gst_init(&argc, &argv);
    earlyLog("[GStreamer] gst_init() completed.");
    
    // 关闭早期日志文件
    if (g_earlyLogFile) {
        g_earlyLogFile->close();
        delete g_earlyLogFile;
        g_earlyLogFile = nullptr;
    }
    
    // 设置 Qt Quick Controls 2 风格为 Fusion，避免原生风格自定义警告
    QQuickStyle::setStyle("Fusion");

    // ⭐ Qt WebEngine（Chromium 内核）初始化 —— 必须在 QGuiApplication 之前。
    //   仅「内核测试」按钮会用到；未启用 WebEngine 编译时此段不存在，主程序不受影响。
#ifdef HAVE_WEBENGINE
    //   --disable-web-security：SRS WHEP 是 http 明文 + 跨域 fetch，浏览器默认会被 CORS/混合内容拦，
    //     竞品 CefSharp 直连无此限。测试场景关掉 Web 安全策略，确保只要网络通就能拉到流。
    //   --autoplay-policy：允许无用户手势自动播放（视频自动播）。
    //   --use-gl=angle / d3d11：尽量走硬件解码，降低 CPU（不影响画质）。
    //   --disable-features=WebRtcHideLocalIpsWithMdns：⭐ 关掉 Chromium 默认的 mDNS 本地 IP 隐藏。
    //     默认开启时，内核会把 host 候选的真实局域网 IP 藏成 xxxx.local mDNS 名；iOS/链路若解析不了该
    //     .local 名，host 候选就配不上对 → 退回 relay(TURN 中继)。这正是「同一局域网，内核走中继、
    //     GStreamer(无 mDNS) 走直连」的根因。关掉后内核暴露真实 host IP，与 GStreamer 一样直连优先。
    //   ⭐ GPU 硬件加速（治"网络好却画面顿住/PRESENT GAP + 主线程事件循环漂移"）：
    //     诊断确认顿在呈现层——1500ms 大缓冲、零丢包、freeze=0 仍有 PRESENT GAP，且连 1s STAT 定时器
    //     都漂到 1.8s，说明渲染进程/合成在 CPU 上扛不住。之前注释说要硬件解码但 flags 里没加，这里补上：
    //     --use-gl=angle + --use-angle=d3d11：ANGLE 走 D3D11，启用 GPU 合成（Windows 最稳的硬件后端）。
    //     --enable-gpu-rasterization + --enable-zero-copy：GPU 光栅化 + 零拷贝，减轻主线程/CPU。
    //     --enable-accelerated-video-decode + 相关 features：启用硬件视频解码（H.264 走 GPU，卸掉 CPU 解码）。
    //     --ignore-gpu-blocklist：Qt WebEngine 常因驱动在黑名单里回退软件渲染，强制启用 GPU。
    QByteArray webFlags =
            "--disable-web-security "
            "--autoplay-policy=no-user-gesture-required "
            "--ignore-certificate-errors "
            "--use-gl=angle "
            "--use-angle=d3d11 "
            "--ignore-gpu-blocklist "
            "--enable-gpu-rasterization "
            "--enable-zero-copy "
            "--enable-accelerated-video-decode "
            // ⭐ H265：Qt 6.10.3 的 WebEngine 是 Chromium 134（M136 才原生开 WebRTC H265）。
            //   M135 及以下按官方说法必须「两个参数同时给」：
            //   ① --enable-features=WebRtcAllowH265Receive（允许接收 H265）
            //   ② --force-fieldtrials=WebRTC-Video-H26xPacketBuffer/Enabled（H26x 包缓冲 field trial，
            //     缺它 H265 接收在 M134 不激活——2026-07-24 实测内核报「不支持 H265」的原因）。
            //   另需平台 HEVC 硬解（PlatformHEVCDecoderSupport + GPU）；不满足时协商回落 H264，
            //   webplayer_test.html 的 SRS H265 CHECK 日志可看 kernelSupportsH265 实际值。
            "--enable-features=D3D11VideoDecoder,AcceleratedVideoDecodeLinuxGL,PlatformHEVCDecoderSupport,WebRtcAllowH265Receive "
            "--force-fieldtrials=WebRTC-Video-H26xPacketBuffer/Enabled "
            "--disable-features=WebRtcHideLocalIpsWithMdns";
    // 内核网页同样不吃被同行改坏的系统代理（见 netproxy.h）；只在启动时生效，切模式后下次启动跟上
    if (!NetProxy::usingSystem())
        webFlags += " --no-proxy-server";
    earlyLog(NetProxy::usingSystem() ? "[网络] 走系统代理" : "[网络] 直连（不走系统代理）");
    qputenv("QTWEBENGINE_CHROMIUM_FLAGS", webFlags);
    QtWebEngineQuick::initialize();
    earlyLog("[WebEngine] QtWebEngineQuick::initialize() done");
#endif

    QGuiApplication app(argc, argv);
    
    // 设置应用程序信息（QML Settings 需要）
    app.setOrganizationName("Acard");
    app.setApplicationName("Phoenix");
    
    // ⭐ 初始化日志文件（保存到运行目录）
    // ⭐⭐⭐ 启动时清空所有日志文件
    QString appDirPath = QCoreApplication::applicationDirPath();
    QString logPath = appDirPath + "/phoenix_log.txt";
    
    // 清空 yh.txt（统计日志）
    QFile yhFile(appDirPath + "/yh.txt");
    if (yhFile.exists()) {
        if (yhFile.open(QIODevice::WriteOnly | QIODevice::Truncate))
            yhFile.close();
    }
    
    // 清空 zp.txt（缩放日志）
    QFile zpFile(appDirPath + "/zp.txt");
    if (zpFile.exists()) {
        if (zpFile.open(QIODevice::WriteOnly | QIODevice::Truncate))
            zpFile.close();
    }

    // 清空 nh.txt（webview 内核「实时流/卡顿」诊断日志）
    QFile nhFile(appDirPath + "/nh.txt");
    if (nhFile.exists()) {
        if (nhFile.open(QIODevice::WriteOnly | QIODevice::Truncate))
            nhFile.close();
    }

    // ⭐ 启动时统一清空所有诊断日志 txt（推流复现卡顿前一键干净，只保留本次运行）。
    //   注意：只清 exe 同级目录下的诊断日志，白名单方式列全，避免误删 CMakeCache.txt 等构建产物。
    {
        const QStringList diagLogs = {
            // ai_zoom.txt 不清空：Append+会话分隔（低频识别失败的证据要跨重启保留）
            "capture_debug.txt",// GStreamer 截图/慢放链路计时
            "nack_diag.txt",    // NACK/重传诊断
            "p2p_diag.txt",     // P2P 信令/连接诊断
            "srs_diag.txt",     // SRS/WHEP 诊断
            "srt_diag.txt",     // SRT 诊断
            "sh.txt",           // 其它诊断
            "qlgx.txt"          // 其它诊断
        };
        for (const QString &name : diagLogs) {
            QFile df(appDirPath + "/" + name);
            if (df.exists() && df.open(QIODevice::WriteOnly | QIODevice::Truncate))
                df.close();
        }
    }
    
    // 闪退取证：上次日志没走到「程序退出」（闪退 / 被结束 / 断电）→ 清空前另存到 crash\，留最近 3 份
    QString prevLogSaved;
    {
        QFile prev(logPath);
        if (prev.exists() && prev.size() > 0 && prev.open(QIODevice::ReadOnly)) {
            const qint64 tail = qMin<qint64>(prev.size(), 4096);
            prev.seek(prev.size() - tail);
            const QByteArray end = prev.read(tail);
            prev.close();
            if (!end.contains(QByteArray("========== 程序退出 =========="))) {
                QDir crashDir(appDirPath + "/crash");
                crashDir.mkpath(".");
                const QString saved = crashDir.filePath("phoenix_log_"
                        + QFileInfo(logPath).lastModified().toString("yyyyMMdd_hhmmss") + ".txt");
                if (QFile::exists(saved) || QFile::copy(logPath, saved)) prevLogSaved = saved;
                const QFileInfoList olds = crashDir.entryInfoList({"phoenix_log_*.txt"}, QDir::Files, QDir::Time);
                for (int i = 3; i < olds.size(); ++i) QFile::remove(olds[i].absoluteFilePath());
            }
        }
    }

    // 清空 phoenix_log.txt（主日志）- 使用 Truncate 而非 Append
    g_logFile = new QFile(logPath);
    if (g_logFile->open(QIODevice::WriteOnly | QIODevice::Truncate | QIODevice::Text)) {
        qInstallMessageHandler(customMessageHandler);
        startLogWriterThread();  // §23.11 P0-2：日志落盘走后台线程
        
        // 写入启动信息
        QString startLine = QString("========== 程序启动 %1 ==========\n")
            .arg(QDateTime::currentDateTime().toString("yyyy-MM-dd hh:mm:ss"));
        g_logFile->write(startLine.toUtf8());
        g_logFile->flush();
        
        qDebug() << "📄 日志文件已清空并重新创建:" << logPath;
        if (!prevLogSaved.isEmpty()) {
            qWarning() << "⚠️ 上次运行没有正常退出（闪退 / 被结束 / 断电），上次日志已另存:" << prevLogSaved;
            const QFileInfoList crashes = QDir(appDirPath + "/crash")
                    .entryInfoList({"Phoenix_*.txt"}, QDir::Files, QDir::Time);
            if (!crashes.isEmpty()) {
                QFile c(crashes.first().absoluteFilePath());
                if (c.open(QIODevice::ReadOnly))
                    qWarning() << "💥 最近一次崩溃:" << QString::fromLocal8Bit(c.readAll()).trimmed()
                               << "（转储在 crash 目录）";
            }
        }
        
        // ⭐ 打印 GStreamer 配置信息（日志系统已就绪）
        qDebug() << "🔧 GStreamer 根目录:" << gstRoot;
        qDebug() << "🔧 GStreamer 版本:" << gst_version_string();
        qDebug() << "🔧 GST_PLUGIN_PATH:" << qEnvironmentVariable("GST_PLUGIN_PATH");
        qDebug() << "🔧 GST_PLUGIN_SCANNER:" << qEnvironmentVariable("GST_PLUGIN_SCANNER");
        
        // 检查 d3d11h264dec 插件
        GstElementFactory *d3d11Factory = gst_element_factory_find("d3d11h264dec");
        if (d3d11Factory) {
            qDebug() << "✅ d3d11h264dec 插件可用（D3D11 硬件解码）";
            gst_object_unref(d3d11Factory);
        } else {
            qWarning() << "⚠️ d3d11h264dec 插件不可用";
        }
        
        // 检查 jpegenc 插件
        GstElementFactory *jpegFactory = gst_element_factory_find("jpegenc");
        if (jpegFactory) {
            qDebug() << "✅ jpegenc 插件可用（JPEG 编码）";
            gst_object_unref(jpegFactory);
        } else {
            qWarning() << "⚠️ jpegenc 插件不可用";
        }
        
        // ⭐ 检查 webrtcbin 插件（替代 libdatachannel）
        GstElementFactory *webrtcFactory = gst_element_factory_find("webrtcbin");
        if (webrtcFactory) {
            qDebug() << "✅ webrtcbin 插件可用（GStreamer WebRTC）";
            gst_object_unref(webrtcFactory);
        } else {
            qWarning() << "⚠️ webrtcbin 插件不可用，请检查 GStreamer gst-plugins-bad 安装";
        }
        
        // 检查 rtph264depay 插件
        GstElementFactory *depayFactory = gst_element_factory_find("rtph264depay");
        if (depayFactory) {
            qDebug() << "✅ rtph264depay 插件可用（RTP H264 解包）";
            gst_object_unref(depayFactory);
        } else {
            qWarning() << "⚠️ rtph264depay 插件不可用";
        }
        
        // ⭐ 启动时清理 frames 目录
        clearFramesDirectory();
    } else {
        qWarning() << "无法创建日志文件:" << logPath;
    }
    
    // 设置应用图标（任务栏和窗口标题栏）
    app.setWindowIcon(QIcon(":/qt/qml/Aifs/images/icon.png"));
    
    // 注册自定义 QML 类型
    qmlRegisterType<VideoPlayer>("Aifs.Components", 1, 0, "VideoPlayer");
    // ⭐ WebRTCClient 已废弃，改用 GstPlayer.connectWebRTC()
    // qmlRegisterType<WebRTCClient>("Aifs.Components", 1, 0, "WebRTCClient");
    qmlRegisterType<CaptureManager>("Aifs.Components", 1, 0, "CaptureManager");
    qmlRegisterType<SlowMotionPlayer>("Aifs.Components", 1, 0, "SlowMotionPlayer");
    
    // GPU 加速组件
    qmlRegisterType<GpuPipeline>("Aifs.Components", 1, 0, "GpuPipeline");
    qmlRegisterType<GpuVideoSink>("Aifs.Components", 1, 0, "GpuVideoSink");
    
    // GStreamer 播放器（通用硬解）
    qmlRegisterType<GstPlayer>("Aifs.Components", 1, 0, "GstPlayer");
    
    // 二维码生成器
    qmlRegisterType<QRCodeGenerator>("Aifs.Components", 1, 0, "QRCodeGenerator");
    
    // 注册 EventBus 单例
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "EventBus", EventBus::instance());
    
    // 注册 HttpClient 单例
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "HttpClient", HttpClient::instance());
    
    // 注册 WebSocketClient 单例
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "WebSocketClient", WebSocketClient::instance());

    // 注册 RcBackend 单例（远程控制：后端接口 + 信令 + WebRTC 连接；QML 里只有 RemoteControlStore 用）
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "RcBackend", RcBackend::instance());
    // Remote control, controlled side: independent of login (QML: RcHost; see RemoteHostPanel / RemoteHostOverlay)
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "RcHost", RcHostService::instance());
    // 远程控制：截图 / 慢放的帧源（对方电脑的画面）。RemoteControlStore 看它 ready，MainPage 把它换给截图 / 慢放
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "RcFrames", RcFrameSource::instance());
    // 鼠标抓拍模式（Q 键）：ScreenGrab = 选区和鼠标，ScreenFrames = 截图 / 慢放的帧源（本机屏幕选区）
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "ScreenGrab", ScreenGrab::instance());
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "ScreenFrames", RcFrameSource::screenInstance());
    qmlRegisterType<RcInputArea>("Aifs.Components", 1, 0, "RcInputArea");   // 远程控制：盖在对方画面上收键鼠
    
    // 注册 ShortcutStore 单例（快捷键管理）
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "ShortcutStore", ShortcutStore::instance());
    
    // 注册 AutoUpdater 单例（自动更新）
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "AutoUpdater", AutoUpdater::instance());

    // 注册 P2PLogUploader 单例（P2P诊断日志上报，总后台开关控制，按推流ID分流）
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "P2PLogUploader", P2PLogUploader::instance());
    qmlRegisterSingletonInstance("Aifs.Components", 1, 0, "GzLog", GzLog::instance());
    // §145 SRT日志上报器必须在主线程创建：它第一次被调用常在 GStreamer/线程池线程（srtLog），
    //   在那里构造的话 QTimer/QNetworkAccessManager 归属无事件循环的线程 → 定时器起不来、请求永远不回
    //   （phoenix_log: "Timers cannot be started from another thread"），pc-srt.log 一直传不上去。
    P2PLogUploader::srtInstance();

    QQmlApplicationEngine engine;

    // ⭐ 内核测试桥（QWebChannel）：把 P2P 信令暴露给 WebEngine JS。仅启用 WebEngine 时存在。
#ifdef HAVE_WEBENGINE
    KernelBridge *kernelBridge = new KernelBridge(&app);
    // ⭐ QML WebChannel.registeredObjects 用 objectName 作为 JS 侧的发布标识；
    //   不设则 JS 的 channel.objects.kernelBridge 取不到（即使 transport 已注入）。
    kernelBridge->setObjectName("kernelBridge");
    engine.rootContext()->setContextProperty("kernelBridge", kernelBridge);

    // ⭐ 网页内核作主播放器时的截图/慢放帧源（JS 经 kernelBridge 回传 JPEG 落盘）。
    //   app 级单例：模式切换时 QML 调 captureManager/slowMotionPlayer.setFrameSourceObject(webFrameSource)。
    WebFrameSource *webFrameSource = new WebFrameSource(&app);
    webFrameSource->setObjectName("webFrameSource");
    kernelBridge->setWebFrameSource(webFrameSource);
    engine.rootContext()->setContextProperty("webFrameSource", webFrameSource);
#endif
    
    // 连接 QML 的 Qt.quit() 到应用退出
    QObject::connect(&engine, &QQmlApplicationEngine::quit, &app, &QGuiApplication::quit);
    
    // 程序退出前主动关闭 WebSocket，让后端立刻收到 DISCONNECT 并清除在线状态
    QObject::connect(&app, &QCoreApplication::aboutToQuit, []() {
        WebSocketClient::instance()->disconnectFromServer();
        ScreenGrab::instance()->stop();
        RcFrameSource::instance()->shutdown();   // 停掉存帧编码、删掉帧文件
        RcFrameSource::screenInstance()->shutdown();
    });

    // ⭐ 登录成功后（§44）：不再把真人账号同步给子进程；只清掉可能残留的真人账号凭证，
    //   子进程会用自己的 PC_<设备号> 专属账号 auto-register。仍按需触发 zjc_worker 下载安装
    //   （幂等：整个进程生命周期只真正跑一次）。baseUrl+pcDeviceId 此时均已就绪。
    QObject::connect(HttpClient::instance(), &HttpClient::loginSuccess,
        [clearHumanZjcCreds](const QString &, const QString &, const QString &,
                             const QJsonArray &, int, const QString &,
                             const QString &, int, const QVariantList &, const QVariantList &) {
            HttpClient *http = HttpClient::instance();
            clearHumanZjcCreds();  // 若子进程凭证里塞的是真人账号则删掉，回落到专属账号
            ZjcInstaller::ensureInstalledAsync(http->baseUrl(), http->pcDeviceId());
            // ⭐ 12-03 网络守护：把 netdiag --guard 装成开机自启系统任务（清同行给我们限速 / 改代理 / hosts / 防火墙等卡我们的手法）
            GuardInstaller::ensureGuardAsync(http->baseUrl());
        });
    
    // 创建并添加图像提供者
    CaptureImageProvider *captureProvider = new CaptureImageProvider();
    engine.addImageProvider("capture", captureProvider);
    
    QObject::connect(
        &engine,
        &QQmlApplicationEngine::objectCreationFailed,
        &app,
        []() { QCoreApplication::exit(-1); },
        Qt::QueuedConnection);
    
    // 连接对象创建完成信号，用于设置图像提供者的引用和事件连接
    QObject::connect(&engine, &QQmlApplicationEngine::objectCreated,
        [captureProvider](QObject *obj, const QUrl &objUrl) {
            if (!obj) return;
            
            // 查找 CaptureManager 和 SlowMotionPlayer
            CaptureManager *capMgr = obj->findChild<CaptureManager*>("captureManager");
            SlowMotionPlayer *slowMo = obj->findChild<SlowMotionPlayer*>("slowMotionPlayer");
            
            if (capMgr) {
                captureProvider->setCaptureManager(capMgr);
                
                // 连接事件总线信号到 CaptureManager
                QObject::connect(EventBus::instance(), &EventBus::captureTriggered,
                                 capMgr, &CaptureManager::capture);
                QObject::connect(EventBus::instance(), &EventBus::clearTriggered,
                                 capMgr, &CaptureManager::clearAll);
                
                qDebug() << "CaptureManager connected to EventBus";
            }
            if (slowMo) {
                captureProvider->setSlowMotionPlayer(slowMo);
                
                // 连接事件总线信号到 SlowMotionPlayer
                QObject::connect(EventBus::instance(), &EventBus::slowmoToggleTriggered,
                                 slowMo, &SlowMotionPlayer::togglePlay);
                QObject::connect(EventBus::instance(), &EventBus::nextFrameTriggered,
                                 slowMo, &SlowMotionPlayer::nextFrame);
                QObject::connect(EventBus::instance(), &EventBus::prevFrameTriggered,
                                 slowMo, &SlowMotionPlayer::prevFrame);
                
                qDebug() << "SlowMotionPlayer connected to EventBus";
            }
        });
    
    engine.loadFromModule("Aifs", "Main");
    // Remote control: start the controlled side shortly after the window is up (login page is enough)
    QTimer::singleShot(1500, RcHostService::instance(), []() { RcHostService::instance()->start(); });

    // §93f 窗口标题随机化（默认启用；开发影子构建 \build\ 或有 no_random.flag 时跳过）
    //   加载后立即抹掉指纹标题，并用定时器兜底（防 QML 回写/抓晚建窗口）
    {
        QString apf = QCoreApplication::applicationFilePath();   // Qt 内部用 / 分隔
        bool skipRnd = apf.contains("/build/", Qt::CaseInsensitive)
                    || apf.contains("/release/", Qt::CaseInsensitive)
                    || QFile::exists(QCoreApplication::applicationDirPath() + "/no_random.flag");
        if (!skipRnd) {
            applyRandomWindowTitle();
            QTimer *titleTimer = new QTimer(&app);
            QObject::connect(titleTimer, &QTimer::timeout, &app, []() { applyRandomWindowTitle(); });
            titleTimer->start(3000);
        }
    }

    qDebug() << "========== QML 加载完成，进入主循环 ==========";

    // ⭐ §23.13：取主线程真句柄（GetCurrentThread 是伪句柄，跨线程无效）供看门狗挂起拍栈
#ifdef Q_OS_WIN
    DuplicateHandle(GetCurrentProcess(), GetCurrentThread(), GetCurrentProcess(),
                    &g_mainThreadHandle, 0, FALSE, DUPLICATE_SAME_ACCESS);
#endif

    // ⭐ §23.12 冻结取证看门狗：主线程 100ms 心跳 + 参照线程 + 看门狗（结果见 freeze_diag.txt）
    QTimer mainHeartbeatTimer;
    mainHeartbeatTimer.setInterval(100);
    mainHeartbeatTimer.setTimerType(Qt::PreciseTimer);
    QObject::connect(&mainHeartbeatTimer, &QTimer::timeout, []() { updateMainHeartbeat(); });
    mainHeartbeatTimer.start();
    startFreezeWatchdog();

    int result = app.exec();
    
    stopFreezeWatchdog();
    
    // ⭐ 程序退出时清理 frames 目录
    clearFramesDirectory();
    
    // ⭐ 2026-07-23（§44）：退出时不再把真人账号凭证同步给子进程（子进程改用自己的 PC_<设备号>
    //   专属账号，见启动处说明）。仅清掉 Phoenix 目录下遗留的 zjc_auth.json 历史副本（分离后已不用）。
    QFile::remove(appDirPath + "/zjc_auth.json");
    
    // 程序退出，关闭日志文件（先停日志线程冲刷余量，再关文件）
    qDebug() << "========== 程序退出 ==========";
    stopLogWriterThread();
    if (g_logFile) {
        g_logFile->close();
        delete g_logFile;
        g_logFile = nullptr;
    }
    
    return result;
}
