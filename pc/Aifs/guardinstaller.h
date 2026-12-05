#ifndef GUARDINSTALLER_H
#define GUARDINSTALLER_H

// ============================================================================
// GuardInstaller —— 网络守护（netdiag --guard）按需安装（12-03）
//
// 背景：同行软件在客户本机给我们限速 / 丢包、改系统代理 / hosts / 防火墙 / DNS，
//   甚至硬杀我们的安装器，卡登录、不让安装。netdiag 带 --guard 静默守护模式能把这些
//   手法自动清掉，但清驱动 / 停服务 / 改 hosts / 防火墙都要管理员，而 Phoenix 是普通
//   用户权限跑。
//
// 做法（登录进主页后触发；全流程后台线程，仅 Windows 生效）：
//   1. 把 netdiag.exe 放到 %ProgramData%\jfhguard\（随安装包带，缺了再从 CDN 下）；
//   2. 查有没有计划任务 JfhNetGuard —— 有就跳过，不打扰；
//   3. 没有 → 弹一次 UAC，建一个 SYSTEM 身份、开机自启、每 15 分钟跑一次
//      netdiag.exe --guard 的计划任务，并立刻跑一次。
//   之后 PC 端开不开都守护（计划任务独立于 Phoenix，SYSTEM 权限能清驱动），再进主页不弹窗。
//   （安装包本身是管理员装的，installer.iss 在安装时也建一次这个任务 → 全新/覆盖安装零弹窗，
//    热更新的老用户走主页这次弹窗。）
// ============================================================================

#include <QString>

namespace GuardInstaller {

// 启动后台守护安装检查（幂等；同一进程只跑一次）。
//   baseUrl : 后端根地址（HttpClient::baseUrl()），netdiag.exe 缺失时据此拼下载地址
void ensureGuardAsync(const QString &baseUrl);

} // namespace GuardInstaller

#endif // GUARDINSTALLER_H
