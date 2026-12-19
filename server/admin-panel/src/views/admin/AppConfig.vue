<template>
  <div class="app-config">
    <LoginPublishModeCard />

    <!-- App 强制更新 -->
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>App 强制更新（iOS / Android / PC主版 / PC-OTG / OTG专版）</span>
          <el-button :loading="loading" size="small" @click="loadUpdateConfig">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon title="说明" class="tip-alert">
        <div>iOS / Android 启动时会请求公共接口比对版本：<b>本地版本 &lt; 最低版本</b> 且开关打开 → 弹「不可关闭」的强制更新弹窗，跳转下载地址。</div>
        <div>· <b>PC</b>：点击登录时由后端校验，本地版本低于最低版本 → <b>拒绝登录</b>并弹更新框（点击用浏览器下载 exe），必须更新到最新才能登录。</div>
        <div>· <b>OTG专版</b>：独立App「金凤凰OTG」（包名 .otg 后缀，可与主版同装）。主版 Android 点击「外接OTG」弹框的<b>下载地址</b>取这里；OTG专版自己的强更也读这里（与主版 Android 版本独立）。</div>
        <div>· 版本号格式：<b>1.0</b> / <b>2.4.1</b>（逐段数字比较）。Android 当前打包版本 1.0，iOS 当前 2.4，PC 当前 8.3.1，OTG 当前 1.0。</div>
        <div>· 开关关闭或版本/地址留空 = 不强更（客户端网络失败也放行，不会误锁用户）。⚠️ OTG 的<b>下载地址即使不开强更也要填</b>——主版下载入口用它。</div>
      </el-alert>

      <el-form label-width="140px" class="config-form" v-loading="loading">
        <el-divider content-position="left">Android</el-divider>
        <el-form-item label="启用强制更新">
          <el-switch v-model="form.android.enabled" />
        </el-form-item>
        <el-form-item label="最低版本号">
          <el-input v-model="form.android.minVersion" placeholder="如 1.1" style="width: 220px" />
          <span class="form-tip">本地版本低于此值即强更</span>
        </el-form-item>
        <el-form-item label="下载地址">
          <el-input v-model="form.android.downloadUrl" placeholder="http://dl.jinfenghuang.vip/updatesoft/yql-android.apk" />
        </el-form-item>
        <el-form-item label="下载二维码">
          <QrCode :url="form.android.downloadUrl" :name="apkName(form.android.downloadUrl)" />
        </el-form-item>

        <el-divider content-position="left">iOS</el-divider>
        <el-form-item label="启用强制更新">
          <el-switch v-model="form.ios.enabled" />
        </el-form-item>
        <el-form-item label="最低版本号">
          <el-input v-model="form.ios.minVersion" placeholder="如 2.5" style="width: 220px" />
          <span class="form-tip">本地版本低于此值即强更</span>
        </el-form-item>
        <el-form-item label="下载地址">
          <el-input v-model="form.ios.downloadUrl" placeholder="iOS 下载页 / App Store / TestFlight 链接" />
        </el-form-item>

        <!-- ⭐ 2026-08-02：PC 强制更新（登录时后端拦截，低于最低版本必须更新才能登录） -->
        <el-divider content-position="left">PC主版（SRS · Phoenix）</el-divider>
        <el-form-item label="启用强制更新">
          <el-switch v-model="form.pc.enabled" />
        </el-form-item>
        <el-form-item label="最低版本号">
          <el-input v-model="form.pc.minVersion" placeholder="如 8.3.1" style="width: 220px" />
          <span class="form-tip">本地版本低于此值即拒绝登录（等于或更高放行）</span>
        </el-form-item>
        <el-form-item label="下载地址">
          <el-input v-model="form.pc.downloadUrl" placeholder="http://dl.jinfenghuang.vip/updatesoft/Phoenix_Setup_8.3.1.exe" />
        </el-form-item>

        <!-- ⭐ §56.22（2026-08-07）：PC OTG 专版「看家Otg版本」（独立安装包 PhoenixOTG，登录带 clientVariant=otg 走这块） -->
        <el-divider content-position="left">PC-OTG专版（看家Otg版本 · PhoenixOTG）</el-divider>
        <el-form-item label="启用强制更新">
          <el-switch v-model="form.pcotg.enabled" />
        </el-form-item>
        <el-form-item label="最低版本号">
          <el-input v-model="form.pcotg.minVersion" placeholder="如 1.0.0" style="width: 220px" />
          <span class="form-tip">看家Otg版本本地版本低于此值即拒绝登录（与PC主版完全独立）</span>
        </el-form-item>
        <el-form-item label="下载地址">
          <el-input v-model="form.pcotg.downloadUrl" placeholder="http://dl.jinfenghuang.vip/updatesoft/otg/PhoenixOTG_Setup_1.0.0.exe" />
        </el-form-item>

        <!-- ⭐ 2026-08-04：Android OTG 专版「金凤凰OTG」（独立App、版本独立；下载地址同时供主版"外接OTG"弹框下载） -->
        <el-divider content-position="left">OTG专版（金凤凰OTG）</el-divider>
        <el-form-item label="启用强制更新">
          <el-switch v-model="form.otg.enabled" />
        </el-form-item>
        <el-form-item label="最低版本号">
          <el-input v-model="form.otg.minVersion" placeholder="如 1.0" style="width: 220px" />
          <span class="form-tip">OTG专版App本地版本低于此值即强更（与主版Android独立，填 OTG 自己的版本，不能高于线上 otg.apk）</span>
        </el-form-item>
        <el-form-item label="下载地址">
          <el-input v-model="form.otg.downloadUrl" placeholder="http://dl.jinfenghuang.vip/updatesoft/yql-otg.apk" />
          <span class="form-tip">主版点「外接OTG」弹框的下载也用这个地址，不开强更也要填</span>
        </el-form-item>
        <el-form-item label="下载二维码">
          <QrCode :url="form.otg.downloadUrl" :name="apkName(form.otg.downloadUrl)" />
        </el-form-item>

        <!-- srtapp 独立 App（版本/强更与金凤凰 Android 完全独立） -->
        <el-divider content-position="left">srtapp（独立App · 与金凤凰独立）</el-divider>
        <el-form-item label="启用强制更新">
          <el-switch v-model="form.srtapp.enabled" />
        </el-form-item>
        <el-form-item label="最低版本号">
          <el-input v-model="form.srtapp.minVersion" placeholder="如 1.0" style="width: 220px" />
          <span class="form-tip">srtapp 本地版本低于此值即强更（与金凤凰 Android 完全独立，互不影响）</span>
        </el-form-item>
        <el-form-item label="下载地址">
          <el-input v-model="form.srtapp.downloadUrl" placeholder="http://dl.jinfenghuang.vip/updatesoft/srt.apk" />
        </el-form-item>
        <el-form-item label="下载二维码">
          <QrCode :url="form.srtapp.downloadUrl" :name="apkName(form.srtapp.downloadUrl)" />
        </el-form-item>

        <!-- jfhcs = 金凤凰 cs 版（包名 com.fz.yqlandroid.cs，支持 SRT全码；版本/强更与金凤凰独立） -->
        <el-divider content-position="left">jfhcs（金凤凰 cs 版 · Android-cs）</el-divider>
        <el-form-item label="启用强制更新">
          <el-switch v-model="form.jfhcs.enabled" />
        </el-form-item>
        <el-form-item label="最低版本号">
          <el-input v-model="form.jfhcs.minVersion" placeholder="如 1.0" style="width: 220px" />
          <span class="form-tip">jfhcs 本地版本低于此值即强更（与金凤凰 Android 完全独立，互不影响）</span>
        </el-form-item>
        <el-form-item label="下载地址">
          <el-input v-model="form.jfhcs.downloadUrl" placeholder="http://dl.jinfenghuang.vip/updatesoft/jfhcs.apk" />
        </el-form-item>
        <el-form-item label="下载二维码">
          <QrCode :url="form.jfhcs.downloadUrl" :name="apkName(form.jfhcs.downloadUrl)" />
        </el-form-item>

        <!-- jfh2 = 金凤凰2（12-05 从 jfhcs 复制，包名 com.fz.yqlandroid.jfh2；版本/强更与金凤凰、jfhcs 独立） -->
        <el-divider content-position="left">金凤凰2（jfh2 · Android-jfq）</el-divider>
        <el-form-item label="启用强制更新">
          <el-switch v-model="form.jfh2.enabled" />
        </el-form-item>
        <el-form-item label="最低版本号">
          <el-input v-model="form.jfh2.minVersion" placeholder="如 1.0" style="width: 220px" />
          <span class="form-tip">金凤凰2 本地版本低于此值即强更（版本从 1.0 起，与金凤凰、jfhcs 完全独立）</span>
        </el-form-item>
        <el-form-item label="下载地址">
          <el-input v-model="form.jfh2.downloadUrl" placeholder="http://dl.jinfenghuang.vip/updatesoft/jfh2.apk" />
        </el-form-item>
        <el-form-item label="下载二维码">
          <QrCode :url="form.jfh2.downloadUrl" :name="apkName(form.jfh2.downloadUrl)" />
        </el-form-item>

        <el-form-item>
          <el-button type="primary" :loading="saving" @click="handleSaveUpdate">保存强更配置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- ⭐ 需求#13（2026-07-31）：三端最新版本号（登录响应下发，客户端软提示更新） -->
    <el-card shadow="never" class="shutter-card">
      <template #header>
        <div class="card-header">
          <span>三端最新版本号（登录提示更新）</span>
          <el-button :loading="latestLoading" size="small" @click="loadLatestVersions">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon title="说明" class="tip-alert">
        <div>三端（PC / iOS / Android）登录时后端返回这里配置的最新版本号，客户端与本地版本比对，<b>不一致提示更新</b>（可继续使用，非强更）。设备端推流前也会再校验一次。</div>
        <div>· 留空 = 该端不做版本提示。强制更新仍走上面的「App 强制更新」，两者独立。</div>
      </el-alert>

      <el-form label-width="140px" class="config-form" v-loading="latestLoading">
        <el-form-item label="PC主版 最新版本">
          <el-input v-model="latestForm.pc" placeholder="如 1.2.3" style="width: 220px" />
        </el-form-item>
        <el-form-item label="PC-OTG 最新版本">
          <el-input v-model="latestForm.pcotg" placeholder="如 1.0.0（看家Otg版本）" style="width: 220px" />
        </el-form-item>
        <el-form-item label="iOS 最新版本">
          <el-input v-model="latestForm.ios" placeholder="如 2.5" style="width: 220px" />
        </el-form-item>
        <el-form-item label="Android 最新版本">
          <el-input v-model="latestForm.android" placeholder="如 1.1" style="width: 220px" />
        </el-form-item>
        <el-form-item label="OTG专版 最新版本">
          <el-input v-model="latestForm.otg" placeholder="如 22.0（金凤凰OTG）" style="width: 220px" />
          <span class="form-tip">和金凤凰主版 Android 分开；新版 OTG App 才认这一项</span>
        </el-form-item>
        <el-form-item label="srtapp 最新版本">
          <el-input v-model="latestForm.srtapp" placeholder="如 1.0" style="width: 220px" />
        </el-form-item>
        <el-form-item label="jfhcs 最新版本">
          <el-input v-model="latestForm.jfhcs" placeholder="如 1.0（金凤凰 cs 版）" style="width: 220px" />
        </el-form-item>
        <el-form-item label="金凤凰2 最新版本">
          <el-input v-model="latestForm.jfh2" placeholder="如 1.0（jfh2）" style="width: 220px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="latestSaving" @click="handleSaveLatestVersions">保存最新版本号</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 相机快门值 -->
    <el-card shadow="never" class="shutter-card">
      <template #header>
        <div class="card-header">
          <span>相机快门值（PC 相机设定弹框）</span>
          <el-button :loading="shutterLoading" size="small" @click="loadShutterConfig">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon title="说明" class="tip-alert">
        <div>PC 端「相机设定」弹框的<b>超级帧率（快门 cjfps）</b>滑块范围与默认值，按连接设备是 <b>iOS</b> 还是 <b>Android</b> 分别生效。</div>
        <div>· PC 登录后拉取；加载失败时 PC 使用内置默认值（60~600，默认 120）。</div>
        <div>· 实际可拖上限仍受会员等级限制（取两者较小值），此处只管滑块本身。</div>
      </el-alert>

      <el-form label-width="140px" class="config-form" v-loading="shutterLoading">
        <el-divider content-position="left">iOS</el-divider>
        <el-form-item label="快门范围 / 步进">
          <el-input-number v-model="shutterForm.ios.min" :min="1" :max="10000" /> ~
          <el-input-number v-model="shutterForm.ios.max" :min="1" :max="10000" />
          <span class="form-tip">步进</span>
          <el-input-number v-model="shutterForm.ios.step" :min="1" :max="100" style="width: 100px" />
        </el-form-item>
        <el-form-item label="默认值">
          <el-input-number v-model="shutterForm.ios.default" :min="1" :max="10000" />
          <span class="form-tip">「还原」按钮与切档时回到此值</span>
        </el-form-item>

        <el-divider content-position="left">Android</el-divider>
        <el-form-item label="快门范围 / 步进">
          <el-input-number v-model="shutterForm.android.min" :min="1" :max="10000" /> ~
          <el-input-number v-model="shutterForm.android.max" :min="1" :max="10000" />
          <span class="form-tip">步进</span>
          <el-input-number v-model="shutterForm.android.step" :min="1" :max="100" style="width: 100px" />
        </el-form-item>
        <el-form-item label="默认值">
          <el-input-number v-model="shutterForm.android.default" :min="1" :max="10000" />
          <span class="form-tip">「还原」按钮与切档时回到此值</span>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" :loading="shutterSaving" @click="handleSaveShutter">保存快门配置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- ⭐ §77 视频码率档位（自带摄像头 5 档，登录下发覆盖客户端默认值） -->
    <el-card shadow="never" class="shutter-card">
      <template #header>
        <div class="card-header">
          <span>视频码率档位（手机自带摄像头 SRS 推流 8 档）</span>
          <el-button :loading="ladderLoading" size="small" @click="loadLadderConfig">刷新</el-button>
        </div>
      </template>

      <el-alert type="warning" :closable="false" show-icon title="说明" class="tip-alert">
        <div>iOS / Android 登录时下发，客户端<b>覆盖内置默认值</b>，下次开始推流生效（不用发版）。改错了把值清空或点「恢复默认」即可。</div>
        <div>· 10-22 起超高清 p4k 改为 1920×1080。<b>1920×1440 / 2K / 4K 是 SRT码档</b>（开通 SRT全码或原画质、按流量扣），11-01 起 SRS 推流也能用（jfhcs / iOS 新版），SRS 的码率在这里配；SRT直推的在「SRT管理 → 参数设置」里配。</div>
        <div>· <b>两端分开配</b>：iOS 与 Android 同档默认值本来就不同（iOS 超高清 7000、Android 5500），一份配置强行统一会把其中一端调坏。</div>
        <div>· <b>码率上限</b>是天花板，实发 = 上限 × PC面板百分比 × 热控缩放(0.4~1.0) × 弱网自适应(0.4~1.0)。最小码率建议为上限的 60%，留空自动按 60% 算。</div>
        <div>· <b>分辨率 / 帧率留空或填 0 = 不覆盖</b>，继续走客户端的设备自适应（Android 按设备支持的分辨率就近选；iOS 保留 iPhone15+ 与前后置的机型分支）。<b>非必要不要填</b>。</div>
        <div>· 本页<b>不管 OTG 外接摄像头</b>——OTG 码率是按「分辨率×帧率」公式实时算的（锚点 640x480@30=2000kbps，上限 12000），与这 5 档无关。</div>
      </el-alert>

      <el-tabs v-model="ladderTab" v-loading="ladderLoading">
        <el-tab-pane v-for="plat in ['android', 'ios']" :key="plat" :name="plat"
                     :label="plat === 'android' ? 'Android（含OTG专版自带摄像头）' : 'iOS'">
          <el-form label-width="140px" class="config-form">
            <el-form-item label="统一采集帧率">
              <el-input-number v-model="ladderForm[plat].captureFps" :min="0" :max="240" />
              <span class="form-tip">0 = 不覆盖（Android 默认 30，iOS 各档默认 60/240）</span>
            </el-form-item>
          </el-form>
          <el-table :data="ladderRows(plat)" size="small" border style="max-width: 900px">
            <el-table-column label="档位" width="150">
              <template #default="{ row }">{{ row.label }}</template>
            </el-table-column>
            <el-table-column label="最大码率 kbps" width="160">
              <template #default="{ row }">
                <el-input-number v-model="ladderForm[plat][row.key].max" :min="0" :max="50000" :step="500"
                                 size="small" controls-position="right" style="width: 130px" />
              </template>
            </el-table-column>
            <el-table-column label="最小码率 kbps" width="160">
              <template #default="{ row }">
                <el-input-number v-model="ladderForm[plat][row.key].min" :min="0" :max="50000" :step="500"
                                 size="small" controls-position="right" style="width: 130px" />
              </template>
            </el-table-column>
            <el-table-column label="目标宽（0=不覆盖）" width="150">
              <template #default="{ row }">
                <el-input-number v-model="ladderForm[plat][row.key].w" :min="0" :max="7680"
                                 size="small" controls-position="right" style="width: 120px" />
              </template>
            </el-table-column>
            <el-table-column label="目标高（0=不覆盖）" width="150">
              <template #default="{ row }">
                <el-input-number v-model="ladderForm[plat][row.key].h" :min="0" :max="4320"
                                 size="small" controls-position="right" style="width: 120px" />
              </template>
            </el-table-column>
            <el-table-column label="帧率（0=不覆盖）" width="140">
              <template #default="{ row }">
                <el-input-number v-model="ladderForm[plat][row.key].fps" :min="0" :max="240"
                                 size="small" controls-position="right" style="width: 110px" />
              </template>
            </el-table-column>
          </el-table>
          <div class="ladder-actions">
            <el-button type="primary" :loading="ladderSaving" @click="handleSaveLadder">保存档位配置（两端一起保存）</el-button>
            <el-button @click="resetLadderDefaults(plat)">恢复 {{ plat === 'android' ? 'Android' : 'iOS' }} 默认值</el-button>
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- §127 OTG 外接摄像头最高帧率（system_config: otg.max.fps，登录响应 otgMaxFps 下发） -->
    <el-card shadow="never" class="shutter-card">
      <template #header>
        <div class="card-header">
          <span>OTG 外接摄像头最高帧率</span>
          <el-button :loading="otgFpsLoading" size="small" @click="loadOtgMaxFps">刷新</el-button>
        </div>
      </template>
      <el-alert type="warning" :closable="false" show-icon title="说明" class="tip-alert">
        <div>全部 OTG 设备通用：采集帧率、推送帧率（PC 面板/后台下发/弱网自适应升帧）都不会超过这个值，码率上限也按它算。</div>
        <div>· <b>0 = 不限制</b>（按摄像头与手机编码器能力走）。客户端<b>下次登录</b>生效。</div>
      </el-alert>
      <el-form label-width="140px" class="config-form" v-loading="otgFpsLoading">
        <el-form-item label="最高帧率">
          <el-input-number v-model="otgMaxFps" :min="0" :max="1000" />
          <span class="form-tip">fps，0 = 不限</span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="otgFpsSaving" @click="handleSaveOtgMaxFps">保存</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- iOS 黑屏小灯泡（system_config: ios.blackout.bulb，登录响应 blackoutBulb 下发） -->
    <el-card shadow="never" class="shutter-card">
      <template #header>
        <div class="card-header">
          <span>iOS 黑屏小灯泡 / 手电筒</span>
          <el-button :loading="bulbLoading" size="small" @click="loadBlackoutBulb">刷新</el-button>
        </div>
      </template>
      <el-alert type="warning" :closable="false" show-icon title="说明" class="tip-alert">
        <div>iOS 推流页滑 5 次进黑屏后，中间有个小灯泡：点一下开 / 关手电筒（后置闪光灯），连点两下亮屏。全部 iOS 用户通用。</div>
        <div>· 手电筒<b>关</b>或亮度为 <b>0</b>：点灯泡手电筒不亮。客户端<b>下次登录</b>生效。</div>
      </el-alert>
      <el-form label-width="140px" class="config-form" v-loading="bulbLoading">
        <el-form-item label="灯泡灰度">
          <el-slider v-model="bulb.bulbOpacity" :min="0" :max="100" show-input style="max-width: 420px" />
          <span class="form-tip">0 = 看不见，100 = 最亮，默认 80</span>
        </el-form-item>
        <el-form-item label="手电筒">
          <el-switch v-model="bulb.torchEnabled" active-text="开" inactive-text="关" />
        </el-form-item>
        <el-form-item label="手电筒亮度">
          <el-slider v-model="bulb.torchLevel" :min="0" :max="100" show-input :disabled="!bulb.torchEnabled" style="max-width: 420px" />
          <span class="form-tip">默认 100（最亮）</span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="bulbSaving" @click="handleSaveBlackoutBulb">保存</el-button>
          <el-button @click="Object.assign(bulb, BULB_DEFAULTS)">恢复默认</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup>
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { LEVEL_NAMES } from '@/utils/levels'
import QrCode from '@/components/QrCode.vue'

