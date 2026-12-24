# szvedio

金凤凰相关工程、工具、文档的合并仓库（2026-12-05 从原来各自的仓库和目录整理，含 iOS）。

**2026-12-05 起只维护本仓库**：下表「来源仓库」那一列（yinyuan1990 名下的各个仓库）不再维护，只是记录当时从哪个提交导出的。

## 目录

| 目录 | 内容 | 来源仓库 | 分支 | 提交 | 提交时间 |
|---|---|---|---|---|---|
| `android/yql-android` | 金凤凰 安卓 | https://github.com/yinyuan1990/yql-android.git | main | `a1d3a3e` | 2026-11-20 15:15 |
| `android/jfhcs` | 金凤凰 cs 版 安卓 | https://github.com/yinyuan1990/jfhcs.git | main | `fee7365` | 2026-11-20 15:23 |
| `android/jfh2` | 金凤凰2 安卓（2026-12-05 从 jfhcs `fee7365` 复制，包名 `com.fz.yqlandroid.jfh2`） | 只在本仓库，没有单独的仓库 | | | |
| `android/srtapp` | 健康养生 安卓 | https://github.com/yinyuan1990/srtapp.git | main | `14d5edf` | 2026-11-20 15:15 |
| `android/android-otg` | OTG 安卓 | https://github.com/yinyuan1990/android-otg.git | main | `2574fe4` | 2026-11-07 16:49 |
| `android/test-android` | 测试 安卓 | https://github.com/yinyuan1990/test-android.git | main | `57c9a8d` | 2026-10-08 23:40 |
| `ios/srs_yql` | iOS（要在 Mac 上用 Xcode 编译） | https://github.com/yinyuan1990/srs_yql.git | srs-yql-fz | `8952ce7` | 2026-11-12 17:19 |
| `ios/jfh_admin` | iOS 管理端（二级代理名下的子帐户用，2026-12-23 新建，Bundle ID `com.ai.yql.admin`，要在 Mac 上用 Xcode 编译） | 只在本仓库，没有单独的仓库 | | | |
| `pc/Aifs` | PC 主版 | https://github.com/yinyuan1990/aifs-pc.git | master | `71a9231` | 2026-12-03 23:37 |
| `pc/aifs-pc-otg` | PC-OTG | https://github.com/yinyuan1990/aifs-pc-otg.git | master | `bd8ef19` | 2026-12-02 19:22 |
| `server/ai-device-control-demo` | 后端 | https://github.com/yinyuan1990/houduan-jfh.git | master | `f0c708c` | 2026-12-05 17:10 |
| `server/admin-panel` | 总后台 | https://github.com/yinyuan1990/houduan-zdl.git | master | `2f9f8dc` | 2026-12-05 17:10 |
| `server/agent-panel` | 子代理 | https://github.com/yinyuan1990/houduan-ejdl.git | master | `19d1b53` | 2026-12-05 17:10 |
| `server/deploy` | 后端 / 面板部署脚本 | 原 `aic\deploy`（不是 git 仓库） | | | |
| `tools/节点部署工具` | SRS / SRT 节点一键部署（源码 + `dist` 里的 exe 和 mediamtx 包） | 原 `aic\文档\srs-deploy-tool` | | | |
| `tools/安卓打包工具` | 安卓打包上传工具（源码 + `dist\安卓打包上传.exe`） | 原 `E:\yql\安卓打包工具` | | | |
| `tools/安卓签名` | 安卓签名文件 | 原 `E:\jfh\tools\安卓签名` | | | |
| `docs` | 修改日志、安全记录、接力文档 | 原 `E:\yql` | | | |
| `env` | 新电脑装运行环境用：`setup-env.ps1`、组件清单 `manifest.json`、`vs2022.vsconfig`、解压用的 7z | | | | |

## 新电脑上怎么用

前提：有 E 盘（工程和脚本里写的都是 `E:\` 开头的绝对路径）、已装 Git。

1. 克隆本仓库（放哪都行，比如 `E:\szvedio`）。
2. 在仓库目录里运行 `powershell -ExecutionPolicy Bypass -File env\setup-env.ps1 -SetEnv`。它会：
   - 把原来的路径（`E:\sb\ios-android\...`、`E:\javafx\Acard\aic\...`、`E:\yql\安卓打包工具` 等）建成指向本仓库目录的链接，脚本和文档里的老路径照样能用；
   - 从本仓库 Releases 的 `env-20261205` 下载运行环境压缩包，校验后解压到原来的位置（`E:\game\tools\...`、`E:\javafx\Acard\aic\qt`、`vcpkg`、`E:\yql\tools`）。组件和大小见 `env\manifest.json`。
3. 手工装 VS 2022：`vs_community.exe --installPath E:\soft\vs\Community --config env\vs2022.vsconfig`（装到这个位置是因为 `pack.bat` 和编译脚本里写的是它）。
4. 把服务器密码文件 `deploy_pass.txt` 放到 `server\deploy\`（不在仓库里，要另外带）。

各自怎么打包：

- PC：先编译再跑 `pack.bat`，步骤见 `docs\PC-Qt打包环境说明-给那边AI.md`。
- 安卓：运行 `tools\安卓打包工具\dist\安卓打包上传.exe`，配置在 exe 旁边的 `打包配置.json`（第一次运行自动生成）。
- 节点部署：运行 `tools\节点部署工具\dist\SRS-SRT-Node-Deploy.exe`；要重新打这个 exe，先 `set PATH=E:\game\tools\venv-srs-deploy\Scripts;%PATH%` 再跑 `build.bat`。

## 说明

- 各工程是导出时那个提交的文件快照，不带提交历史，也不带当时没提交的改动。例外：`pc/Aifs` 的 `pack.bat`、`pack2.bat` 在原仓库里是被忽略的，这里额外带上了。
- `ios/srs_yql` 只带了当时在用的 `srs-yql-fz` 分支的那个提交，原仓库的其它分支（`main`、`srs`、`webrtc-cj`、`2026-6-1`）没带。`env\setup-env.ps1` 没有给它建老路径（`E:\sb\ios`）的链接，iOS 要在 Mac 上编译。
- `android/jfh2`（金凤凰2）只在本仓库里，改它就直接在这里提交。打包工具发版时「版本号提交 git」这一步提交的也是本仓库（用本仓库自己的身份）。签名在 `tools\安卓签名\jfh2`。
- 服务器登录密码不在仓库里：`deploy_pass.txt`、`servers-secret.md` 没带，文档里出现的地方替换成了「【已打码】」。
- 文档和脚本里写的路径还是原电脑上的（`E:\sb\...`、`E:\javafx\...`、`E:\yql\...`、`E:\game\tools\...`），靠上面第 2 步的链接和解压位置对上。
- 没带的环境：VS 2022 和 Windows SDK（要安装）、Qt Creator、Git。
- 安卓的 Gradle 8.11.1 和依赖缓存带了（`android-gradle-home`，是 2026-12-05 用打包工具打 jfhcs 47.0 时下载的）；其它工程缺的依赖第一次打包时会联网补。
