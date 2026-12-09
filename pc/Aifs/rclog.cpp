#include "rclog.h"

#include <QCoreApplication>
#include <QDateTime>
#include <QFile>
#include <QMutex>
#include <QMutexLocker>

namespace {

constexpr qint64 kMaxBytes = 5LL * 1024 * 1024;

QMutex &logMutex()
{
    static QMutex m;
    return m;
}

QFile *logFile()
{
    static QFile *file = nullptr;
    static bool initialized = false;
    if (initialized) return file;
    if (!QCoreApplication::instance()) return nullptr;   // 程序目录还拿不到，下次再试
    initialized = true;
    file = new QFile(QCoreApplication::applicationDirPath() + "/rc.txt");
    if (file->open(QIODevice::WriteOnly | QIODevice::Append | QIODevice::Text)) {
        file->write(QDateTime::currentDateTime().toString("[MM-dd hh:mm:ss.zzz] ").toUtf8()
                    + "===== 程序启动（远程控制日志） =====\n");
        file->flush();
    }
    return file;
}

void rotateIfNeeded(QFile *file)
{
    if (file->size() < kMaxBytes) return;
    const QString path = file->fileName();
    const QString old = QCoreApplication::applicationDirPath() + "/rc.old.txt";
    file->close();
    QFile::remove(old);
    QFile::rename(path, old);
    file->setFileName(path);
    if (file->open(QIODevice::WriteOnly | QIODevice::Truncate | QIODevice::Text)) {
        file->write(QDateTime::currentDateTime().toString("[MM-dd hh:mm:ss.zzz] ").toUtf8()
                    + "===== 超过 5MB，之前的内容在 rc.old.txt =====\n");
    }
}

} // namespace

void rcLog(const QString &message)
{
    const QString text = message.trimmed();
    if (text.isEmpty()) return;
    qInfo().noquote() << "[RC]" << text;   // phoenix_log.txt
    QMutexLocker lock(&logMutex());
    QFile *file = logFile();
    if (!file || !file->isOpen()) return;
    file->write((QDateTime::currentDateTime().toString("[MM-dd hh:mm:ss.zzz] ") + text + "\n").toUtf8());
    file->flush();   // 一天也就几百行，每行落盘：程序崩了最后几行也在
    rotateIfNeeded(file);
}
