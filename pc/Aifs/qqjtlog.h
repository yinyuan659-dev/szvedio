#ifndef QQJTLOG_H
#define QQJTLOG_H

#include <QDebug>
#include <QString>

/**
 * Q 键鼠标抓拍的排查日志：程序目录下的 qqjt.txt（12-31，查「快速多次选范围就崩溃」）。
 *
 *   - 每一步开始 / 结束都写，一行一落盘：崩了以后最后一行就是出事的地方。崩溃位置由 main.cpp 的崩溃处理直接补在后面。
 *   - 追加写，重开程序不清空；超过 2MB 把旧的挪到 qqjt.old.txt。
 *   - 任何线程都能调。只写选区大小、编码器、耗时这些，不写账号、密码。
 *
 * 用法：QQJT << "选区 " << w << "x" << h;
 */
void qqjtLog(const QString &message);
/** 电脑情况：程序版本、系统、显卡和驱动版本 */
QString qqjtMachine();
/** 程序现在占的 GDI / USER 对象、句柄、内存：一直涨就是有东西没释放 */
QString qqjtResources();

class QqjtLine
{
public:
    QqjtLine() : m_stream(&m_text) { m_stream.noquote().nospace(); }
    ~QqjtLine() { qqjtLog(m_text); }
    QDebug &stream() { return m_stream; }

private:
    QString m_text;      // 必须排在 m_stream 前面（先构造）
    QDebug m_stream;
};

#define QQJT QqjtLine().stream()

#endif // QQJTLOG_H
