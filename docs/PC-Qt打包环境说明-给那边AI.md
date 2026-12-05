# PC 端（Qt / GStreamer）打包环境说明

> 2026-12-02 整理。这台电脑重装过系统：**原来的 D 盘 = 现在的 E 盘（没有 D 盘）**；原来装在 C 盘的库（FFmpeg / GStreamer / Inno Setup）这次都放到 **`E:\game\tools`**，不要装 C 盘。
> 三个 Qt 工程共用这一套环境：金凤凰 `Aifs`、OTG `aifs-pc-otg`、coco/幻境pro `pc-coco`（输出 HuanJing.exe）。

## 零、那边 AI 要做的（不是「只打包」，是「编译 + 打包」两步）

环境和工程路径都已就绪，但 `pack.bat` 只做「拷 DLL + Inno 打安装包」，不编译。每个工程要这样走：

1. **先编译出 Release exe**（二选一）：
   - 命令行：先删掉该工程 `build\Desktop_Qt_6_10_3_MSVC2022_64bit-Release` 里旧的 `CMakeCache.txt`（里面是重装前的 D 盘路径），再用第三节的命令**编到这个目录**（`pack.bat` 默认就认它）。现成脚本 `E:\yql\tmp\build_aifs_release.bat <工程目录> <工程>\build\Desktop_Qt_6_10_3_MSVC2022_64bit-Release`。
   - 或在 Qt Creator 里配好套件（见第五节）→ 选 Release → 构建。
2. **跑 pack.bat**（在**普通 cmd**，不要带 vcvars64 的窗口）→ 出 `release\` 目录和 Inno 安装包。

> 现状：Aifs / aifs-pc-otg 我是编到 `build\cmd-release`（干净目录）验证过的，**没编到 pack.bat 认的 `Desktop_...Release` 目录**；那个目录里还是重装前的旧 exe + 旧 CMakeCache。所以那边第一步必须自己重编一次（删旧 cache 或用 Qt Creator 重配）。**pc-coco 的路径刚改好，还没编译实测过**，第一次编可能要处理个别残留问题。
> 想省事也可以把 `pack.bat` 里的 `BUILD_DIR` 改成命令行用的 `build\cmd-release`，这样「命令行编译 → pack.bat」一条龙。

## 一、环境装在哪（已装好，别重装）

| 组件 | 版本 | 位置 |
|---|---|---|
| Qt | 6.10.3 msvc2022_64 | `E:\javafx\Acard\aic\qt\6.10.3\msvc2022_64`（在 aic\qt 下，没搬） |
| Qt 模块 | Quick / Widgets / Network / QuickControls2 / Concurrent / Multimedia / ShaderTools / WebSockets / Core5Compat / WebEngineQuick / WebChannel | 同上，都齐 |
| CMake | Qt 自带 | `E:\javafx\Acard\aic\qt\Tools\CMake_64\bin\cmake.exe` |
| Ninja | Qt 自带 | `E:\javafx\Acard\aic\qt\Tools\Ninja\ninja.exe` |
| 编译器 | MSVC 2022（VC Tools 14.44.35207） | `E:\soft\vs\Community`，`...\VC\Auxiliary\Build\vcvars64.bat` |
| Windows SDK | 10.0.26100 | `E:\Windows Kits\10`（注册表已补，vcvars64 能找到 cl/rc/mt/link） |
| GStreamer | 1.26.6 msvc_x86_64 | `E:\game\tools\gstreamer\1.0\msvc_x86_64`（已把 `include\gstreamer-1.0\gst\webrtc\webrtc_fwd.h` 的两行 `#warning` 注释掉，MSVC 不认） |
| FFmpeg | gpl-shared（avcodec-62） | `E:\game\tools\ffmpeg`（include/lib/bin 全） |
| ONNX Runtime | 1.26.0 | `E:\game\tools\onnxruntime`（**只金凤凰 Aifs / OTG 用，pc-coco 不用**） |
| vcpkg（只用 turbojpeg） | — | `E:\javafx\Acard\aic\vcpkg\installed\x64-windows`（没搬） |
| Inno Setup | 6.6.1 | `E:\game\tools\InnoSetup6`（简体中文语言文件已补） |
| JDK | 17 | `E:\game\tools\jdk17` |