// 从下载地址取 apk 文件名（二维码下面显示）；取不到就显示整个地址
const apkName = (url) => {
  if (!url) return ''
  const clean = url.split('?')[0].split('#')[0]
  const base = clean.substring(clean.lastIndexOf('/') + 1)
  return base || clean
}
import LoginPublishModeCard from '@/components/LoginPublishModeCard.vue'
import {
  getAppUpdateConfig, setAppUpdateConfig,
  getCameraShutterConfig, setCameraShutterConfig,
  getSystemConfigs, setSystemConfig
} from '@/api/admin'

const loading = ref(false)
const saving = ref(false)
const shutterLoading = ref(false)
const shutterSaving = ref(false)

// ⭐ 需求#13：三端最新版本号（system_config: app.latest.versions，登录响应下发）
const latestLoading = ref(false)
const latestSaving = ref(false)
const latestForm = reactive({ pc: '', pcotg: '', ios: '', android: '', otg: '', srtapp: '', jfhcs: '', jfh2: '' })

const loadLatestVersions = async () => {
  latestLoading.value = true
  try {
    const res = await getSystemConfigs()
    const configs = res.data || []
    const item = configs.find(c => c.configKey === 'app.latest.versions' || c.key === 'app.latest.versions')
    const raw = item ? (item.configValue ?? item.value ?? '') : ''
    const cfg = raw ? JSON.parse(raw) : {}
    latestForm.pc = cfg.pc ?? ''
    latestForm.pcotg = cfg.pcotg ?? ''
    latestForm.ios = cfg.ios ?? ''
    latestForm.android = cfg.android ?? ''
    latestForm.otg = cfg.otg ?? ''
    latestForm.srtapp = cfg.srtapp ?? ''
    latestForm.jfhcs = cfg.jfhcs ?? ''
    latestForm.jfh2 = cfg.jfh2 ?? ''
  } catch (e) {
    ElMessage.error('加载最新版本号失败: ' + (e.message || '未知错误'))
  } finally {
    latestLoading.value = false
  }
}

