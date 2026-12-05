# 主服务器 47.99.177.3 换公网 IP 操作手册（2026-11-04 夜间准备）

不含任何密码。节点密码只在 `d:\sb\ios-android\srtapp\servers-secret.md`，脚本运行时读取、用完即删临时文件。

## 一、现状（11-04 23:5x 只读核查）

| 位置 | 用到旧 IP 的地方 | 换 IP 时怎么处理 |
|---|---|---|
| iOS / 安卓 / PC 客户端 | 无（都连 `api.jinfenghuang.vip`，走 CDN） | 不用改 |
| `api.jinfenghuang.vip`、`dl.jinfenghuang.vip` | 阿里云 CDN（cdngslb）回源 | CDN 回源改新 IP（可提前加备用源站） |
| `ws.jinfenghuang.vip` | 另一家 CDN（CNAME 到 initqq.com）回源 | 同上 |
| `api` / `ws` / `dl` / `s1` / `s2` `.147258yql.cn` | **A 记录直接指向 47.99.177.3**（IP 就是从这里暴露的） | **换之前删掉**，不要指向新 IP |
| 5 台节点（110 / 121 / 118 / 103 / 154） | `srs.conf` 回调 4 处、`mediamtx.yml` 鉴权 + 回调 5 处、`mediamtx-stats-report.service` 1 处、`/etc/yql/node-agent.api` 备用地址 1 处、fail2ban 白名单 | 改成主机名 `yql-main`（`/etc/hosts`），换 IP 时只改 hosts |
| 节点 fail2ban 白名单 | 后端每 2 分钟下发 | 后端 `SshGuardService` 已改读 `system_config.main_server_ips`（commit 见修改日志 2z10） |
| 主服务器 `/opt/yql/.env` `SERVER_IP` | 拼 `FILE_UPLOAD_URL_PREFIX=http://IP:10003/uploads`（每天约 18 次访问，**会把 IP 带给客户端**） | 改新 IP + 蓝绿部署；后续改成走域名 |
| 数据库 `system_config.auto_block_whitelist` | 含 47.99.177.3 | **切换前加上新 IP**（过渡期新旧都留） |
| 数据库 `device_screenshot.file_url`（7 条）、`users.avatar`（2 条） | 存的是 `http://47.99.177.3:10003/uploads/...` | 切换后 SQL 把旧 IP 替换成新 IP（先备份这两张表的相关行），否则这几张图打不开 |
| 部署脚本 `deploy\_common.ps1`、总后台书签 `IP:10001` | 写着旧 IP | 换完改 |

关键约束：**MediaMTX 改 `authHTTPAddress` 会重启它的全部服务（该节点推流全断重连）**（源码 `internal/core/core.go` `closeAuthManager → closePathManager`），改 `runOn*` 会重建路径。SRS 有 `ExecReload=kill -HUP`，改回调不断流。所以：先在低峰把节点配置改成主机名（阶段 A），换 IP 时只改 `/etc/hosts`（阶段 B，不重载任何服务）。

## 二、阶段 0：今晚 / 明早之前（控制台操作，对线上无影响）

1. 域名控制台删 `api` / `ws` / `s1` / `s2` `.147258yql.cn` 解析；`dl.147258yql.cn` 改 CNAME 到 `dl.jinfenghuang.vip` 的 CDN 或删除（删除则极少数老版本更新页打不开）。
2. ECS「转换为弹性公网 IP」（IP 不变、不断网，只改计费方式）。
3. 申请一个新 EIP（同地域，先**不绑定**），记下新 IP，不要写进任何公开位置。
4. 两家 CDN 回源：把新 IP 加为**备用源站**（主源站仍 47.99.177.3）。换 IP 时旧 IP 一断，CDN 自动回落到新 IP。
5. 部署后端（含 `SshGuardService` 改动的那批）后，执行 `system_config.main_server_ips = 47.99.177.3,<新IP>`，2 分钟后节点白名单带上新 IP；`auto_block_whitelist` 追加新 IP。