> 系统注册表这次补过（指向 E 盘已有文件，不是新装）：`HKLM\...\Microsoft SDKs\Windows\v10.0` 的 `InstallationFolder`、`...\Windows Kits\Installed Roots` 的 `KitsRoot10` 都指 `E:\Windows Kits\10\`；`...\VisualStudio\SxS\VS7` 的 `17.0` 指 `E:\soft\vs\Community\`。VS Installer 里看不到这份 VS（安装登记没恢复），要改 VS 组件得重跑 `E:\soft\VisualStudioSetup.exe`。

## 二、工程里写死的路径（原 D→E，原 C 盘库→E:\game\tools）

**金凤凰 `Aifs`、OTG `aifs-pc-otg` 已经改好并命令行编译验证过**（CMakeLists.txt、pack.bat、pack2.bat、installer.iss、make_manifest.ps1、run_debug.bat、run_release.bat、srt_test_push.bat、zjc_worker\build_zjc_worker.bat）。改动已提交推送（Aifs `18f790c`、aifs-pc-otg `bd8ef19`）。

**coco 版 `pc-coco` 还没改**，要打它的话改这几处（和 Aifs 一样的替换规则）：

`pc-coco\CMakeLists.txt`：
- `set(FFMPEG_ROOT "C:/ffmpeg")` → `"E:/game/tools/ffmpeg"`
- `set(GSTREAMER_ROOT "C:/PROGRA~1/gstreamer/1.0/msvc_x86_64")` → `"E:/game/tools/gstreamer/1.0/msvc_x86_64"`
- `set(VCPKG_ROOT "D:/javafx/Acard/aic/vcpkg/...")` → `"E:/javafx/Acard/aic/vcpkg/..."`
- （pc-coco 没有 ONNXRUNTIME_ROOT，不用管 onnx）

`pc-coco\pack.bat`：
- `QT_DIR=D:\javafx\...` → `E:\javafx\...`
- `FFMPEG_BIN=C:\ffmpeg\bin` → `E:\game\tools\ffmpeg\bin`
- `VCPKG_BIN=D:\javafx\...` → `E:\javafx\...`
- `GST_ROOT=C:\Program Files\gstreamer\1.0\msvc_x86_64` → `E:\game\tools\gstreamer\1.0\msvc_x86_64`
- `INNO_SETUP="C:\Program Files (x86)\Inno Setup 6\ISCC.exe"` → `"E:\game\tools\InnoSetup6\ISCC.exe"`
- `QT_ROOT=D:\javafx\...` → `E:\javafx\...`
- `BUILD_DIR` 用的是 `%~dp0build\Desktop_Qt_6_10_3_MSVC2022_64bit-Release`（相对路径，不用改，但那个目录的 CMakeCache 若是旧 D 盘路径要删掉重配）

`pc-coco\installer.iss`、`make_manifest.ps1`、`run_release.bat` 里若有 `D:\javafx` / `C:\ffmpeg` / `C:\Program Files\gstreamer` 一并照上面替换。

> 可以直接用这台现成的替换脚本：`E:\yql\tmp\fix_paths_1202.ps1`（按字节替换、只动路径、不坏编码/换行）。把它 `$files` 列表里加上 pc-coco 的文件，`-Apply` 跑即可。

## 三、命令行编译（不用开 Qt Creator）

```bat
call "E:\soft\vs\Community\VC\Auxiliary\Build\vcvars64.bat"
set "PATH=E:\javafx\Acard\aic\qt\Tools\CMake_64\bin;E:\javafx\Acard\aic\qt\Tools\Ninja;%PATH%"
cmake -S <工程目录> -B <工程目录>\build\cmd-release -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_PREFIX_PATH=E:/javafx/Acard/aic/qt/6.10.3/msvc2022_64
cmake --build <工程目录>\build\cmd-release
```

现成脚本：`E:\yql\tmp\build_aifs_release.bat [工程目录] [构建目录]`（默认 Aifs）。Aifs 和 aifs-pc-otg 都已用它编过，Release exe 和线上版本一样大。

## 四、打包（pack.bat）

- **要在普通 cmd 里跑 pack.bat，不要在带 vcvars64 的窗口里跑**。否则 Qt 的 windeployqt 会从 Windows SDK 多拷 `dxcompiler.dll` / `dxil.dll`、换掉 `d3dcompiler_47.dll`，安装包大 4.5MB。（Aifs 日志里的老坑）
- pack.bat 读的是 `BUILD_DIR`（Qt Creator 的 `Desktop_Qt_6_10_3_MSVC2022_64bit-Release`）。打包前要么在 Qt Creator 里把这个套件目录重新配置并编一次，要么把 `BUILD_DIR` 改成命令行的 `build\cmd-release` 并先 cmake 编好。原有的 `Desktop_Qt_...` 目录里的 CMakeCache.txt 还是旧 D 盘路径，要删掉重配。
- pack.bat 末尾调 Inno Setup 生成安装包；退出码 1 往往只是末尾「按任意键」，不是失败。
- `zjc_worker.exe` 是独立工程（`<工程>\zjc_worker\build_zjc_worker.bat`），不随主程序编，要单独编。

## 五、Qt Creator 套件

用户目录下的 Qt Creator 配置随 C 盘没了。第一次打开要重新建一个套件：Qt 版本选 `E:\javafx\Acard\aic\qt\6.10.3\msvc2022_64\bin\qmake.exe`，编译器选 MSVC 2022 x64，CMake 和 Ninja 用 Qt 自带的那两个。

## 六、版本号在哪

每个工程 `CMakeLists.txt` 顶部 `set(PHOENIX_APP_VERSION "x.y.z")`：Aifs = 8.8.8、aifs-pc-otg = 1.0.19、pc-coco = 1.2.2（HuanJing）。pack.bat 会读它写进 manifest。

## 七、注意

- coco（pc-coco）是另一套项目、用另一台服务器，**不要和金凤凰 Aifs 混改**。但 Qt 编译环境是同一套（上面这些）。
- 签名：PC 端不需要安卓那种签名；安装包由 Inno Setup 出。
- 三个工程的 `build\` 下可能有重装前残留的构建目录（CMakeCache 指向旧 D 盘），编不动就先删掉对应构建目录重新 cmake。

---

## 八、coco/幻境pro 后端已迁移（2026-12-03 补充，影响 pc-coco 的服务器地址）

coco 这套的**后端和 SRS 都换了新服务器 + 新域名**（iOS 侧已改完并改名「零境」；PC 端 pc-coco 的服务器地址也已同步改好，见下）：

- 新 app 后端：`8.149.238.17`（阿里云杭州，docker 全栈已部署、线上库已恢复、运行中）
- 新 SRS 节点：`47.110.78.93`（SRS 6.0.184 + nginx 基础防护）
- 新域名：`asccoco.com`（API/WSS/下载都走它；**正在 ICP 备案，备案通过前该域名被阿里云拦截、对外不可用**）
- 旧域名 `cocoaihj.com` 已废弃、不解析。

### pc-coco 已由 coco 这边的窗口改完并打包（2026-12-03 下午更正）——那边 AI 不用动 pc-coco

> 更正：本节上午的版本写的是「pc-coco 要改的源码」并让那边 AI 去改，其中第 3 条的行号和域名还是错的
> （当时搜到的是 `pc-coco\build\` 里的旧副本）。用户已明确：**pc-coco 归 coco 这边的窗口，那边 AI 管的是金凤凰那一套**。
> 下面是实际已经做完的改动，仅供知悉。

已改（未提交 git，工作区改动）：

1. `pc-coco\httpclient.cpp` 第 42 行：`https://api.cocoaihj.com` → `https://asccoco.com`
2. `pc-coco\httpclient.cpp` 第 100 行：`wss://ws.cocoaihj.com/ws` → `wss://asccoco.com/ws`
3. `pc-coco\Main.qml` 第 82 行自动更新地址：`https://update.cocoaihj.com/updatesoft/hjversion.json` → `https://asccoco.com/updatesoft/hjversion.json`
4. `pc-coco\make_manifest.ps1`：`manifest.json` 的 `baseUrl` 模板和 `hjversion.json` 的 `downloadUrl` 从 `update.cocoaihj.com` 改为 `asccoco.com`
5. `pc-coco\pack.bat`（被 .gitignore 忽略）：两行提示文字里的域名同步改掉
6. 版本号 1.2.2 → **1.2.3**（`CMakeLists.txt` 的 `PHOENIX_APP_VERSION` + `autoupdater.cpp` 的兜底宏）