const handleSaveLatestVersions = async () => {
  latestSaving.value = true
  try {
    const cfg = {
      pc: latestForm.pc.trim(),
      pcotg: latestForm.pcotg.trim(),
      ios: latestForm.ios.trim(),
      android: latestForm.android.trim(),
      otg: latestForm.otg.trim(),
      srtapp: latestForm.srtapp.trim(),
      jfhcs: latestForm.jfhcs.trim(),
      jfh2: latestForm.jfh2.trim()
    }
    await setSystemConfig({
      key: 'app.latest.versions',
      value: JSON.stringify(cfg),
      description: '三端最新版本号（登录响应 latestVersions 下发，客户端软提示更新）'
    })
    ElMessage.success('最新版本号已保存')
    await loadLatestVersions()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    latestSaving.value = false
  }
}

const form = reactive({
  android: { enabled: false, minVersion: '', downloadUrl: '' },
  ios: { enabled: false, minVersion: '', downloadUrl: '' },
  pc: { enabled: false, minVersion: '', downloadUrl: '' },    // ⭐ 2026-08-02：PC 主版登录强制更新
  pcotg: { enabled: false, minVersion: '', downloadUrl: '' }, // ⭐ §56.22：PC OTG 专版「看家Otg版本」（与主版独立）
  otg: { enabled: false, minVersion: '', downloadUrl: '' },   // ⭐ 2026-08-04：OTG 专版（金凤凰OTG，版本独立）
  srtapp: { enabled: false, minVersion: '', downloadUrl: 'http://dl.jinfenghuang.vip/updatesoft/srt.apk' }, // srtapp 独立 App（版本/强更与金凤凰独立）
  jfhcs: { enabled: false, minVersion: '', downloadUrl: 'http://dl.jinfenghuang.vip/updatesoft/jfhcs.apk' }, // 金凤凰 cs 版（版本/强更与金凤凰独立）
  jfh2: { enabled: false, minVersion: '', downloadUrl: 'http://dl.jinfenghuang.vip/updatesoft/jfh2.apk' }    // 金凤凰2（12-05 从 jfhcs 复制，版本/强更独立）
})

