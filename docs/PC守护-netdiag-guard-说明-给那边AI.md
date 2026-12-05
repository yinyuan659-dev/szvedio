# PC 守护（netdiag --guard）——给负责 PC 编译打包的 AI

目的：同行软件在客户本机给我们限速 / 丢包、改系统代理 / hosts / 防火墙 / DNS，甚至硬杀我们的安装器，
卡登录、不让安装。做法：让 netdiag 以守护模式常驻跑，自动把这些手法清掉。

后端 / netdiag 的 Go 代码我（另一个窗口）已改好并提交（Aifs 仓库 commit 732706b，`tools/netdiag/guard.go` +
`main.go` + `util.go`）。**下面这几步是 PC 侧，需要你编译，不要改我上面提交的后端 / Java / 面板代码。**

---

## 1. 重新编译 netdiag.exe（带 --guard）

- 目录 `E:\javafx\Acard\aic\Aifs\tools\netdiag`，Go 工程。
- 命令（Go 在 `E:\game\tools\go`）：
  ```
  set GOOS=windows & set GOARCH=amd64 & set CGO_ENABLED=0
  go build -buildvcs=false -ldflags "-s -w" -o netdiag.exe .
  ```
- 版本号 `toolVersion` 还是 `1.0.0`（没改）。新版和旧版的区别：命令行带 `--guard` 时静默跑、自动清理、
  不弹控制台。手动双击那版行为完全不变。
- 自测：`netdiag.exe --guard`（**会真的改本机网络**，在干净测试机上跑）。它不开控制台、不弹 UAC，
  跑完在 exe 旁生成 `netdiag_guard.txt`（记录发现几项、自动处理几项）。有发现才上传报告到
  `/api/netdiag/upload`，总后台「网络诊断报告」页能看到，前缀【守护】/【守护·已自动处理】。

守护模式会自动修的项（能明确判定是别人在卡我们的）：同行 WinDivert 流量驱动 / NetLimiter 限速软件、
系统代理指向死端口 / PAC / 自动检测、hosts 劫持我们或常用域名（修前先备份）、防火墙拦我们的程序、
DNS 劫持、被禁用的网络系统服务。**不碰**要重启的 Winsock 重置、**不改**系统时间。
清驱动 / 停服务这类要管理员，只有被 SYSTEM / 管理员身份拉起时才会做（非管理员时自动跳过那几项）。

## 2. 怎么拉起 netdiag --guard（二选一，建议都做，①为主）

### ① 首选：让 zjc_worker 系统服务定时拉起（最稳，不弹 UAC，抗同行硬杀）

zjc_worker 已经是 SYSTEM 权限的 Windows 服务 + 看门狗（被杀 1 秒由 SCM 自动拉回），而且本来就会
从服务器下载文件安装。让它顺带下载 netdiag.exe、按固定间隔（建议 10~15 分钟）用 SYSTEM 身份跑
`netdiag.exe --guard`。SYSTEM 本身是管理员，不弹 UAC，能清驱动 / 停服务。

要改的（都在 `E:\javafx\Acard\aic\Aifs`）：
- `zjc_worker.cpp`：
  - 安装时把 netdiag.exe 一并复制到 `%ProgramData%\zjc_worker\`（和 zjc_worker.exe、WinDivert 同目录；
    参考现有 `copyToServiceDir`）。
  - 在 `workerMain` 里（服务模式）起一条定时线程：每 10~15 分钟，用 `CreateProcessW` 以
    `DETACHED_PROCESS | CREATE_NO_WINDOW` 拉起 `%ProgramData%\zjc_worker\netdiag.exe --guard`
    （SYSTEM 继承，天然管理员）。开机 / 服务启动后先跑一次。不要阻塞主循环、不要等它返回。
  - 可选：被同行 taskkill 盯着 netdiag.exe 时，靠这条定时线程下次自然重试即可，不用单独看门狗。
- 下发 netdiag.exe 给 zjc_worker：两种接法，挑一种——
  - **A（省事）**：把 netdiag.exe 当成和 WinDivert 一样的随附文件，和 zjc_worker 三件套一起放在
    `dl.jinfenghuang.vip/updatesoft/zjc/` 下，zjcinstaller / zjc_worker 下载清单里加上 `netdiag.exe`。
    后端 `ZjcWorkerService.FILE_NAMES` 现在是 `{zjc_worker.exe, WinDivert.dll, WinDivert64.sys}`，
    可加 `netdiag.exe`（这块 Java 归我改也行，你定了接法告诉我）。
  - **B（独立）**：zjc_worker 自己单独 GET `dl.jinfenghuang.vip/updatesoft/netdiag.exe`（守护 exe 本来就
    在这个地址，是总后台「网络诊断」那版）。简单，但版本和 zjc 下发不联动。
- `zjc_worker/CMakeLists.txt`、`build_zjc_worker.bat`：zjc_worker 的构建不含 netdiag，netdiag 单独编。
  只要运行期 netdiag.exe 在 `%ProgramData%\zjc_worker\` 就行。

### ② 兜底：Aifs 进主页后拉起一次

`main.cpp` 里 `ZjcInstaller::ensureInstalledAsync(...)` 附近（登录成功进主页后），下载 netdiag.exe 到
`%ProgramData%\zjc_worker\`（没有就下），`ShellExecute` 拉起 `netdiag.exe --guard`。
- 如果用普通用户身份拉（不加 runas），不弹 UAC 但清不了驱动——只能做代理 / hosts(需管理员,会跳) 这些
  非管理员项，价值有限；**真正清驱动还得靠 ①的 SYSTEM 服务**。所以 ② 只是「服务没装上时也有点守护」。
- 不要每次进主页都 runas 弹 UAC（体验差）。

## 3. 部署顺序（都归用户说了才做，不要自己部署）

1. 编出新 netdiag.exe，替换 `dl.jinfenghuang.vip/updatesoft/netdiag.exe`（流程见修改日志 12-02 那条，
   走部署脚本 Upload-File，旧版已备份在 `/opt/yql/backup/netdiag/`）。
2. 编出新 zjc_worker 三件套（+ 若用接法 A 把 netdiag.exe 放进 zjc 目录），传
   `dl.jinfenghuang.vip/updatesoft/zjc/`，总后台「zjc_worker」页把 `zjc.worker.version` 调高（+ 必要时
   开一次 forceReinstall 推新版，推完关掉）。
3. 编出新 Aifs（含 ②兜底 + 新版本号），走 PC 正常打包发布。

## 4. 待确认 / 没做的

- 定时间隔、第一次跑的时机，按你对 zjc_worker 的了解定，10~15 分钟是我的建议。
- 同行「不让安装」的**具体表现**用户只说了「安装包双击没反应或一闪就没了」（像安装器进程被硬杀）。
  如果是安装器被按进程名杀，守护清掉同行的驱动 / 服务后应能缓解；但如果同行有独立的「杀我方进程」
  模块，可能还要在 netdiag guard 里加「识别并停掉那个模块」，这要等拿到被卡机器的诊断报告才能加针对项。
- guard 清驱动那条路还没在真有竞品驱动的机器上实测过。