## 三、阶段 A：明早低峰，节点改用主机名（需用户同意）

脚本：`D:\yql\tmp\ipchg_phaseA.sh`，运行器 `D:\yql\tmp\ipchg_nodes_run.ps1`。默认演练，不改任何东西；改动前每个文件备份为 `*.bak.ipchg.<时间>`。

```powershell
# 演练（只读）
powershell -File D:\yql\tmp\ipchg_nodes_run.ps1 -Script D:\yql\tmp\ipchg_phaseA.sh
# A1：5 台都做 SRS + 统计服务（不断流）
powershell -File D:\yql\tmp\ipchg_nodes_run.ps1 -Script D:\yql\tmp\ipchg_phaseA.sh -Prefix "APPLY=1;STEP=safe"
# A2：MediaMTX（该节点推流会断开重连一次），逐台、挑当时没流的先做
powershell -File D:\yql\tmp\ipchg_nodes_run.ps1 -Script D:\yql\tmp\ipchg_phaseA.sh -Prefix "APPLY=1;STEP=mtx" -Only 118.178.33.144
```

11-04 23:5x 时 MediaMTX 在推路数：110 = 20、121 = 1、118 / 103 / 154 = 0。
每步后验证：节点 `getent hosts yql-main` = 47.99.177.3，`curl http://yql-main:9999/actuator/health` = 200，后端日志有 `/api/mediamtx/auth`、`/api/srs/on_publish` 回调，测试号推流 / 观看正常。

## 四、阶段 B：切换（预计断 3–5 分钟，挑低峰）

1. 确认没有别的窗口在部署。
2. ECS 解绑 47.99.177.3 的 EIP → 绑新 EIP（旧 EIP **先保留不释放**，用于回滚）。
3. CDN：确认已回落到备用源站（新 IP）；再把新 IP 改成主源站、删掉旧 IP。
4. 节点：`powershell -File D:\yql\tmp\ipchg_nodes_run.ps1 -Script D:\yql\tmp\ipchg_switch.sh -Prefix "NEW_IP=<新IP>"`（只改 `/etc/hosts`，不重载服务；输出每台 health 应为 200）。
5. 主服务器：`.env` `SERVER_IP=<新IP>`，蓝绿部署一次让上传地址生效；`deploy\_common.ps1` 改主机地址（新 IP 首次连接 plink 要重新认主机指纹，同一台机器指纹不变）。
6. 验证：iOS / 安卓 / PC 登录、推流、观看、WS 在线状态、总后台（`<新IP>:10001`）。
7. 稳定后：`main_server_ips = <新IP>`；`auto_block_whitelist` 去掉旧 IP；`device_screenshot.file_url`、`users.avatar` 旧 IP 替换成新 IP；安全组 22 / 10001 / 10003 只放行自己的 IP（上传只有本地用；iOS 头像全库只有 5 个，限制后别人的头像图显示不出，可接受）；3306 / 27017 / 5733 确认不对公网。

## 五、回滚

- 节点：`ipchg_switch.sh` 带 `NEW_IP=47.99.177.3` 再跑一次。
- ECS：解绑新 EIP，绑回旧 EIP；CDN 主源站改回旧 IP。
- 阶段 A 的配置改动：各文件有 `*.bak.ipchg.<时间>` 备份，可原样拷回（SRS `systemctl reload srs`；MediaMTX 自动重载，会断流一次）。

## 六、遗留

- 上传地址 `http://IP:10003/uploads`：用户确认上传只是本地自己用；iOS 上传头像的返回值和截图地址里带 IP（全库 5 个头像、7 张截图）。攻击者 103.214.175.86 在 11-03 打过 10003 端口 109 次（上传 txt 再读回来、列目录），现在列目录 404、测试上传接口 403。新 IP 的 10003 只放行自己的 IP。
- 总后台改为只用域名访问，或 10001 只放行自己的 IP。
- 第三方出口 IP 白名单：用户确认没有短信 / 支付 / 推送等，无需处理。