// 超级帧率（快门cjfps）滑块：min/max/step/default 按平台分组
const shutterForm = reactive({
  ios: { min: 60, max: 600, step: 1, default: 120 },
  android: { min: 60, max: 600, step: 1, default: 120 }
})

const loadUpdateConfig = async () => {
  loading.value = true
  try {
    const res = await getAppUpdateConfig()
    const cfg = JSON.parse(res.config || '{}')
    form.android.enabled = cfg.android?.enabled ?? false
    form.android.minVersion = cfg.android?.minVersion ?? ''
    form.android.downloadUrl = cfg.android?.downloadUrl ?? ''
    form.ios.enabled = cfg.ios?.enabled ?? false
    form.ios.minVersion = cfg.ios?.minVersion ?? ''
    form.ios.downloadUrl = cfg.ios?.downloadUrl ?? ''
    form.pc.enabled = cfg.pc?.enabled ?? false
    form.pc.minVersion = cfg.pc?.minVersion ?? ''
    form.pc.downloadUrl = cfg.pc?.downloadUrl ?? ''
    form.pcotg.enabled = cfg.pcotg?.enabled ?? false
    form.pcotg.minVersion = cfg.pcotg?.minVersion ?? ''
    form.pcotg.downloadUrl = cfg.pcotg?.downloadUrl ?? ''
    form.otg.enabled = cfg.otg?.enabled ?? false
    form.otg.minVersion = cfg.otg?.minVersion ?? ''
    form.otg.downloadUrl = cfg.otg?.downloadUrl ?? ''
    form.srtapp.enabled = cfg.srtapp?.enabled ?? false
    form.srtapp.minVersion = cfg.srtapp?.minVersion ?? ''
    form.srtapp.downloadUrl = cfg.srtapp?.downloadUrl ?? 'http://dl.jinfenghuang.vip/updatesoft/srt.apk'
    form.jfhcs.enabled = cfg.jfhcs?.enabled ?? false
    form.jfhcs.minVersion = cfg.jfhcs?.minVersion ?? ''
    form.jfhcs.downloadUrl = cfg.jfhcs?.downloadUrl ?? 'http://dl.jinfenghuang.vip/updatesoft/jfhcs.apk'
    form.jfh2.enabled = cfg.jfh2?.enabled ?? false
    form.jfh2.minVersion = cfg.jfh2?.minVersion ?? ''
    form.jfh2.downloadUrl = cfg.jfh2?.downloadUrl ?? 'http://dl.jinfenghuang.vip/updatesoft/jfh2.apk'
  } catch (e) {
    ElMessage.error('加载强更配置失败: ' + (e.message || '未知错误'))
  } finally {
    loading.value = false
  }
}

