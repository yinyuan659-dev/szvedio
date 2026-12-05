#include "guardinstaller.h"

#include <QCoreApplication>
#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QUrl>
#include <atomic>
#include <thread>

#ifdef Q_OS_WIN
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <winhttp.h>
#include <shellapi.h>
#pragma comment(lib, "winhttp.lib")
#pragma comment(lib, "shell32.lib")
#endif

namespace {

std::atomic<bool> g_started{false};

// 计划任务名（内部名保持 ASCII，稳定、勿改）
const wchar_t *TASK_NAME = L"JfhNetGuard";
// netdiag.exe 缺失时的兜底下载地址（和总后台「网络诊断」那版同一个地址）
const char *NETDIAG_FALLBACK_URL = "http://dl.jinfenghuang.vip/updatesoft/netdiag.exe";

void glog(const QString &msg) {
    const QString path = QCoreApplication::applicationDirPath() + "/guard_install.txt";
    if (QFile(path).size() > 1 * 1024 * 1024) {
        QFile::remove(QCoreApplication::applicationDirPath() + "/guard_install.old.txt");
        QFile::rename(path, QCoreApplication::applicationDirPath() + "/guard_install.old.txt");
    }
    QFile f(path);
    if (f.open(QIODevice::Append | QIODevice::Text)) {
        f.write((QDateTime::currentDateTime().toString("yyyy-MM-dd HH:mm:ss.zzz") + "  " + msg + "\n").toUtf8());
        f.close();
    }
    qDebug().noquote() << "[GuardInstaller]" << msg;
}

#ifdef Q_OS_WIN

QString guardDir() {
    wchar_t buf[MAX_PATH];
    ExpandEnvironmentStringsW(L"%ProgramData%\\jfhguard", buf, MAX_PATH);
    return QString::fromWCharArray(buf);
}

// ---- WinHTTP 同步下载到 destPath（失败返回 false） ----
bool httpDownload(const QUrl &url, const QString &destPath) {
    const bool https = (url.scheme().compare("https", Qt::CaseInsensitive) == 0);
    const std::wstring host = url.host().toStdWString();
    INTERNET_PORT port = (INTERNET_PORT)(url.port(https ? 443 : 80));
    QString pathQ = url.path();
    if (url.hasQuery()) pathQ += "?" + url.query();
    if (pathQ.isEmpty()) pathQ = "/";
    const std::wstring path = pathQ.toStdWString();

    HINTERNET hSession = WinHttpOpen(L"JfhGuard/1.0",
        WINHTTP_ACCESS_TYPE_DEFAULT_PROXY, WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    if (!hSession) return false;
    HINTERNET hConnect = WinHttpConnect(hSession, host.c_str(), port, 0);
    if (!hConnect) { WinHttpCloseHandle(hSession); return false; }
    HINTERNET hReq = WinHttpOpenRequest(hConnect, L"GET", path.c_str(), NULL,
        WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, https ? WINHTTP_FLAG_SECURE : 0);
    if (!hReq) { WinHttpCloseHandle(hConnect); WinHttpCloseHandle(hSession); return false; }

    bool ok = false;
    QByteArray result;
    if (WinHttpSendRequest(hReq, WINHTTP_NO_ADDITIONAL_HEADERS, 0, WINHTTP_NO_REQUEST_DATA, 0, 0, 0)
            && WinHttpReceiveResponse(hReq, NULL)) {
        DWORD status = 0, len = sizeof(status);
        WinHttpQueryHeaders(hReq, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
                            WINHTTP_HEADER_NAME_BY_INDEX, &status, &len, WINHTTP_NO_HEADER_INDEX);
        if (status == 200) {
            DWORD avail = 0;
            do {
                avail = 0;
                if (!WinHttpQueryDataAvailable(hReq, &avail) || avail == 0) break;
                QByteArray chunk(static_cast<int>(avail), Qt::Uninitialized);
                DWORD read = 0;
                if (WinHttpReadData(hReq, chunk.data(), avail, &read) && read > 0) {
                    result.append(chunk.constData(), static_cast<int>(read));
                }
            } while (avail > 0);
            ok = !result.isEmpty();
        } else {
            glog(QString("下载 netdiag.exe HTTP %1").arg(status));
        }
    }
    WinHttpCloseHandle(hReq);
    WinHttpCloseHandle(hConnect);
    WinHttpCloseHandle(hSession);
    if (!ok) return false;

    QFile f(destPath);
    if (!f.open(QIODevice::WriteOnly | QIODevice::Truncate)) return false;
    const qint64 n = f.write(result);
    f.close();
    return n == result.size();
}

// 确保 %ProgramData%\jfhguard\netdiag.exe 就位：优先用随安装包带的那份（大小不同就覆盖），
//   没带（老安装包 / 被删）再从 CDN 下。返回 exe 路径，失败返回空。
QString ensureNetdiag(const QString &baseUrl) {
    QDir().mkpath(guardDir());
    const QString dest = guardDir() + "/netdiag.exe";
    const QString bundled = QCoreApplication::applicationDirPath() + "/netdiag.exe";

    if (QFile::exists(bundled)) {
        qint64 bs = QFileInfo(bundled).size();
        qint64 ds = QFile::exists(dest) ? QFileInfo(dest).size() : -1;
        if (ds != bs) {
            QFile::remove(dest);
            if (QFile::copy(bundled, dest)) {
                glog(QString("已从安装目录部署 netdiag.exe（%1 字节）").arg(bs));
            } else {
                glog("从安装目录拷贝 netdiag.exe 失败");
            }
        }
    }
    if (!QFile::exists(dest)) {
        // 没有随包带：从 CDN 下（baseUrl 里能提取域名时用它的 host，否则用兜底地址）
        QUrl url(QString::fromUtf8(NETDIAG_FALLBACK_URL));
        glog(QString("安装目录无 netdiag.exe，尝试下载 %1").arg(url.toString()));
        if (!httpDownload(url, dest)) {
            glog("下载 netdiag.exe 失败，本次守护安装放弃");
            return QString();
        }
        glog("已下载 netdiag.exe");
    }
    return dest;
}

// 计划任务是否已存在：schtasks /query /tn JfhNetGuard，退出码 0 = 存在。
bool taskExists() {
    wchar_t cmd[256];
    wsprintfW(cmd, L"schtasks /query /tn \"%s\"", TASK_NAME);

    STARTUPINFOW si; ZeroMemory(&si, sizeof(si)); si.cb = sizeof(si);
    si.dwFlags = STARTF_USESHOWWINDOW; si.wShowWindow = SW_HIDE;
    PROCESS_INFORMATION pi; ZeroMemory(&pi, sizeof(pi));
    wchar_t cmdline[300];
    wsprintfW(cmdline, L"cmd.exe /c %s >nul 2>&1", cmd);
    if (!CreateProcessW(NULL, cmdline, NULL, NULL, FALSE,
                        CREATE_NO_WINDOW, NULL, NULL, &si, &pi)) {
        return false;
    }
    WaitForSingleObject(pi.hProcess, 8000);
    DWORD code = 1;
    GetExitCodeProcess(pi.hProcess, &code);
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    return code == 0;
}

// 提权（弹一次 UAC）创建计划任务 + 立刻跑一次。写一个一次性 .cmd 让 ShellExecute runas 执行。
bool createTaskElevated(const QString &netdiagExe) {
    const QString cmdPath = guardDir() + "/_mkguard.cmd";
    // SYSTEM 身份、每 15 分钟一次（开机后任务计划服务起来即开始，重启 / 关掉 Phoenix 都在跑）；
    //   /f 覆盖同名；建完立刻 schtasks /run 触发一次（SYSTEM 权限，当场清一遍）。
    QString script =
        "@echo off\r\n"
        "schtasks /create /tn \"" + QString::fromWCharArray(TASK_NAME) + "\" "
        "/tr \"\\\"" + QDir::toNativeSeparators(netdiagExe) + "\\\" --guard\" "
        "/sc minute /mo 15 /ru SYSTEM /rl highest /f\r\n"
        "schtasks /run /tn \"" + QString::fromWCharArray(TASK_NAME) + "\"\r\n";
    {
        QFile f(cmdPath);
        if (!f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
            glog("写 _mkguard.cmd 失败");
            return false;
        }
        f.write(script.toLocal8Bit());
        f.close();
    }

    SHELLEXECUTEINFOW sei; ZeroMemory(&sei, sizeof(sei));
    sei.cbSize = sizeof(sei);
    sei.fMask = SEE_MASK_NOCLOSEPROCESS;
    sei.lpVerb = L"runas";                 // 触发 UAC（建 SYSTEM/HIGHEST 任务需管理员）
    sei.lpFile = L"cmd.exe";
    const std::wstring params = (L"/c \"" + QDir::toNativeSeparators(cmdPath).toStdWString() + L"\"");
    sei.lpParameters = params.c_str();
    sei.nShow = SW_HIDE;
    if (!ShellExecuteExW(&sei)) {
        glog(QString("ShellExecuteEx(runas 建任务) 失败 err=%1（用户拒绝 UAC？）").arg(GetLastError()));
        return false;
    }
    if (sei.hProcess) {
        WaitForSingleObject(sei.hProcess, 20000);
        CloseHandle(sei.hProcess);
    }
    bool ok = taskExists();
    glog(ok ? "计划任务 JfhNetGuard 创建成功" : "建任务后仍查不到（可能被取消）");
    return ok;
}

// 非管理员兜底：用户拒了 UAC / 建任务失败时，以当前权限先跑一次 --guard（只能修不要管理员的几项）。
void runGuardCurrentUser(const QString &netdiagExe) {
    STARTUPINFOW si; ZeroMemory(&si, sizeof(si)); si.cb = sizeof(si);
    si.dwFlags = STARTF_USESHOWWINDOW; si.wShowWindow = SW_HIDE;
    PROCESS_INFORMATION pi; ZeroMemory(&pi, sizeof(pi));
    std::wstring cmd = L"\"" + QDir::toNativeSeparators(netdiagExe).toStdWString() + L"\" --guard";
    std::vector<wchar_t> buf(cmd.begin(), cmd.end()); buf.push_back(0);
    if (CreateProcessW(NULL, buf.data(), NULL, NULL, FALSE,
                       DETACHED_PROCESS | CREATE_NO_WINDOW, NULL, NULL, &si, &pi)) {
        CloseHandle(pi.hThread);
        CloseHandle(pi.hProcess);
        glog("已以当前权限跑一次 --guard（兜底，清不了驱动）");
    }
}

void worker(QString baseUrl) {
    glog("守护安装检查开始");
    const QString exe = ensureNetdiag(baseUrl);
    if (exe.isEmpty()) return;

    if (taskExists()) {
        glog("计划任务 JfhNetGuard 已存在 → 跳过，不打扰");
        return;
    }
    if (!createTaskElevated(exe)) {
        runGuardCurrentUser(exe);   // UAC 被拒 / 失败时的兜底
    }
}

#endif // Q_OS_WIN

} // namespace

namespace GuardInstaller {

void ensureGuardAsync(const QString &baseUrl) {
#ifdef Q_OS_WIN
    bool expected = false;
    if (!g_started.compare_exchange_strong(expected, true)) return; // 幂等：只跑一次
    std::thread(worker, baseUrl).detach();
#else
    Q_UNUSED(baseUrl);
#endif
}

} // namespace GuardInstaller