已编译打包：`build\Desktop_Qt_6_10_3_MSVC2022_64bit-Release`（旧的 D 盘 `CMakeCache.txt` 改名为 `CMakeCache.txt.old-D-drive` 后重新配置），
产物 `installer_output\HuanJing_Setup_1.2.3.exe`、`release.zip`、`release\`（含 `manifest.json`）。

没改的：`installer_output\publish.ps1` 仍指向旧服务器 `8.162.5.160` 和旧 CDN 域名，**现在不能直接用它发布**。

### 不用改的

- SRS 的 host/ip 是登录后由后端 `/api` 下发的（运行时参数 `startTest(mode, host, ...)`），pc-coco 不写死，无需改。后端里流节点 IP 已经改成新 SRS `47.110.78.93`。

### 注意

- **域名备案通过前**，pc-coco 改了也连不上（`asccoco.com` 被阿里云按 SNI/HTTP 拦截），和 iOS 一样要等备案。备案通过后再联调。
- pc-coco 版本号在 `CMakeLists.txt` 顶部 `set(PHOENIX_APP_VERSION "1.2.3")`（HuanJing）。PC 端显示名没改（仍是「幻境」/HuanJing），是否改成「零境」由用户定。
- 已装的老版本（≤1.2.2）检查更新走的是旧域名 `update.cocoaihj.com`（已不解析），**收不到这次更新**，只能手动装 1.2.3。