const handleSaveUpdate = async () => {
  // 开着强更却没配版本/地址 = 配置无效，直接拦下
  for (const [name, p] of [['Android', form.android], ['iOS', form.ios], ['PC', form.pc], ['OTG专版', form.otg], ['srtapp', form.srtapp], ['jfhcs', form.jfhcs], ['金凤凰2', form.jfh2]]) {
    if (p.enabled && (!p.minVersion.trim() || !p.downloadUrl.trim())) {
      ElMessage.warning(`${name} 已启用强更，最低版本号和下载地址不能为空`)
      return
    }
  }
  // OTG专版版本号和金凤凰主版独立（主版 40 时 OTG 才 22），填成一样多半是抄错了：装了最新 OTG 也会一直被强更
  const otgMin = form.otg.minVersion.trim()
  if (form.otg.enabled && otgMin && otgMin === form.android.minVersion.trim()) {
    try {
      await ElMessageBox.confirm(
        `OTG专版最低版本 ${otgMin} 和金凤凰主版 Android 一样。OTG 版本号是独立的，填得比线上 otg.apk 高会让所有 OTG 用户一直被强更、进不去。确认没填错？`,
        '确认 OTG 最低版本', { type: 'warning', confirmButtonText: '没填错，保存', cancelButtonText: '回去改' })
    } catch { return }
  }
  saving.value = true
  try {
    const cfg = {
      android: {
        enabled: form.android.enabled,
        minVersion: form.android.minVersion.trim(),
        downloadUrl: form.android.downloadUrl.trim()
      },
      ios: {
        enabled: form.ios.enabled,
        minVersion: form.ios.minVersion.trim(),
        downloadUrl: form.ios.downloadUrl.trim()
      },
      pc: {
        enabled: form.pc.enabled,
        minVersion: form.pc.minVersion.trim(),
        downloadUrl: form.pc.downloadUrl.trim()
      },
      pcotg: {
        enabled: form.pcotg.enabled,
        minVersion: form.pcotg.minVersion.trim(),
        downloadUrl: form.pcotg.downloadUrl.trim()
      },
      otg: {
        enabled: form.otg.enabled,
        minVersion: form.otg.minVersion.trim(),
        downloadUrl: form.otg.downloadUrl.trim()
      },
      srtapp: {
        enabled: form.srtapp.enabled,
        minVersion: form.srtapp.minVersion.trim(),
        downloadUrl: form.srtapp.downloadUrl.trim()
      },
      jfhcs: {
        enabled: form.jfhcs.enabled,
        minVersion: form.jfhcs.minVersion.trim(),
        downloadUrl: form.jfhcs.downloadUrl.trim()
      },
      jfh2: {
        enabled: form.jfh2.enabled,
        minVersion: form.jfh2.minVersion.trim(),
        downloadUrl: form.jfh2.downloadUrl.trim()
      }
    }
    const res = await setAppUpdateConfig({ config: JSON.stringify(cfg) })
    ElMessage.success(res.message || '强更配置保存成功')
    await loadUpdateConfig()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    saving.value = false
  }
}

