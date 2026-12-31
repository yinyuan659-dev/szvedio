#include "qqjtlog.h"

#include <QCoreApplication>
#include <QDateTime>
#include <QFile>
#include <QMutex>
#include <QMutexLocker>
#include <QSysInfo>
#include <QThread>

#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <psapi.h>
#endif

#ifndef PHOENIX_VERSION_STR
#define PHOENIX_VERSION_STR "?"
#endif

namespace {

constexpr qint64 kMaxBytes = 2LL * 1024 * 1024;

quintptr threadId()
{
#ifdef Q_OS_WIN
    return quintptr(GetCurrentThreadId());      // 和崩溃记录里的 thread= 对得上
#else
    return quintptr(QThread::currentThreadId());
#endif
}

} // namespace

void qqjtLog(const QString &message)
{
    if (!QCoreApplication::instance()) return;
    static QMutex mutex;
    QMutexLocker lock(&mutex);
    static const QString dir = QCoreApplication::applicationDirPath();
    static QFile *file = new QFile(dir + QStringLiteral("/qqjt.txt"));      // 不释放：退出时别的线程可能还在写
    if (file->isOpen() && file->size() > kMaxBytes) file->close();
    if (!file->isOpen()) {
        if (file->size() > kMaxBytes) {
            const QString old = dir + QStringLiteral("/qqjt.old.txt");
            QFile::remove(old);
            QFile::rename(file->fileName(), old);
        }
        // 不缓冲：写完这一行就交给系统了，程序马上崩也丢不了
        if (!file->open(QIODevice::WriteOnly | QIODevice::Append | QIODevice::Unbuffered)) return;
    }
    file->write((QDateTime::currentDateTime().toString(QStringLiteral("[MM-dd hh:mm:ss.zzz] "))
                 + QStringLiteral("T%1 ").arg(threadId()) + message + QStringLiteral("\r\n")).toUtf8());
}

QString qqjtMachine()
{
    QString text = QStringLiteral("程序 " PHOENIX_VERSION_STR "，") + QSysInfo::prettyProductName() + QStringLiteral(" ")
                 + QSysInfo::kernelVersion() + QStringLiteral("，CPU ") + QString::number(QThread::idealThreadCount()) + QStringLiteral(" 线程");
#ifdef Q_OS_WIN
    QStringList seen;
    DISPLAY_DEVICEW dev = {};
    dev.cb = sizeof(dev);
    for (DWORD i = 0; EnumDisplayDevicesW(nullptr, i, &dev, 0); ++i, dev.cb = sizeof(dev)) {
        QString gpu = QString::fromWCharArray(dev.DeviceString);
        const QString key = QString::fromWCharArray(dev.DeviceKey);         // \Registry\Machine\System\...
        const QString root = QStringLiteral("\\Registry\\Machine\\");
        if (key.startsWith(root, Qt::CaseInsensitive)) {
            wchar_t version[64] = {};
            DWORD bytes = sizeof(version);
            if (RegGetValueW(HKEY_LOCAL_MACHINE, reinterpret_cast<LPCWSTR>(key.mid(root.size()).utf16()), L"DriverVersion",
                             RRF_RT_REG_SZ, nullptr, version, &bytes) == ERROR_SUCCESS) {
                gpu += QStringLiteral("（驱动 ") + QString::fromWCharArray(version) + QStringLiteral("）");
            }
        }
        if (!seen.contains(gpu)) seen << gpu;                               // 一块显卡的每个接口都会列一次
    }
    text += QStringLiteral("，显卡 ") + seen.join(QStringLiteral(" / "));
#endif
    return text;
}

QString qqjtResources()
{
#ifdef Q_OS_WIN
    const HANDLE self = GetCurrentProcess();
    DWORD handles = 0;
    GetProcessHandleCount(self, &handles);
    PROCESS_MEMORY_COUNTERS_EX mem = {};
    mem.cb = sizeof(mem);
    GetProcessMemoryInfo(self, reinterpret_cast<PROCESS_MEMORY_COUNTERS *>(&mem), sizeof(mem));
    return QStringLiteral("GDI %1 USER %2 句柄 %3 内存 %4MB")
        .arg(GetGuiResources(self, GR_GDIOBJECTS)).arg(GetGuiResources(self, GR_USEROBJECTS)).arg(handles)
        .arg(qulonglong(mem.PrivateUsage) / (1024 * 1024));
#else
    return QString();
#endif
}