const loadShutterConfig = async () => {
  shutterLoading.value = true
  try {
    const res = await getCameraShutterConfig()
    const cfg = JSON.parse(res.config || '{}')
    for (const p of ['ios', 'android']) {
      const src = cfg[p] || {}
      shutterForm[p].min = src.min ?? 60
      shutterForm[p].max = src.max ?? 600
      shutterForm[p].step = src.step ?? 1
      shutterForm[p].default = src.default ?? 120
    }
  } catch (e) {
    ElMessage.error('加载快门配置失败: ' + (e.message || '未知错误'))
  } finally {
    shutterLoading.value = false
  }
}

const handleSaveShutter = async () => {
  for (const [name, p] of [['iOS', shutterForm.ios], ['Android', shutterForm.android]]) {
    if (p.min >= p.max) {
      ElMessage.warning(`${name} 快门范围无效：下限必须小于上限`)
      return
    }
    if (p.default < p.min || p.default > p.max) {
      ElMessage.warning(`${name} 默认值必须在范围内`)
      return
    }
  }
  shutterSaving.value = true
  try {
    const cfg = {
      ios: { ...shutterForm.ios },
      android: { ...shutterForm.android }
    }
    const res = await setCameraShutterConfig({ config: JSON.stringify(cfg) })
    ElMessage.success(res.message || '快门配置保存成功')
    await loadShutterConfig()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    shutterSaving.value = false
  }
}

// ⭐ §77 视频码率档位（system_config: video.ladder.config，登录响应 videoLadder 下发）
const ladderLoading = ref(false)
const ladderSaving = ref(false)
const ladderTab = ref('android')

// 前三档是 SRT码档（开通 SRT全码 / 原画质、按流量扣），11-01 起 SRS 推流也能用
const LADDER_ROWS = [
  { key: 'srt4k', label: 'SRT码 4K 3840×2160' },
  { key: 'srt2k', label: 'SRT码 2K 2560×1440' },
  { key: 'p1440', label: 'SRT码 1920×1440' },
  { key: 'p4k', label: '超高清 p4k' },
  { key: 'high', label: '超清 high' },
  { key: 'ultra', label: '超高帧 ultra' },
  { key: 'standard', label: '高清 standard' },
  { key: 'low', label: '超低网 low' }
]
const ladderRows = () => LADDER_ROWS

// 客户端内置默认值，必须与两端代码里的 LadderConfigStore 保持一致——
// 「恢复默认」和首次打开页面显示的就是这套，改客户端默认值时记得同步这里
const LADDER_DEFAULTS = {
  android: {
    captureFps: 30,
    p1440: { w: 1920, h: 1440, fps: 0, max: 5500, min: 3300 },
    p4k: { w: 1920, h: 1080, fps: 0, max: 5000, min: 3000 },
    high: { w: 1440, h: 1080, fps: 0, max: 5000, min: 3000 },
    ultra: { w: 1280, h: 720, fps: 0, max: 5000, min: 3000 },
    standard: { w: 1024, h: 768, fps: 0, max: 4500, min: 2700 },
    low: { w: 640, h: 480, fps: 0, max: 3000, min: 1800 },
    srt2k: { w: 2560, h: 1440, fps: 0, max: 10000, min: 6000 },
    srt4k: { w: 3840, h: 2160, fps: 0, max: 16000, min: 9600 }
  },
  ios: {
    captureFps: 0,
    p1440: { w: 0, h: 0, fps: 0, max: 7000, min: 4500 },
    p4k: { w: 0, h: 0, fps: 0, max: 6500, min: 4200 },
    high: { w: 0, h: 0, fps: 0, max: 6500, min: 4200 },
    ultra: { w: 0, h: 0, fps: 0, max: 5000, min: 3300 },
    standard: { w: 0, h: 0, fps: 0, max: 4000, min: 2700 },
    low: { w: 0, h: 0, fps: 0, max: 2000, min: 1500 },
    srt2k: { w: 0, h: 0, fps: 0, max: 10000, min: 6000 },
    srt4k: { w: 0, h: 0, fps: 0, max: 16000, min: 9600 }
  }
}

const blankLadder = () => JSON.parse(JSON.stringify(LADDER_DEFAULTS))
const ladderForm = reactive(blankLadder())

const resetLadderDefaults = (plat) => {
  Object.assign(ladderForm[plat], JSON.parse(JSON.stringify(LADDER_DEFAULTS[plat])))
  ElMessage.info(`已填入 ${plat === 'android' ? 'Android' : 'iOS'} 默认值，记得点保存`)
}

const loadLadderConfig = async () => {
  ladderLoading.value = true
  try {
    const res = await getSystemConfigs()
    const configs = res.data || []
    const item = configs.find(c => c.configKey === 'video.ladder.config' || c.key === 'video.ladder.config')
    const raw = item ? (item.configValue ?? item.value ?? '') : ''
    const cfg = raw ? JSON.parse(raw) : {}
    // 没配过的平台/档位显示内置默认值，运营看到的就是客户端实际在用的值
    for (const plat of ['android', 'ios']) {
      const src = cfg[plat] || {}
      ladderForm[plat].captureFps = src.captureFps ?? LADDER_DEFAULTS[plat].captureFps
      for (const { key } of LADDER_ROWS) {
        const d = LADDER_DEFAULTS[plat][key]
        const s = src[key] || {}
        ladderForm[plat][key].max = s.max ?? d.max
        ladderForm[plat][key].min = s.min ?? d.min
        ladderForm[plat][key].w = s.w ?? d.w
        ladderForm[plat][key].h = s.h ?? d.h
        ladderForm[plat][key].fps = s.fps ?? d.fps
      }
    }
  } catch (e) {
    ElMessage.error('加载档位配置失败: ' + (e.message || '未知错误'))
  } finally {
    ladderLoading.value = false
  }
}

const handleSaveLadder = async () => {
  // min > max 会让编码器参数自相矛盾，存之前先拦下
  for (const plat of ['android', 'ios']) {
    for (const { key, label } of LADDER_ROWS) {
      const row = ladderForm[plat][key]
      if (!row.max) {
        ElMessage.warning(`${plat} / ${label}：最大码率不能为空或 0`)
        return
      }
      if (row.min && row.min > row.max) {
        ElMessage.warning(`${plat} / ${label}：最小码率不能大于最大码率`)
        return
      }
      if ((row.w > 0) !== (row.h > 0)) {
        ElMessage.warning(`${plat} / ${label}：目标宽和高要么都填，要么都留 0`)
        return
      }
    }
  }
  ladderSaving.value = true
  try {
    await setSystemConfig({
      key: 'video.ladder.config',
      value: JSON.stringify({ android: ladderForm.android, ios: ladderForm.ios }),
      description: '§77 自带摄像头5档分辨率/帧率/码率（登录响应 videoLadder 按平台下发，客户端覆盖内置默认）'
    })
    ElMessage.success('档位配置已保存，客户端下次登录生效')
    await loadLadderConfig()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    ladderSaving.value = false
  }
}

// §127 OTG 最高帧率（0=不限）
const otgMaxFps = ref(0)
const otgFpsLoading = ref(false)
const otgFpsSaving = ref(false)

const loadOtgMaxFps = async () => {
  otgFpsLoading.value = true
  try {
    const res = await getSystemConfigs()
    const configs = res.data || []
    const item = configs.find(c => c.configKey === 'otg.max.fps' || c.key === 'otg.max.fps')
    const raw = item ? (item.configValue ?? item.value ?? '') : ''
    otgMaxFps.value = parseInt(raw, 10) || 0
  } catch (e) {
    ElMessage.error('加载 OTG 最高帧率失败: ' + (e.message || '未知错误'))
  } finally {
    otgFpsLoading.value = false
  }
}

const handleSaveOtgMaxFps = async () => {
  otgFpsSaving.value = true
  try {
    await setSystemConfig({
      key: 'otg.max.fps',
      value: String(otgMaxFps.value || 0),
      description: '§127 OTG 外接摄像头最高帧率（0=不限；登录响应 otgMaxFps 下发，采集/推送 fps 都不超过它）'
    })
    ElMessage.success('OTG 最高帧率已保存，客户端下次登录生效')
    await loadOtgMaxFps()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    otgFpsSaving.value = false
  }
}

// iOS 黑屏小灯泡：灯泡灰度 / 手电筒开关 / 手电筒亮度
const BULB_DEFAULTS = { bulbOpacity: 80, torchEnabled: true, torchLevel: 100 }
const bulb = reactive({ ...BULB_DEFAULTS })
const bulbLoading = ref(false)
const bulbSaving = ref(false)

const loadBlackoutBulb = async () => {
  bulbLoading.value = true
  try {
    const res = await getSystemConfigs()
    const configs = res.data || []
    const item = configs.find(c => c.configKey === 'ios.blackout.bulb' || c.key === 'ios.blackout.bulb')
    const raw = item ? (item.configValue ?? item.value ?? '') : ''
    let v = {}
    try { v = raw ? JSON.parse(raw) : {} } catch { v = {} }
    Object.assign(bulb, BULB_DEFAULTS, v)
  } catch (e) {
    ElMessage.error('加载 iOS 小灯泡设置失败: ' + (e.message || '未知错误'))
  } finally {
    bulbLoading.value = false
  }
}

const handleSaveBlackoutBulb = async () => {
  bulbSaving.value = true
  try {
    await setSystemConfig({
      key: 'ios.blackout.bulb',
      value: JSON.stringify({
        bulbOpacity: Number(bulb.bulbOpacity) || 0,
        torchEnabled: !!bulb.torchEnabled,
        torchLevel: Number(bulb.torchLevel) || 0
      }),
      description: 'iOS 黑屏小灯泡：bulbOpacity 灯泡灰度 0~100（默认 80）、torchEnabled 手电筒开关、torchLevel 手电筒亮度 0~100（默认 100）；登录响应 blackoutBulb 下发'
    })
    ElMessage.success('iOS 小灯泡设置已保存，客户端下次登录生效')
    await loadBlackoutBulb()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    bulbSaving.value = false
  }
}

onMounted(() => {
  loadUpdateConfig()
  loadShutterConfig()
  loadLatestVersions()   // ⭐ 需求#13
  loadLadderConfig()     // ⭐ §77
  loadOtgMaxFps()        // §127
  loadBlackoutBulb()
})
</script>

<style lang="scss" scoped>
.app-config {
  .shutter-card {
    margin-top: 20px;
  }

  .card-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  .tip-alert {
    margin-bottom: 20px;

    :deep(.el-alert__description) {
      line-height: 1.8;
    }
  }

  .ladder-actions {
    margin-top: 16px;
    display: flex;
    gap: 12px;
  }

  .config-form {
    max-width: 720px;

    .form-tip {
      margin-left: 12px;
      color: #909399;
      font-size: 12px;
    }
  }
}
</style>
