<template>
  <div class="page-container">
    <h2 class="page-title">系统配置</h2>
    
    <!-- SRS流媒体配置 -->
    <el-card class="config-card">
      <template #header>
        <div class="card-header">
          <span>🎬 SRS流媒体配置</span>
        </div>
      </template>
      
      <el-form :model="srsConfig" label-width="180px" v-loading="srsLoading">
        <el-form-item label="每个流最大观看人数">
          <el-input-number 
            v-model="srsConfig.maxViewersPerStream" 
            :min="1" 
            :max="100"
            style="width: 200px;"
          />
          <span class="form-tip">限制同一个推流最多多少人同时观看</span>
        </el-form-item>
        
        <el-form-item label="强制验证推流Token">
          <el-switch v-model="srsConfig.requirePublishToken" @change="saveSrsConfig" />
          <span class="form-tip">开启后，iOS推流必须携带有效Token</span>
        </el-form-item>
        
        <el-form-item label="强制验证播放Token">
          <el-switch v-model="srsConfig.requirePlayToken" @change="saveSrsConfig" />
          <span class="form-tip">开启后，PC播放必须携带有效Token</span>
        </el-form-item>
        
        <el-form-item>
          <el-button type="primary" @click="saveSrsConfig" :loading="srsSaving">
            保存SRS配置
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- PC 登录图形验证码 -->
    <el-card class="config-card" style="margin-top: 20px;" v-loading="pcCaptchaLoading">
      <template #header>
        <div class="card-header">
          <span>🧩 PC 登录验证码</span>
        </div>
      </template>
      <el-form label-width="180px">
        <el-form-item label="谁需要验证">
          <el-radio-group v-model="pcCaptcha.scope">
            <el-radio label="off">关闭</el-radio>
            <el-radio label="users">指定账号</el-radio>
            <el-radio label="always">全部 PC</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="pcCaptcha.scope === 'users'" label="账号（逗号分隔）">
          <el-input v-model="pcCaptcha.users" placeholder="如 15756695123,testpc" style="width: 420px;" />
        </el-form-item>
        <el-form-item label="验证方式">
          <el-radio-group v-model="pcCaptcha.type">
            <el-radio label="word_click">文字点选</el-radio>
            <el-radio label="slider">滑块</el-radio>
            <el-radio label="math">数字计算</el-radio>
            <el-radio label="random">三种随机</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item>
          <span class="form-tip" style="margin-left: 0;">
            文字点选最难被程序破解；滑块、数字计算操作简单但更容易被自动识别。PC 8.8.2 / OTG 1.0.13 只会文字点选，选了别的方式也会自动给它们文字点选。
            「全部 PC」会让 8.8.1 及更早的 PC 登不上，客户大多更新后再开。
          </span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="savePcCaptcha" :loading="pcCaptchaSaving">保存</el-button>
        </el-form-item>
      </el-form>
    </el-card>
    
    <!-- 设备端功能配置 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>📱 设备端功能配置</span>
        </div>
      </template>
      
      <el-form :model="deviceConfig" label-width="200px" v-loading="deviceLoading">
        <el-form-item label="扫码功能开关">
          <el-switch v-model="deviceConfig.scanEnabled" />
          <span class="form-tip">控制iOS/Android端是否显示扫码功能</span>
        </el-form-item>

        <el-form-item label="账号注销功能开关">
          <el-switch v-model="deviceConfig.accountDeleteEnabled" active-color="#f56c6c" />
          <span class="form-tip">关闭后iOS/Android端注销账号接口将返回失败，默认关闭</span>
        </el-form-item>

        <el-form-item label="设备ID验证开关">
          <el-switch v-model="deviceConfig.deviceVerifyEnabled" active-color="#409EFF" inactive-color="#F56C6C" />
          <span class="form-tip">开启：iOS/Android登录时校验设备ID（一机一码），默认<b>开启</b>；关闭则跳过验证允许任意设备登录</span>
        </el-form-item>

        <el-form-item label="强制安装实例ID（反克隆）">
          <el-switch v-model="deviceConfig.installIdRequired" active-color="#f56c6c" />
          <span class="form-tip">§71b 反克隆单活互踢的收口开关。开启后手机端登录/连接必须携带安装实例ID，
            <b>老版本 App 会被拒登并提示「请更新到最新版本」</b>。默认<b>关闭</b>（灰度兼容期）；
            等 Android 双版强更铺开 + iOS 新版过审上架后再开启，彻底封死「用老版本绕过互踢」的口子</span>
        </el-form-item>

        <el-form-item label="强制硬件密钥（反克隆·治本）">
          <el-switch v-model="deviceConfig.hwkeyRequired" active-color="#f56c6c" />
          <span class="form-tip">§72 硬件级设备指纹。手机首启在芯片安全区（Android TEE / iOS Secure Enclave）生成
            <b>不可导出</b>的密钥对，登录时私钥签名验证——克隆整机数据也抄不走私钥。默认<b>关闭</b>（灰度期客户端静默注册公钥）；
            开启后无有效签名/公钥不匹配一律拒登。<b>注意</b>：开启后用户换机或 Android 重装会被拒登，需在下方重置其设备号密钥</span>
        </el-form-item>

        <el-form-item label="重置设备硬件密钥">
          <el-input v-model="hwkeyResetDeviceId" placeholder="输入设备号（deviceId）" style="width: 360px; margin-right: 8px;" />
          <el-button type="warning" @click="resetDeviceKey" :loading="hwkeyResetting">重置</el-button>
          <span class="form-tip">用户换机/重装被「强制硬件密钥」拦下时，客服核实后在此清除其旧公钥，用户重新登录即自动认领新密钥</span>
        </el-form-item>

        <el-form-item label="登录时推流帧率 (fps)">
          <el-input-number
            v-model="deviceConfig.defaultFps"
            :min="1"
            :max="240"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">iOS/Android登录时重置的推流帧率，默认 100</span>
        </el-form-item>

        <el-form-item label="登录时采集帧率 (cjfps)">
          <el-input-number
            v-model="deviceConfig.defaultCjfps"
            :min="1"
            :max="240"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">iOS/Android登录时重置的采集帧率，默认 100</span>
        </el-form-item>

        <el-form-item label="登录时码率 (bitrate)">
          <el-input-number
            v-model="deviceConfig.defaultBitrate"
            :min="1"
            :max="200"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">iOS/Android登录时重置的码率，默认 35</span>
        </el-form-item>

        <el-form-item label="PC端初始帧率 (firstfps)">
          <el-input-number
            v-model="deviceConfig.defaultFirstfps"
            :min="1"
            :max="240"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">PC端登录时返回的初始帧率，默认 100</span>
        </el-form-item>

        <el-form-item label="240fps高速模式（超高帧）">
          <el-switch v-model="deviceConfig.highSpeed240Enabled" active-color="#E6A23C" />
          <span class="form-tip">仅超高帧(Level 4)用户可用。开启后PC端可触发240fps高速采集模式，默认<b>关闭</b></span>
        </el-form-item>

        <!-- §59b：移机平台隔离改为后端硬规则 → §91 改回可开关，独立成下方「移机设置」卡片 -->

        <el-form-item>
          <el-button type="primary" @click="saveDeviceConfig" :loading="deviceSaving">
            保存设备功能配置
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- ⭐ §91→§94 移机设置：只剩总后台跨设备开关；子代理三端移机已移到「客户管理→权限」按代理开关 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>🔁 移机设置</span>
        </div>
      </template>

      <el-form :model="transferConfig" label-width="200px" v-loading="deviceLoading">
        <el-form-item label="总后台跨设备移机">
          <el-switch v-model="transferConfig.crossPlatformAdmin" active-color="#f56c6c" @change="saveTransferCrossAdmin" />
          <span class="form-tip">开启后<b>总后台</b>移机管理可跨设备类型移机（如 Android→iOS）。默认<b>关闭</b>=只允许 iOS↔iOS、Android↔Android、OTG↔OTG。子代理的三端移机改在「客户管理→权限」里按单个代理开/关</span>
        </el-form-item>
      </el-form>
    </el-card>
    
    <!-- §104.10 PC 端等级默认时长 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>🖥️ PC 端等级默认时长</span>
        </div>
      </template>

      <el-form :model="pcDurationConfig" label-width="200px" v-loading="pcDurationLoading">
        <el-form-item label="豪华版默认时长(月)">
          <el-input-number v-model="pcDurationConfig.luxuryMonths" :min="1" :max="120" style="width: 180px;" />
          <span class="form-tip">生成豪华版 PC 激活码未填时长时使用，默认 12 个月</span>
        </el-form-item>
        <el-form-item label="至尊版默认时长(月)">
          <el-input-number v-model="pcDurationConfig.supremeMonths" :min="1" :max="120" style="width: 180px;" />
          <span class="form-tip">生成至尊版 PC 激活码 / 总后台·代理改 PC 等级 / 后台升级至尊版 时的默认时长，默认 12 个月。改完立即生效，各弹框会自动预填此值</span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="savePcDurationConfig" :loading="pcDurationSaving">
            保存 PC 默认时长
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- §107 PC 登录页公共滚屏 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>📢 PC 登录页公共滚屏</span>
        </div>
      </template>

      <el-form :model="pcMarqueeConfig" label-width="200px">
        <el-form-item label="显示滚屏">
          <el-switch v-model="pcMarqueeConfig.enabled" />
          <span class="form-tip">开启且内容不为空时，PC 端登录页顶栏下方显示一条从右往左滚动的公告；关闭后不占位置。PC 每次打开登录页时读取</span>
        </el-form-item>
        <el-form-item label="滚屏内容">
          <el-input
            v-model="pcMarqueeConfig.text"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="例如：新版本 8.5.5 已发布，请及时更新；客服微信 xxx"
            style="max-width: 640px;"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="savePcMarqueeConfig" :loading="pcMarqueeSaving">
            保存滚屏
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 流量整形配置 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>🚦 流量整形配置</span>
        </div>
      </template>
      
      <el-form :model="shaperConfig" label-width="200px" v-loading="shaperLoading">
        <el-form-item label="定时任务最小间隔(秒)">
          <el-input-number
            v-model="shaperConfig.minInterval"
            :min="5"
            :max="3600"
            :step="5"
            style="width: 180px;"
          />
          <span class="form-tip">定时流量整形任务的最小触发间隔，最低5秒，默认10秒</span>
        </el-form-item>
        
        <el-form-item>
          <el-button type="primary" @click="saveShaperConfig" :loading="shaperSaving">
            保存流量整形配置
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>
    
    <!-- 第 5 级会员 / 1920×1440 档位名字（1~4 级名字固定） -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>🏷️ 第 5 级会员名字（1920×1440 档位）</span>
        </div>
      </template>
      <el-form label-width="200px">
        <el-form-item label="第 5 级名字">
          <el-input v-model="level5NameInput" maxlength="10" show-word-limit style="width: 220px;" />
          <el-button type="primary" :loading="level5NameSaving" @click="saveLevel5Name" style="margin-left: 10px;">保存</el-button>
          <span class="form-tip">默认「超超高帧」。改了以后会员等级、分配码、仪表盘、PC 档位按钮都显示新名字；高清 / 超清 / 超高清 / 超高帧 四个名字不变</span>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 激活等级FPS配置 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>🎯 激活等级FPS配置（PC端登录返回）</span>
        </div>
      </template>
      
      <el-form :model="fpsConfig" label-width="200px" v-loading="fpsLoading">
        <el-form-item label="试用 (Level 0)">
          <el-input-number
            v-model="fpsConfig.level0"
            :min="1"
            :max="240"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">试用会员的FPS上限</span>
        </el-form-item>
        
        <el-form-item label="高清 (Level 1)">
          <el-input-number
            v-model="fpsConfig.level1"
            :min="1"
            :max="240"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">高清会员的FPS上限</span>
        </el-form-item>
        
        <el-form-item label="超清 (Level 2)">
          <el-input-number
            v-model="fpsConfig.level2"
            :min="1"
            :max="240"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">超清会员的FPS上限</span>
        </el-form-item>
        
        <el-form-item label="超高清 (Level 3)">
          <el-input-number
            v-model="fpsConfig.level3"
            :min="1"
            :max="240"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">超高清会员的FPS上限</span>
        </el-form-item>
        
        <el-form-item label="超高帧 (Level 4)">
          <el-input-number
            v-model="fpsConfig.level4"
            :min="1"
            :max="240"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">超高帧会员的FPS上限</span>
        </el-form-item>

        <el-form-item :label="LEVEL_NAMES[5] + ' (Level 5)'">
          <el-input-number
            v-model="fpsConfig.level5"
            :min="1"
            :max="240"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">{{ LEVEL_NAMES[5] }}会员的FPS上限</span>
        </el-form-item>
        
        <el-form-item>
          <el-button type="primary" @click="saveFpsConfig" :loading="fpsSaving">
            保存FPS配置
          </el-button>
          <span class="form-tip">PC端登录时返回数组格式: [试用, 高清, 超清, 超高清, 超高帧, {{ LEVEL_NAMES[5] }}]</span>
        </el-form-item>
      </el-form>
    </el-card>
    
    <!-- 曝光FPS配置 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>📸 曝光FPS配置（PC端登录返回）</span>
        </div>
      </template>
      
      <el-form :model="exposureFpsConfig" label-width="200px" v-loading="exposureFpsLoading">
        <el-form-item label="试用 (Level 0)">
          <el-input-number
            v-model="exposureFpsConfig.level0"
            :min="1"
            :max="1000"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">试用会员的曝光FPS上限</span>
        </el-form-item>
        
        <el-form-item label="高清 (Level 1)">
          <el-input-number
            v-model="exposureFpsConfig.level1"
            :min="1"
            :max="1000"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">高清会员的曝光FPS上限</span>
        </el-form-item>
        
        <el-form-item label="超清 (Level 2)">
          <el-input-number
            v-model="exposureFpsConfig.level2"
            :min="1"
            :max="1000"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">超清会员的曝光FPS上限</span>
        </el-form-item>
        
        <el-form-item label="超高清 (Level 3)">
          <el-input-number
            v-model="exposureFpsConfig.level3"
            :min="1"
            :max="1000"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">超高清会员的曝光FPS上限</span>
        </el-form-item>
        
        <el-form-item label="超高帧 (Level 4)">
          <el-input-number
            v-model="exposureFpsConfig.level4"
            :min="1"
            :max="1000"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">超高帧会员的曝光FPS上限</span>
        </el-form-item>

        <el-form-item :label="LEVEL_NAMES[5] + ' (Level 5)'">
          <el-input-number
            v-model="exposureFpsConfig.level5"
            :min="1"
            :max="1000"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">{{ LEVEL_NAMES[5] }}会员的曝光FPS上限</span>
        </el-form-item>
        
        <el-form-item>
          <el-button type="primary" @click="saveExposureFpsConfig" :loading="exposureFpsSaving">
            保存曝光FPS配置
          </el-button>
          <span class="form-tip">PC端登录时返回数组格式: [试用, 高清, 超清, 超高清, 超高帧, {{ LEVEL_NAMES[5] }}]</span>
        </el-form-item>
      </el-form>
    </el-card>
    
    <!-- 账号自动清理配置 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>🧹 账号自动清理</span>
        </div>
      </template>
      
      <el-form :model="cleanupConfig" label-width="200px" v-loading="cleanupLoading">
        <el-form-item label="自动清理开关">
          <el-switch v-model="cleanupConfig.enabled" @change="saveCleanupConfig" />
          <span class="form-tip">开启后每晚0点自动清理超期未激活的iOS/Android账号</span>
        </el-form-item>
        
        <el-form-item label="未激活保留天数">
          <el-input-number
            v-model="cleanupConfig.inactiveDays"
            :min="1"
            :max="365"
            :step="1"
            style="width: 180px;"
          />
          <span class="form-tip">注册超过此天数且未激活的设备端账号将被自动清理</span>
        </el-form-item>
        
        <el-form-item label="待清理账号数">
          <el-tag :type="cleanupConfig.pendingCount > 0 ? 'warning' : 'success'" size="large">
            {{ cleanupConfig.pendingCount }} 个
          </el-tag>
          <el-button type="info" size="small" style="margin-left: 12px;" @click="refreshCleanupCount">
            刷新
          </el-button>
        </el-form-item>
        
        <el-form-item>
          <el-button type="primary" @click="saveCleanupConfig" :loading="cleanupSaving">
            保存清理配置
          </el-button>
          <el-button
            type="danger"
            @click="handleManualCleanup"
            :loading="cleanupExecuting"
            :disabled="cleanupConfig.pendingCount === 0"
          >
            立即执行清理
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 上传日志保留天数 -->
    <el-card class="config-card" style="margin-top: 20px;" v-loading="logRetLoading">
      <template #header>
        <div class="card-header">
          <span>🗂️ 日志保留天数</span>
        </div>
      </template>
      <el-form label-width="200px">
        <el-form-item label="保留天数（含今天）">
          <el-input-number v-model="logRetDays" :min="1" :max="365" :step="1" style="width: 180px;" />
          <span class="form-tip">P2P / SRT / OTG / 登录记录 / PC登录 / 日志文件 / 改密审计 按日期目录，超过的每小时自动删除；登录追踪 loginlog 删超过天数的归档文件。默认 3 天</span>
        </el-form-item>
        <el-form-item label="当前占用">
          <div style="display: flex; flex-wrap: wrap; gap: 8px;">
            <el-tag v-for="(u, name) in logRetUsage" :key="name" type="info">
              {{ name }}：{{ u.mb }} MB{{ u.oldest ? '（最早 ' + u.oldest + '）' : '' }}
            </el-tag>
          </div>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="saveLogRetention" :loading="logRetSaving">保存</el-button>
          <el-button type="danger" @click="runLogRetention" :loading="logRetRunning">立即清理</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- ⭐ iOS 滤镜默认值配置（PC iosFilterPopup 滑块的 from/to/默认值/步进/联动）-->
    <el-card class="config-card" style="margin-top: 20px;" v-loading="iosFilterLoading">
      <template #header>
        <div class="card-header">
          <span>🎨 iOS 滤镜默认值（PC 滑块上下限/步进/联动）</span>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px;">
        修改后保存, PC 端**下次打开滤镜面板**或重启 Phoenix.exe 生效. iOS 端不需要重启.
      </el-alert>

      <!-- PC端自由配置开关 -->
      <el-form size="small" style="margin-bottom: 12px;">
        <el-form-item label="PC端自由配置" label-width="120px" style="margin-bottom: 0;">
          <el-switch v-model="iosFilterForm.pcFreeConfig.enabled" active-text="开" inactive-text="关" />
          <span class="form-tip" style="margin-left: 12px;">打开后 PC 端显示联动分组配置界面, 关闭则隐藏</span>
        </el-form-item>
      </el-form>

      <!-- 表头（列名）-->
      <el-row :gutter="8" class="if-header">
        <el-col :span="2"><div class="if-col-title">参数</div></el-col>
        <el-col :span="2"><div class="if-col-title">下限</div></el-col>
        <el-col :span="2"><div class="if-col-title">默认值</div></el-col>
        <el-col :span="2"><div class="if-col-title">上限</div></el-col>
        <el-col :span="2"><div class="if-col-title">步进</div></el-col>
        <el-col :span="1"><div class="if-col-title">启用</div></el-col>
        <el-col :span="2"><div class="if-col-title">编号</div></el-col>
        <el-col :span="2"><div class="if-col-title">方向</div></el-col>
        <el-col :span="1"><div class="if-col-title">综亮</div></el-col>
        <el-col :span="2"><div class="if-col-title">方向</div></el-col>
        <el-col :span="1"><div class="if-col-title">综对</div></el-col>
        <el-col :span="2"><div class="if-col-title">方向</div></el-col>
        <el-col :span="1"><div class="if-col-title">综曝</div></el-col>
        <el-col :span="2"><div class="if-col-title">方向</div></el-col>
      </el-row>

      <!-- 9 个可调参数（含 色度 / 边缘锐化 / 逆光对比 / 增益） -->
      <el-row :gutter="8" v-for="item in iosFilterAdjustables" :key="item.key" class="if-row">
        <el-col :span="2"><div class="if-row-label">{{ item.label }}</div></el-col>
        <el-col :span="2">
          <el-input-number v-model="iosFilterForm[item.key].from"
            :precision="item.precision" :step="item.numStep" controls-position="right" size="small" style="width: 100%;" />
        </el-col>
        <el-col :span="2">
          <el-input-number v-model="iosFilterForm[item.key].default"
            :precision="item.precision" :step="item.numStep" controls-position="right" size="small" style="width: 100%;" />
        </el-col>
        <el-col :span="2">
          <el-input-number v-model="iosFilterForm[item.key].to"
            :precision="item.precision" :step="item.numStep" controls-position="right" size="small" style="width: 100%;" />
        </el-col>
        <el-col :span="2">
          <el-input-number v-model="iosFilterForm[item.key].stepSize"
            :precision="item.precision" :step="item.precision === 0 ? 1 : 0.001" :min="item.precision === 0 ? 1 : 0.001"
            controls-position="right" size="small" style="width: 100%;" />
        </el-col>
        <el-col :span="1">
          <el-switch v-model="iosFilterForm[item.key].groupEnabled" />
        </el-col>
        <el-col :span="2">
          <el-input-number v-model="iosFilterForm[item.key].groupId"
            :precision="0" :step="1" :min="0" :max="100" controls-position="right" size="small" style="width: 100%;"
            :disabled="!iosFilterForm[item.key].groupEnabled" />
        </el-col>
        <el-col :span="2">
          <el-select v-model="iosFilterForm[item.key].groupDirection" size="small" style="width: 100%;"
            :disabled="!iosFilterForm[item.key].groupEnabled || !iosFilterForm[item.key].groupId">
            <el-option label="← -1" :value="-1" />
            <el-option label="→ +1" :value="1" />
          </el-select>
        </el-col>
        <el-col :span="1">
          <el-switch v-model="iosFilterForm[item.key].brightSwitch" />
        </el-col>
        <el-col :span="2">
          <el-select v-model="iosFilterForm[item.key].brightDirection" size="small" style="width: 100%;"
            :disabled="!iosFilterForm[item.key].brightSwitch">
            <el-option label="← -1" :value="-1" />
            <el-option label="→ +1" :value="1" />
          </el-select>
        </el-col>
        <el-col :span="1">
          <el-switch v-model="iosFilterForm[item.key].brightContrastSwitch" />
        </el-col>
        <el-col :span="2">
          <el-select v-model="iosFilterForm[item.key].brightContrastDirection" size="small" style="width: 100%;"
            :disabled="!iosFilterForm[item.key].brightContrastSwitch">
            <el-option label="← -1" :value="-1" />
            <el-option label="→ +1" :value="1" />
          </el-select>
        </el-col>
        <el-col :span="1">
          <el-switch v-model="iosFilterForm[item.key].brightExposureSwitch" />
        </el-col>
        <el-col :span="2">
          <el-select v-model="iosFilterForm[item.key].brightExposureDirection" size="small" style="width: 100%;"
            :disabled="!iosFilterForm[item.key].brightExposureSwitch">
            <el-option label="← -1" :value="-1" />
            <el-option label="→ +1" :value="1" />
          </el-select>
        </el-col>
      </el-row>

      <el-divider style="margin: 16px 0;" />

      <!-- 锁定值（无滑块, PC 直接 push 给 iOS） -->
      <el-form label-width="100px" size="small">
        <el-form-item label="红色增强" style="margin-bottom: 8px;">
          <el-input-number v-model="iosFilterForm.redBoost.locked"
            :precision="3" :step="0.01" :min="0" :max="1" size="small" style="width: 200px;" />
          <span class="form-tip" style="margin-left: 12px;">锁定值, 无滑块. 0=关闭, 0.02 微红光, 0.10 强红光（仅作用于纯红像素 ♥♦）</span>
        </el-form-item>

        <el-form-item label="黑场压死" style="margin-bottom: 8px;">
          <el-input-number v-model="iosFilterForm.blackPoint.locked"
            :precision="3" :step="0.01" :min="0" :max="0.5" size="small" style="width: 200px;" />
          <span class="form-tip" style="margin-left: 12px;">压死 H.264 limited-range 伪黑. 0=关闭, 0.10 推荐, 0.15 更激进（牌面阴影会丢一些）</span>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" @click="saveIosFilterDefaults" :loading="iosFilterSaving">
            保存 iOS 滤镜默认值
          </el-button>
          <el-button @click="resetIosFilterToFallback">恢复出厂默认（不保存）</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- ⭐ iOS 三链路 开关 / 硬件默认值 / LUT -->
    <el-card class="config-card" style="margin-top: 20px;" v-loading="iosPipelineLoading">
      <template #header>
        <div class="card-header">
          <span>🔀 iOS 三链路开关（LUT / 滤镜 / 硬件）+ 硬件默认值</span>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px;">
        开关随<b>登录接口</b>下发给 iOS：<b>打开</b>=iOS 第一次（登录）及切换档位时运用对应链路的默认值；<b>关闭</b>=该链路不走（直通）。
        修改后 iOS 端<b>下次登录或切档</b>生效。白平衡 iOS 始终自动，下方白平衡默认值仅供 PC 端测试纠正用。
      </el-alert>

      <!-- 三个总开关 -->
      <el-form label-width="120px" size="small">
        <el-form-item label="LUT 链路">
          <el-switch v-model="iosPipelineForm.switches.lut" active-text="开" inactive-text="关" />
          <span class="form-tip" style="margin-left: 12px;">开=运用 LUT（下方默认 LUT 名），关=不套 LUT</span>
        </el-form-item>
        <el-form-item label="滤镜链路">
          <el-switch v-model="iosPipelineForm.switches.filter" active-text="开" inactive-text="关" />
          <span class="form-tip" style="margin-left: 12px;">开=运用上方滤镜默认值（亮度/对比度/边缘锐化/逆光对比…），关=不走滤镜</span>
        </el-form-item>
        <el-form-item label="硬件链路">
          <el-switch v-model="iosPipelineForm.switches.hardware" active-text="开" inactive-text="关" />
          <span class="form-tip" style="margin-left: 12px;">开=运用增益默认值（白平衡保持自动），关=不动硬件</span>
        </el-form-item>
      </el-form>

      <el-divider style="margin: 12px 0;" />

      <!-- 硬件默认值 (增益 / 白平衡) — from/default/to/step -->
      <el-row :gutter="8" class="if-header">
        <el-col :span="4"><div class="if-col-title">硬件参数</div></el-col>
        <el-col :span="5"><div class="if-col-title">下限 (from)</div></el-col>
        <el-col :span="5"><div class="if-col-title">默认值 (default)</div></el-col>
        <el-col :span="5"><div class="if-col-title">上限 (to)</div></el-col>
        <el-col :span="5"><div class="if-col-title">步进 (stepSize)</div></el-col>
      </el-row>
      <el-row :gutter="8" v-for="hw in [{ key: 'gain', label: '增益' }, { key: 'whiteBalance', label: '白平衡' }]"
        :key="hw.key" class="if-row">
        <el-col :span="4"><div class="if-row-label">{{ hw.label }}</div></el-col>
        <el-col :span="5">
          <el-input-number v-model="iosPipelineForm.hardware[hw.key].from"
            :step="1" controls-position="right" size="small" style="width: 100%;" />
        </el-col>
        <el-col :span="5">
          <el-input-number v-model="iosPipelineForm.hardware[hw.key].default"
            :step="1" controls-position="right" size="small" style="width: 100%;" />
        </el-col>
        <el-col :span="5">
          <el-input-number v-model="iosPipelineForm.hardware[hw.key].to"
            :step="1" controls-position="right" size="small" style="width: 100%;" />
        </el-col>
        <el-col :span="5">
          <el-input-number v-model="iosPipelineForm.hardware[hw.key].stepSize"
            :step="1" :min="1" controls-position="right" size="small" style="width: 100%;" />
        </el-col>
      </el-row>

      <el-divider style="margin: 16px 0;" />

      <!-- 默认 LUT 名 -->
      <el-form label-width="120px" size="small">
        <el-form-item label="默认 LUT 名">
          <el-select v-model="iosPipelineForm.lut.lutName" size="small" style="width: 260px;">
            <el-option v-for="name in iosLutOptions" :key="name" :label="name" :value="name" />
          </el-select>
          <span class="form-tip" style="margin-left: 12px;">LUT 链路开启时套用的查找表</span>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" @click="saveIosPipeline" :loading="iosPipelineSaving">
            保存 iOS 三链路配置
          </el-button>
          <el-button @click="resetIosPipelineToFallback">恢复出厂默认（不保存）</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 其他系统配置 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>⚙️ 其他系统配置</span>
          <el-button type="primary" size="small" @click="showAddDialog">
            <el-icon><Plus /></el-icon>
            添加配置
          </el-button>
        </div>
      </template>
      
      <el-table :data="configList" v-loading="configLoading" stripe>
        <el-table-column prop="configKey" label="配置Key" width="220" />
        <el-table-column prop="configValue" label="配置值" width="200">
          <template #default="{ row }">
            <el-tag v-if="row.configValue === 'true'" type="success">是</el-tag>
            <el-tag v-else-if="row.configValue === 'false'" type="info">否</el-tag>
            <span v-else>{{ row.configValue }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="描述" show-overflow-tooltip />
        <el-table-column prop="updatedAt" label="更新时间" width="180">
          <template #default="{ row }">
            {{ formatDate(row.updatedAt) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link size="small" @click="editConfig(row)">
              编辑
            </el-button>
            <el-popconfirm 
              title="确定删除这个配置吗？" 
              @confirm="deleteConfig(row.configKey)"
            >
              <template #reference>
                <el-button type="danger" link size="small">删除</el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
    
    <!-- 添加/编辑配置对话框 -->
    <el-dialog 
      v-model="dialogVisible" 
      :title="isEdit ? '编辑配置' : '添加配置'" 
      width="500px"
    >
      <el-form :model="configForm" :rules="rules" ref="formRef" label-width="100px">
        <el-form-item label="配置Key" prop="key">
          <el-input 
            v-model="configForm.key" 
            placeholder="如: max_connections"
            :disabled="isEdit"
          />
        </el-form-item>
        <el-form-item label="配置值" prop="value">
          <el-input v-model="configForm.value" placeholder="配置值" />
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input 
            v-model="configForm.description" 
            type="textarea"
            :rows="2"
            placeholder="配置说明"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveConfig" :loading="configSaving">
          保存
        </el-button>
      </template>
    </el-dialog>

    <!-- 流量测试白名单 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>🛡️ 流量测试白名单</span>
        </div>
      </template>
      <el-form label-width="200px">
        <el-form-item label="白名单PC设备号">
          <el-input
            v-model="burstWhitelist"
            type="textarea"
            :rows="3"
            placeholder="每行一个PC设备号，白名单内的设备不会收到广播的流量测试/整形指令"
            style="width: 400px;"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="saveBurstWhitelist" :loading="whitelistSaving">
            保存白名单
          </el-button>
          <span class="form-tip">仅影响「全部设备」类型的广播指令，单设备指令不受影响</span>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- P2P 直连配置 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>🌐 P2P 直连配置</span>
        </div>
      </template>
      
      <el-form :model="p2pConfig" label-width="200px" v-loading="p2pLoading">
        <!-- ⭐⭐ 2026-08-02 用户拍板：当前版本三端一律直接走 SRS，P2P 以后单独出专版、不再混用。
             后端登录响应已硬编码 connectMode=srs，此开关暂不生效，禁用防误解。P2P 专版恢复时一并还原。 -->
        <el-form-item label="连接方式">
          <el-radio-group v-model="p2pConfig.connectMode" disabled>
            <el-radio-button label="auto">自动(同WiFi才P2P)</el-radio-button>
            <el-radio-button label="srs">强制多人线路</el-radio-button>
          </el-radio-group>
          <span class="form-tip" style="color:#E6A23C">当前版本已固定多人线路(SRS)，此开关暂不生效——P2P 将单独出专版，不再混用</span>
        </el-form-item>

        <!-- ⭐ §56.27：编码配置改为「系统默认 + 单独设备覆盖，单独优先」，登录时按设备账号下发（取代旧的 P2P/SRS 两档） -->
        <el-form-item label="视频编码·系统默认">
          <el-radio-group v-model="codecConfig.default" @change="saveCodecConfig">
            <el-radio-button label="h264">H264</el-radio-button>
            <el-radio-button label="h265">H265</el-radio-button>
          </el-radio-group>
          <span class="form-tip">未单独设置的设备一律用此编码；设备无 H265 硬编、或观看端收不了 H265 时客户端自动回退 H264</span>
        </el-form-item>

        <el-form-item label="单独设备覆盖">
          <div style="width:100%">
            <div v-for="(row, idx) in codecConfig.devices" :key="idx" style="display:flex;align-items:center;gap:8px;margin-bottom:6px">
              <el-input v-model="row.username" placeholder="设备账号（如 otg0000100）" style="width:220px" @change="saveCodecConfig" />
              <el-radio-group v-model="row.codec" @change="saveCodecConfig">
                <el-radio-button label="h264">H264</el-radio-button>
                <el-radio-button label="h265">H265</el-radio-button>
              </el-radio-group>
              <el-button type="danger" link @click="removeCodecDevice(idx)">删除</el-button>
            </div>
            <el-button type="primary" link @click="codecConfig.devices.push({ username: '', codec: 'h265' })">+ 添加设备覆盖</el-button>
            <div class="form-tip">按设备账号覆盖系统默认（单独优先）；改动在该设备下次登录时生效，iOS / Android / OTG 账号都可以填</div>
          </div>
        </el-form-item>

        <el-form-item label="最大同时观看人数">
          <el-input-number 
            v-model="p2pConfig.maxViewers" 
            :min="1" 
            :max="8"
            style="width: 200px;"
          />
          <span class="form-tip">每台设备最多同时被多少台PC直连观看（1-8）</span>
        </el-form-item>

        <!-- ⭐ §53.3②：SRS 观看人数上限（此前只有代码默认值 2，后台无入口）。
             上限太小 + 旧观看者没减下去 = 该设备谁都拉不动（"重登没画面"的一条根因） -->
        <el-form-item label="多人线路每流观看上限">
          <el-input-number
            v-model="p2pConfig.maxViewersPerStream"
            :min="1"
            :max="16"
            style="width: 200px;"
          />
          <span class="form-tip">SRS 每条流允许几个 PC 同时观看（默认4）。撞上限时服务器会拒播、PC 表现为连上却没画面；后端已改为按时间自动剔除超过 30 分钟未刷新的陈旧观看者，正常不会再被残留占位</span>
        </el-form-item>
        
        <el-form-item label="强制走 TURN 中继">
          <el-switch v-model="p2pConfig.forceRelay" @change="saveForceRelay" />
          <span class="form-tip">开启后所有P2P连接强制走TURN中继（测试用，新登录生效）</span>
        </el-form-item>
        
        <el-form-item>
          <el-button type="primary" @click="saveP2PConfig" :loading="p2pSaving">
            保存P2P基础配置
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- STUN/TURN 节点管理 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>🔄 STUN/TURN 节点管理</span>
          <el-button type="primary" size="small" @click="showAddIceServerDialog">
            添加节点
          </el-button>
        </div>
      </template>

      <el-table :data="iceServersList" v-loading="p2pLoading" stripe>
        <el-table-column label="类型" width="100">
          <template #default="{ row }">
            <el-tag :type="row.urls && row.urls[0] && row.urls[0].startsWith('turn') ? 'warning' : 'info'" size="small">
              {{ row.urls && row.urls[0] && row.urls[0].startsWith('turn') ? 'TURN' : 'STUN' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="地址" min-width="280">
          <template #default="{ row }">
            <div v-for="url in (row.urls || [])" :key="url" style="font-family: monospace; font-size: 13px;">
              {{ url }}
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="region" label="区域" width="100">
          <template #default="{ row }">
            {{ { cn: '中国', hk: '香港', sg: '新加坡', us: '美国', jp: '日本', global: '全球' }[row.region] || row.region || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="认证" width="120">
          <template #default="{ row }">
            {{ row.username ? row.username : '-' }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ $index }">
            <el-button type="primary" size="small" link @click="editIceServer($index)">编辑</el-button>
            <el-button type="danger" size="small" link @click="removeIceServer($index)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div style="margin-top: 16px; display: flex; gap: 12px;">
        <el-button type="primary" @click="saveIceServers" :loading="iceServersSaving">
          保存节点配置
        </el-button>
        <el-button @click="addDefaultIceServers" :disabled="iceServersList.length > 0">
          填入推荐配置
        </el-button>
      </div>
    </el-card>

    <!-- ICE 节点编辑对话框 -->
    <el-dialog 
      v-model="iceServerDialogVisible" 
      :title="iceServerEditIndex >= 0 ? '编辑节点' : '添加节点'" 
      width="600px"
    >
      <el-form :model="iceServerForm" label-width="120px">
        <el-form-item label="节点类型">
          <el-radio-group v-model="iceServerForm.type" @change="onIceServerTypeChange">
            <el-radio value="stun">STUN（打洞）</el-radio>
            <el-radio value="turn">TURN（中继）</el-radio>
          </el-radio-group>
        </el-form-item>
        
        <el-form-item label="服务器地址">
          <el-input v-model="iceServerForm.host" placeholder="如: stun.qq.com:3478 或 turn.example.com:3478" />
        </el-form-item>
        
        <el-form-item label="区域">
          <el-select v-model="iceServerForm.region" style="width: 200px;">
            <el-option label="中国" value="cn" />
            <el-option label="香港" value="hk" />
            <el-option label="新加坡" value="sg" />
            <el-option label="美国" value="us" />
            <el-option label="日本" value="jp" />
            <el-option label="全球" value="global" />
          </el-select>
        </el-form-item>
        
        <template v-if="iceServerForm.type === 'turn'">
          <el-form-item label="传输协议">
            <el-checkbox-group v-model="iceServerForm.transports">
              <el-checkbox value="udp" label="UDP（推荐）" />
              <el-checkbox value="tcp" label="TCP（防火墙穿透）" />
              <el-checkbox value="tls" label="TLS（企业防火墙）" />
            </el-checkbox-group>
          </el-form-item>
          <el-form-item label="用户名">
            <el-input v-model="iceServerForm.username" placeholder="TURN 认证用户名" />
          </el-form-item>
          <el-form-item label="密码">
            <el-input v-model="iceServerForm.credential" type="password" show-password placeholder="TURN 认证密码" />
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="iceServerDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="confirmIceServer">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { getSrsConfig, setSrsConfig, getSystemConfigs, setSystemConfig, deleteSystemConfig, getCleanupConfig, setCleanupConfig, getCleanupCount, executeCleanup, getLogRetention, setLogRetention, executeLogRetention, getIosFilterDefaults, setIosFilterDefaults, getIosPipeline, setIosPipeline, clearDeviceKey, getPcCaptcha, setPcCaptcha } from '@/api/admin'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import { LEVEL_NAMES } from '@/utils/levels'

// SRS配置
const srsConfig = reactive({
  maxViewersPerStream: 2,
  requirePublishToken: false,
  requirePlayToken: false
})
const srsLoading = ref(false)
const srsSaving = ref(false)

// 设备端功能配置
const deviceConfig = reactive({
  scanEnabled: true,
  accountDeleteEnabled: false,
  deviceVerifyEnabled: true,
  defaultCjfps: 100,
  defaultFps: 100,
  defaultBitrate: 35,
  defaultFirstfps: 100,
  highSpeed240Enabled: false,
  // §71b 强制安装实例ID（反克隆收口开关），默认关闭
  installIdRequired: false,
  // §72 强制硬件密钥（TEE/Secure Enclave 签名验证），默认关闭
  hwkeyRequired: false
})
// §72 重置设备硬件密钥
const hwkeyResetDeviceId = ref('')
const hwkeyResetting = ref(false)
const deviceLoading = ref(false)
const deviceSaving = ref(false)

// §91→§94 移机设置：只剩总后台跨设备开关（子代理改按代理开关，见客户管理→权限）
const transferConfig = reactive({
  crossPlatformAdmin: false
})

// 流量整形配置
const shaperConfig = reactive({
  minInterval: 10
})
const shaperLoading = ref(false)
const shaperSaving = ref(false)

// §104.10 PC 端等级默认时长（system_config: pc.activation.luxury.months / pc.activation.supreme.months）
const pcDurationConfig = reactive({ luxuryMonths: 12, supremeMonths: 12 })
const pcDurationLoading = ref(false)
// §107 PC 登录页公共滚屏（system_config: pc.login.marquee.enabled / pc.login.marquee.text）
const pcMarqueeConfig = reactive({ enabled: false, text: '' })
const pcMarqueeSaving = ref(false)
const pcDurationSaving = ref(false)

// 激活等级FPS配置
const fpsConfig = reactive({
  level0: 30,
  level1: 60,
  level2: 120,
  level3: 180,
  level4: 240,
  level5: 240
})

// 第 5 级名字（超超高帧，总后台可改；PC / App / 两个后台都跟着变）
const level5NameInput = ref('超超高帧')
const level5NameSaving = ref(false)
const saveLevel5Name = async () => {
  const name = (level5NameInput.value || '').trim()
  if (!name) return ElMessage.warning('名字不能为空')
  if (name.length > 10) return ElMessage.warning('名字最多 10 个字')
  level5NameSaving.value = true
  try {
    await setSystemConfig({ key: 'level5.name', value: name, description: '第 5 级会员 / 1920×1440 档位的名字（1~4 级名字固定）' })
    LEVEL_NAMES[5] = name
    ElMessage.success('已保存，PC / App 下次登录显示新名字')
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    level5NameSaving.value = false
  }
}
const fpsLoading = ref(false)
const fpsSaving = ref(false)

// 曝光FPS配置
const exposureFpsConfig = reactive({
  level0: 30,
  level1: 60,
  level2: 120,
  level3: 180,
  level4: 240,
  level5: 240
})
const exposureFpsLoading = ref(false)
const exposureFpsSaving = ref(false)

// 账号清理配置
const cleanupConfig = reactive({
  enabled: true,
  inactiveDays: 30,
  pendingCount: 0
})
const cleanupLoading = ref(false)
const cleanupSaving = ref(false)
const cleanupExecuting = ref(false)

// 日志保留天数
const logRetDays = ref(3)
const logRetUsage = ref({})
const logRetLoading = ref(false)
const logRetSaving = ref(false)
const logRetRunning = ref(false)

// ⭐ iOS 滤镜默认值 — 表单 UI 配置 (代替之前的 JSON textarea)
const iosFilterLoading = ref(false)
const iosFilterSaving = ref(false)

// 9 个可调滑块的元信息 (用于 v-for 渲染)
const iosFilterAdjustables = [
  { key: 'brightness',    label: '亮度',       numStep: 0.01, precision: 3 },
  { key: 'gamma',         label: '伽马',       numStep: 0.01, precision: 3 },
  { key: 'contrast',      label: '对比度',     numStep: 0.01, precision: 3 },
  { key: 'saturation',    label: '红外模式',   numStep: 0.01, precision: 3 },
  { key: 'chroma',        label: '色度',       numStep: 0.01, precision: 3 },
  { key: 'exposure',      label: '曝光度',     numStep: 0.01, precision: 3 },
  { key: 'sharpness',     label: '边缘锐化',   numStep: 0.01, precision: 3 },
  { key: 'highlightLift', label: '逆光对比',   numStep: 0.01, precision: 3 },
  { key: 'gain',          label: '增益',       numStep: 1,    precision: 0 }
]

// 出厂默认值 (用于 fallback / 还原按钮)
const buildDefaultIosFilterForm = () => ({
  pcFreeConfig:  { enabled: false },
  brightness:    { from: 0.8, to: 2.0,  default: 1.10, stepSize: 0.02, groupEnabled: true, groupId: 1, groupDirection: -1, brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
  gamma:         { from: 0.8, to: 2.0,  default: 1.10, stepSize: 0.01, groupEnabled: true, groupId: 1, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
  contrast:      { from: 0.8, to: 1.30, default: 1.10, stepSize: 0.02, groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
  saturation:    { from: 0.0, to: 2.0,  default: 1.10, stepSize: 0.02, groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
  chroma:        { from: 0.0, to: 1.0,  default: 0.0,  stepSize: 0.05, groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
  exposure:      { from: 0.6, to: 1.6,  default: 1.10, stepSize: 0.02, groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
  sharpness:     { from: 0.0, to: 1.0,  default: 0.20, stepSize: 0.05, groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
  highlightLift: { from: 0.0, to: 1.0,  default: 0.0,  stepSize: 0.02, groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
  gain:          { from: 0,   to: 100,  default: 20,   stepSize: 1,    groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
  redBoost:      { locked: 0.02 },
  blackPoint:    { locked: 0.10 }
})

const iosFilterForm = reactive(buildDefaultIosFilterForm())

// ⭐ iOS 三链路 开关 / 硬件默认值 / LUT — 表单状态
const iosPipelineLoading = ref(false)
const iosPipelineSaving = ref(false)

const buildDefaultIosPipelineForm = () => ({
  switches: { lut: false, filter: true, hardware: true },
  hardware: {
    gain:         { from: 0, to: 100, default: 20, stepSize: 1 },
    whiteBalance: { from: 0, to: 100, default: 50, stepSize: 1 }
  },
  lut: { lutName: 'lookup' }
})

const iosPipelineForm = reactive(buildDefaultIosPipelineForm())

// LUT 可选名称 (与 iOS NV12LUTProcessor 支持的一致)
const iosLutOptions = [
  'lookup',
  'lookup_soft_elegance_1',
  'lookup_soft_elegance_2',
  'lookup_amatorka',
  'lookup_miss_etikate'
]

// 系统配置列表
const configList = ref([])
const configLoading = ref(false)

// 对话框
const dialogVisible = ref(false)
const isEdit = ref(false)
const configForm = reactive({
  key: '',
  value: '',
  description: ''
})
const configSaving = ref(false)
const formRef = ref()

const rules = {
  key: [{ required: true, message: '请输入配置Key', trigger: 'blur' }],
  value: [{ required: true, message: '请输入配置值', trigger: 'blur' }]
}

// 流量测试白名单
const burstWhitelist = ref('')
const whitelistSaving = ref(false)

// P2P 直连配置
const p2pConfig = reactive({
  maxViewers: 4,
  forceRelay: false,
  connectMode: 'auto',        // 'auto'(同WiFi才P2P，设备端推流前判) | 'srs'(强制多人线路)
  // ⭐ §53.3② SRS 每条流观看上限（原来只有代码默认值，后台无入口）
  maxViewersPerStream: 4
})

// ⭐ §56.27 视频编码：系统默认 + 单独设备覆盖（devices: [{username, codec}]；后端整体缺省 h264）
const codecConfig = reactive({
  default: 'h264',
  devices: []
})

const removeCodecDevice = (idx) => {
  codecConfig.devices.splice(idx, 1)
  saveCodecConfig()
}
const p2pLoading = ref(false)
const p2pSaving = ref(false)

// ICE 节点管理
const iceServersList = ref([])
const iceServersSaving = ref(false)
const iceServerDialogVisible = ref(false)
const iceServerEditIndex = ref(-1)
const iceServerForm = reactive({
  type: 'turn',
  host: '',
  region: 'cn',
  transports: ['udp', 'tcp'],
  username: 'p2puser',
  credential: ''
})

// 加载SRS配置
const loadSrsConfig = async () => {
  srsLoading.value = true
  try {
    const res = await getSrsConfig()
    // 后端返回格式: { success: true, data: { maxViewersPerStream, requirePublishToken, requirePlayToken } }
    const data = res.data || res
    srsConfig.maxViewersPerStream = data.maxViewersPerStream ?? 2
    srsConfig.requirePublishToken = data.requirePublishToken ?? false
    srsConfig.requirePlayToken = data.requirePlayToken ?? false
    console.log('加载SRS配置:', data)
  } catch (e) {
    console.error('加载SRS配置失败:', e)
  } finally {
    srsLoading.value = false
  }
}

// 保存SRS配置
const saveSrsConfig = async () => {
  srsSaving.value = true
  try {
    console.log('保存SRS配置:', srsConfig)
    await setSrsConfig(srsConfig)
    ElMessage.success('SRS配置保存成功')
    // 重新加载配置列表（因为SRS配置也在system_config表中）
    loadConfigList()
  } catch (e) {
    console.error('保存SRS配置失败:', e)
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    srsSaving.value = false
  }
}

/**
 * 解析FPS JSON数组字符串，如 "[30,60,120,180,240]"
 * 返回长度为5的数组，解析失败返回默认值
 */
// 6 项 [试用, 1~5 级]；加第 5 级以前存的 5 项 → 第 5 级沿用第 4 级（与后端 SystemConfigService 一致）
const parseFpsArray = (jsonStr, defaults = [30, 60, 120, 180, 240, 240], max = 240) => {
  if (!jsonStr) return [...defaults]
  try {
    let arr = JSON.parse(jsonStr)
    if (Array.isArray(arr) && arr.length === 5) arr = [...arr, arr[4]]
    if (Array.isArray(arr) && arr.length === 6) {
      return arr.map((v, i) => {
        const n = parseInt(v)
        return (isNaN(n) || n < 1 || n > max) ? defaults[i] : n
      })
    }
  } catch (e) { /* ignore */ }
  return [...defaults]
}

/**
 * 统一加载所有配置（设备功能 + FPS + 曝光FPS + 配置列表）
 * 全部通过通用接口 GET /admin/system/config 获取，不依赖专用接口
 */
const loadAllConfigs = async () => {
  deviceLoading.value = true
  shaperLoading.value = true
  fpsLoading.value = true
  exposureFpsLoading.value = true
  configLoading.value = true
  try {
    const res = await getSystemConfigs()
    const configs = res.data || res.configs || []
    console.log('[SystemConfig] 加载配置数量:', configs.length)

    // ========== 设备端功能配置 ==========
    const findVal = (key) => {
      const item = configs.find(c => c.configKey === key)
      return item ? item.configValue : null
    }

    const scanVal    = findVal('device.scan.enabled')
    const deleteVal  = findVal('account.delete.enabled')
    const verifyVal  = findVal('device.verify.enabled')
    const cjfpsVal   = findVal('device.default.cjfps')
    const dFpsVal    = findVal('device.default.fps')
    const bitrateVal = findVal('device.default.bitrate')
    const firstfpsVal = findVal('device.default.firstfps')

    deviceConfig.scanEnabled          = scanVal    ? (scanVal === 'true' || scanVal === '1') : true
    deviceConfig.accountDeleteEnabled = deleteVal  ? (deleteVal === 'true' || deleteVal === '1') : false
    deviceConfig.deviceVerifyEnabled  = verifyVal  ? (verifyVal === 'true' || verifyVal === '1') : true
    deviceConfig.defaultCjfps         = cjfpsVal   ? (parseInt(cjfpsVal) || 100) : 100
    deviceConfig.defaultFps           = dFpsVal    ? (parseInt(dFpsVal) || 100) : 100
    deviceConfig.defaultBitrate       = bitrateVal ? (parseInt(bitrateVal) || 35) : 35
    deviceConfig.defaultFirstfps      = firstfpsVal ? (parseInt(firstfpsVal) || 100) : 100

    const highSpeed240Val = findVal('device.highspeed240.enabled')
    deviceConfig.highSpeed240Enabled  = highSpeed240Val ? (highSpeed240Val === 'true' || highSpeed240Val === '1') : false

    // §71b 强制安装实例ID（反克隆收口开关），默认关闭
    const installReqVal = findVal('device.install.required')
    deviceConfig.installIdRequired    = installReqVal ? (installReqVal === 'true' || installReqVal === '1') : false

    // §72 强制硬件密钥（TEE/Secure Enclave），默认关闭
    const hwkeyReqVal = findVal('device.hwkey.required')
    deviceConfig.hwkeyRequired        = hwkeyReqVal ? (hwkeyReqVal === 'true' || hwkeyReqVal === '1') : false

    // §91→§94 跨设备移机开关（只剩总后台），默认关闭
    const crossAdminVal = findVal('transfer.cross.platform.admin')
    transferConfig.crossPlatformAdmin = crossAdminVal ? (crossAdminVal === 'true' || crossAdminVal === '1') : false

    // ========== 流量整形配置 ==========
    const shaperMinVal = findVal('shaper.min.interval')
    shaperConfig.minInterval = shaperMinVal ? (parseInt(shaperMinVal) || 10) : 10

    // ========== §104.10 PC 端等级默认时长 ==========
    const pcLuxVal = findVal('pc.activation.luxury.months')
    const pcSupVal = findVal('pc.activation.supreme.months')
    pcDurationConfig.luxuryMonths  = pcLuxVal ? (parseInt(pcLuxVal) || 12) : 12
    pcDurationConfig.supremeMonths = pcSupVal ? (parseInt(pcSupVal) || 12) : 12

    // ========== §107 PC 登录页公共滚屏 ==========
    const marqueeOnVal = findVal('pc.login.marquee.enabled')
    pcMarqueeConfig.enabled = marqueeOnVal === 'true' || marqueeOnVal === '1'
    pcMarqueeConfig.text = findVal('pc.login.marquee.text') || ''

    // ========== 激活等级FPS配置 ==========
    const levelFpsVal = findVal('level.fps.config')
    const fpsArr = parseFpsArray(levelFpsVal)
    fpsConfig.level0 = fpsArr[0]
    fpsConfig.level1 = fpsArr[1]
    fpsConfig.level2 = fpsArr[2]
    fpsConfig.level3 = fpsArr[3]
    fpsConfig.level4 = fpsArr[4]
    fpsConfig.level5 = fpsArr[5]

    // ========== 曝光FPS配置（⭐ 需求#10：max 600→1000）==========
    const exposureFpsVal = findVal('level.exposure.fps.config')
    const exposureArr = parseFpsArray(exposureFpsVal, [30, 60, 120, 180, 240, 240], 1000)
    exposureFpsConfig.level0 = exposureArr[0]
    exposureFpsConfig.level1 = exposureArr[1]
    exposureFpsConfig.level2 = exposureArr[2]
    exposureFpsConfig.level3 = exposureArr[3]
    exposureFpsConfig.level4 = exposureArr[4]
    exposureFpsConfig.level5 = exposureArr[5]

    // ========== 第 5 级名字（超超高帧，可改；1~4 级名字固定）==========
    level5NameInput.value = findVal('level5.name') || '超超高帧'

    // ========== 配置列表 ==========
    configList.value = configs

    // ========== 流量白名单 ==========
    const whitelistVal = findVal('burst.whitelist.devices')
    if (whitelistVal) burstWhitelist.value = whitelistVal.split(/[,;]/).map(s => s.trim()).filter(Boolean).join('\n')

    // ========== P2P 配置 ==========
    const p2pMaxViewers = findVal('p2p.max.viewers')
    if (p2pMaxViewers) p2pConfig.maxViewers = parseInt(p2pMaxViewers) || 4
    const p2pForceRelay = findVal('p2p.force.relay')
    if (p2pForceRelay) p2pConfig.forceRelay = p2pForceRelay === 'true'
    // ⭐ 2026-08-02：后端已硬编码 srs（不再读 connect.mode），这里固定显示实际生效值，避免误导
    p2pConfig.connectMode = 'srs'
    // ⭐ §56.27 视频编码（系统默认 + 单独设备覆盖；缺省=h264、无覆盖）
    try {
      const codecJson = findVal('video.codec.config')
      if (codecJson) {
        const c = JSON.parse(codecJson)
        codecConfig.default = (c.default === 'h265') ? 'h265' : 'h264'
        codecConfig.devices = Object.entries(c.devices || {})
          .filter(([, v]) => v === 'h264' || v === 'h265')
          .map(([username, codec]) => ({ username, codec }))
      }
    } catch (e) { console.warn('video.codec.config JSON parse error') }
    // ⭐ §53.3② SRS 每条流观看上限（缺省=4）
    const maxPerStream = findVal('max_viewers_per_stream')
    if (maxPerStream) p2pConfig.maxViewersPerStream = parseInt(maxPerStream) || 4
    const p2pIceServersJson = findVal('p2p.ice.servers')
    if (p2pIceServersJson) {
      try { iceServersList.value = JSON.parse(p2pIceServersJson) } catch(e) { console.warn('ICE servers JSON parse error') }
    }

    console.log('[SystemConfig] 设备配置:', JSON.stringify(deviceConfig))
    console.log('[SystemConfig] FPS配置:', fpsArr)
    console.log('[SystemConfig] 曝光FPS配置:', exposureArr)
  } catch (e) {
    console.error('加载系统配置失败:', e)
  } finally {
    deviceLoading.value = false
    shaperLoading.value = false
    fpsLoading.value = false
    p2pLoading.value = false
    exposureFpsLoading.value = false
    configLoading.value = false
  }
}

// 保存设备端功能配置
const saveDeviceConfig = async () => {
  deviceSaving.value = true
  try {
    await Promise.all([
      setSystemConfig({
        key: 'device.scan.enabled',
        value: deviceConfig.scanEnabled ? 'true' : 'false',
        description: '设备端扫码功能开关（iOS/Android登录时返回）'
      }),
      setSystemConfig({
        key: 'account.delete.enabled',
        value: deviceConfig.accountDeleteEnabled ? 'true' : 'false',
        description: 'iOS/Android账号注销功能开关，关闭时接口返回失败'
      }),
      setSystemConfig({
        key: 'device.verify.enabled',
        value: deviceConfig.deviceVerifyEnabled ? 'true' : 'false',
        description: '设备ID验证开关（iOS/Android登录时校验设备号），默认开启'
      }),
      setSystemConfig({
        key: 'device.default.cjfps',
        value: String(deviceConfig.defaultCjfps),
        description: 'iOS/Android登录时重置的采集帧率默认值'
      }),
      setSystemConfig({
        key: 'device.default.fps',
        value: String(deviceConfig.defaultFps),
        description: 'iOS/Android登录时重置的推流帧率默认值'
      }),
      setSystemConfig({
        key: 'device.default.bitrate',
        value: String(deviceConfig.defaultBitrate),
        description: 'iOS/Android登录时重置的码率默认值'
      }),
      setSystemConfig({
        key: 'device.default.firstfps',
        value: String(deviceConfig.defaultFirstfps),
        description: 'PC端登录时返回的初始帧率'
      }),
      setSystemConfig({
        key: 'device.highspeed240.enabled',
        value: deviceConfig.highSpeed240Enabled ? 'true' : 'false',
        description: '240fps高速模式开关（仅超高帧Level4可用），默认关闭'
      }),
      setSystemConfig({
        key: 'device.install.required',
        value: deviceConfig.installIdRequired ? 'true' : 'false',
        description: '§71b 强制安装实例ID（反克隆收口）：开启后手机端登录/WS必须带installId，老版本提示更新App，默认关闭'
      }),
      setSystemConfig({
        key: 'device.hwkey.required',
        value: deviceConfig.hwkeyRequired ? 'true' : 'false',
        description: '§72 强制硬件密钥（反克隆治本）：开启后手机端登录必须带TEE/SecureEnclave签名并与已存公钥匹配，默认关闭'
      })
    ])
    ElMessage.success('设备功能配置保存成功')
    loadAllConfigs()
  } catch (e) {
    console.error('保存设备功能配置失败:', e)
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    deviceSaving.value = false
  }
}

// §72 重置设备硬件公钥（换机/重装被强制硬件密钥拦下时客服操作）
const resetDeviceKey = async () => {
  const dev = (hwkeyResetDeviceId.value || '').trim()
  if (!dev) { ElMessage.warning('请输入设备号'); return }
  hwkeyResetting.value = true
  try {
    const res = await clearDeviceKey({ deviceId: dev })
    const hadKey = res.hadKey === true || (res.data && res.data.hadKey === true)
    ElMessage.success(hadKey ? '已重置：该设备号旧公钥已清除，用户重新登录即自动认领' : '该设备号本来就没有绑定公钥（无需重置）')
    hwkeyResetDeviceId.value = ''
  } catch (e) {
    ElMessage.error('重置失败: ' + (e.message || '未知错误'))
  } finally {
    hwkeyResetting.value = false
  }
}

// §91 跨设备移机开关（切换即保存，立即生效——后端每次移机实时读库）
const saveTransferCrossAdmin = async (val) => {
  try {
    await setSystemConfig({
      key: 'transfer.cross.platform.admin',
      value: val ? 'true' : 'false',
      description: '§91 总后台跨设备移机开关：开=总后台移机可跨 iOS/Android/OTG，默认关=平台硬隔离'
    })
    ElMessage.success(val ? '已开启：总后台可跨设备移机' : '已关闭：总后台移机恢复平台隔离')
  } catch (e) {
    transferConfig.crossPlatformAdmin = !val  // 保存失败回滚开关显示
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  }
}

// 保存流量整形配置
const saveShaperConfig = async () => {
  shaperSaving.value = true
  try {
    const val = Math.max(5, shaperConfig.minInterval)
    await setSystemConfig({
      key: 'shaper.min.interval',
      value: String(val),
      description: '流量整形定时任务最小触发间隔（秒），最低5秒'
    })
    ElMessage.success('流量整形配置保存成功')
    loadAllConfigs()
  } catch (e) {
    console.error('保存流量整形配置失败:', e)
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    shaperSaving.value = false
  }
}

// §104.10 保存 PC 端等级默认时长
const savePcDurationConfig = async () => {
  pcDurationSaving.value = true
  try {
    const lux = Math.max(1, parseInt(pcDurationConfig.luxuryMonths) || 12)
    const sup = Math.max(1, parseInt(pcDurationConfig.supremeMonths) || 12)
    await Promise.all([
      setSystemConfig({ key: 'pc.activation.luxury.months',  value: String(lux), description: 'PC 豪华版默认时长（月）' }),
      setSystemConfig({ key: 'pc.activation.supreme.months', value: String(sup), description: 'PC 至尊版默认时长（月）' })
    ])
    ElMessage.success('PC 默认时长保存成功')
    loadAllConfigs()
  } catch (e) {
    console.error('保存 PC 默认时长失败:', e)
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    pcDurationSaving.value = false
  }
}

// §107 保存 PC 登录页公共滚屏
const savePcMarqueeConfig = async () => {
  pcMarqueeSaving.value = true
  try {
    await Promise.all([
      setSystemConfig({ key: 'pc.login.marquee.enabled', value: String(!!pcMarqueeConfig.enabled), description: 'PC 登录页公共滚屏开关' }),
      setSystemConfig({ key: 'pc.login.marquee.text', value: (pcMarqueeConfig.text || '').trim(), description: 'PC 登录页公共滚屏内容' })
    ])
    ElMessage.success('滚屏已保存，PC 下次打开登录页生效')
    loadAllConfigs()
  } catch (e) {
    console.error('保存滚屏失败:', e)
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    pcMarqueeSaving.value = false
  }
}

// 保存FPS配置（通过通用接口保存JSON数组字符串）
const saveFpsConfig = async () => {
  fpsSaving.value = true
  try {
    const arr = [fpsConfig.level0, fpsConfig.level1, fpsConfig.level2, fpsConfig.level3, fpsConfig.level4, fpsConfig.level5]
    await setSystemConfig({
      key: 'level.fps.config',
      value: JSON.stringify(arr),
      description: '各激活等级对应FPS值: [试用,高清,超清,超高清,超高帧,第5级]'
    })
    ElMessage.success('FPS配置保存成功')
    loadAllConfigs()
  } catch (e) {
    console.error('保存FPS配置失败:', e)
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    fpsSaving.value = false
  }
}

// 保存曝光FPS配置（通过通用接口保存JSON数组字符串）
const saveExposureFpsConfig = async () => {
  exposureFpsSaving.value = true
  try {
    const arr = [exposureFpsConfig.level0, exposureFpsConfig.level1, exposureFpsConfig.level2, exposureFpsConfig.level3, exposureFpsConfig.level4, exposureFpsConfig.level5]
    await setSystemConfig({
      key: 'level.exposure.fps.config',
      value: JSON.stringify(arr),
      description: '各激活等级对应曝光FPS值: [试用,高清,超清,超高清,超高帧,第5级]'
    })
    ElMessage.success('曝光FPS配置保存成功')
    loadAllConfigs()
  } catch (e) {
    console.error('保存曝光FPS配置失败:', e)
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    exposureFpsSaving.value = false
  }
}

// ========== 账号清理配置 ==========

const loadCleanupConfig = async () => {
  cleanupLoading.value = true
  try {
    const res = await getCleanupConfig()
    const data = res.data || res
    cleanupConfig.enabled = data.enabled ?? true
    cleanupConfig.inactiveDays = data.inactiveDays ?? 30
    await refreshCleanupCount()
  } catch (e) {
    console.error('加载清理配置失败:', e)
  } finally {
    cleanupLoading.value = false
  }
}

const refreshCleanupCount = async () => {
  try {
    const res = await getCleanupCount()
    const data = res.data || res
    cleanupConfig.pendingCount = data.count ?? 0
  } catch (e) {
    console.error(e)
  }
}

const saveCleanupConfig = async () => {
  cleanupSaving.value = true
  try {
    await setCleanupConfig({
      enabled: cleanupConfig.enabled,
      inactiveDays: cleanupConfig.inactiveDays
    })
    ElMessage.success('清理配置保存成功')
    await refreshCleanupCount()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    cleanupSaving.value = false
  }
}

const handleManualCleanup = async () => {
  try {
    await ElMessageBox.confirm(
      `确定立即清理 ${cleanupConfig.pendingCount} 个超期未激活账号吗？此操作不可撤销！`,
      '立即清理',
      { type: 'warning', confirmButtonText: '确定清理', cancelButtonText: '取消' }
    )
    cleanupExecuting.value = true
    const res = await executeCleanup()
    const data = res.data || res
    ElMessage.success(data.message || `清理完成，共删除 ${data.deletedCount} 个账号`)
    await refreshCleanupCount()
  } catch (e) {
    if (e !== 'cancel') {
      ElMessage.error('清理失败: ' + (e.message || '未知错误'))
    }
  } finally {
    cleanupExecuting.value = false
  }
}

// ========== 日志保留天数 ==========

const loadLogRetention = async () => {
  logRetLoading.value = true
  try {
    const res = await getLogRetention()
    const data = res.data || res
    logRetDays.value = data.days ?? 3
    logRetUsage.value = data.usage || {}
  } catch (e) {
    console.error('加载日志保留天数失败:', e)
  } finally {
    logRetLoading.value = false
  }
}

const saveLogRetention = async () => {
  logRetSaving.value = true
  try {
    await setLogRetention({ days: logRetDays.value })
    ElMessage.success(`已保存：日志保留 ${logRetDays.value} 天，超过的每小时自动删除`)
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    logRetSaving.value = false
  }
}

const runLogRetention = async () => {
  try {
    await ElMessageBox.confirm(
      `按已保存的天数立即删除过期日志（保留 ${logRetDays.value} 天需先点「保存」），不可撤销，确定？`,
      '立即清理日志',
      { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' }
    )
    logRetRunning.value = true
    const res = await executeLogRetention()
    const data = res.data || res
    ElMessage.success(`清理完成：删除日期目录 ${data.deletedDirs} 个、登录追踪归档 ${data.deletedFiles} 个，释放约 ${data.freedMb} MB`)
    await loadLogRetention()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error('清理失败: ' + (e.message || '未知错误'))
  } finally {
    logRetRunning.value = false
  }
}

// 加载系统配置列表（单独重载，如添加/删除配置后用）
const loadConfigList = async () => {
  configLoading.value = true
  try {
    const res = await getSystemConfigs()
    configList.value = res.data || res.configs || []
  } catch (e) {
    console.error(e)
  } finally {
    configLoading.value = false
  }
}

// 显示添加对话框
const showAddDialog = () => {
  isEdit.value = false
  configForm.key = ''
  configForm.value = ''
  configForm.description = ''
  dialogVisible.value = true
}

// 编辑配置
const editConfig = (row) => {
  isEdit.value = true
  configForm.key = row.configKey
  configForm.value = row.configValue
  configForm.description = row.description || ''
  dialogVisible.value = true
}

// 保存配置
const saveConfig = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  
  configSaving.value = true
  try {
    await setSystemConfig(configForm)
    ElMessage.success('配置保存成功')
    dialogVisible.value = false
    loadAllConfigs()
  } catch (e) {
    console.error(e)
  } finally {
    configSaving.value = false
  }
}

// 删除配置
const deleteConfig = async (key) => {
  try {
    await deleteSystemConfig(key)
    ElMessage.success('配置删除成功')
    loadAllConfigs()
  } catch (e) {
    console.error(e)
  }
}

// 格式化日期
const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

// ========== 流量白名单方法 ==========

const saveBurstWhitelist = async () => {
  whitelistSaving.value = true
  try {
    const devices = burstWhitelist.value.split(/[\n,;]/).map(s => s.trim()).filter(Boolean).join(',')
    await setSystemConfig({
      key: 'burst.whitelist.devices',
      value: devices,
      description: '流量测试白名单PC设备号（逗号分隔），白名单内设备不收广播指令'
    })
    ElMessage.success('白名单保存成功')
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    whitelistSaving.value = false
  }
}

// ========== P2P 配置方法 ==========

const saveP2PConfig = async () => {
  p2pSaving.value = true
  try {
    await setSystemConfig({
      key: 'p2p.max.viewers',
      value: String(p2pConfig.maxViewers),
      description: 'P2P直连最大同时观看人数（1-8）'
    })
    // ⭐ §53.3②：SRS 每条流观看上限（撞上限会拒播，表现为"连上却没画面"）
    await setSystemConfig({
      key: 'max_viewers_per_stream',
      value: String(p2pConfig.maxViewersPerStream),
      description: 'SRS每条流允许同时观看的PC数（默认4）'
    })
    ElMessage.success('P2P基础配置保存成功（新登录生效）')
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    p2pSaving.value = false
  }
}

// ⭐ §56.27：视频编码「系统默认 + 单独设备覆盖」，存 video.codec.config JSON，登录时按设备账号下发
const saveCodecConfig = async () => {
  try {
    const devices = {}
    for (const row of codecConfig.devices) {
      const u = (row.username || '').trim()
      if (u && (row.codec === 'h264' || row.codec === 'h265')) devices[u] = row.codec
    }
    await setSystemConfig({
      key: 'video.codec.config',
      value: JSON.stringify({ default: codecConfig.default === 'h265' ? 'h265' : 'h264', devices }),
      description: '视频编码：系统默认 + 单独设备覆盖（单独优先，双默认h264），登录时按设备账号下发'
    })
    ElMessage.success('编码配置已保存（各设备下次登录生效）')
  } catch (e) {
    ElMessage.error('保存失败')
  }
}

const saveForceRelay = async (val) => {
  try {
    await setSystemConfig({
      key: 'p2p.force.relay',
      value: val ? 'true' : 'false',
      description: '强制走TURN中继（测试用）'
    })
    ElMessage.success('TURN中继设置已保存（新登录生效）')
  } catch (e) {
    ElMessage.error('保存失败')
  }
}

const saveConnectMode = async (val) => {
  try {
    await setSystemConfig({
      key: 'connect.mode',
      value: val === 'srs' ? 'srs' : 'auto',
      description: '连接方式：auto(设备端推流前判同WiFi才走P2P) 或 srs(强制多人线路)'
    })
    ElMessage.success(`连接方式已切换为 ${val === 'srs' ? '强制多人线路' : '自动(同WiFi才P2P)'}（新登录生效）`)
  } catch (e) {
    ElMessage.error('保存失败')
  }
}

const saveIceServers = async () => {
  iceServersSaving.value = true
  try {
    await setSystemConfig({
      key: 'p2p.ice.servers',
      value: JSON.stringify(iceServersList.value),
      description: 'P2P ICE服务器列表'
    })
    ElMessage.success('ICE节点配置保存成功（新登录的用户生效）')
  } catch (e) {
    ElMessage.error('保存失败')
  } finally {
    iceServersSaving.value = false
  }
}

const showAddIceServerDialog = () => {
  iceServerEditIndex.value = -1
  iceServerForm.type = 'turn'
  iceServerForm.host = ''
  iceServerForm.region = 'cn'
  iceServerForm.transports = ['udp', 'tcp']
  iceServerForm.username = 'p2puser'
  iceServerForm.credential = ''
  iceServerDialogVisible.value = true
}

const editIceServer = (index) => {
  iceServerEditIndex.value = index
  const server = iceServersList.value[index]
  const firstUrl = (server.urls || [])[0] || ''
  const isTurn = firstUrl.startsWith('turn')
  iceServerForm.type = isTurn ? 'turn' : 'stun'
  
  let host = firstUrl.replace(/^(stun:|turn:|turns:)/, '')
  if (host.includes('?')) host = host.split('?')[0]
  iceServerForm.host = host
  iceServerForm.region = server.region || 'cn'
  iceServerForm.username = server.username || ''
  iceServerForm.credential = server.credential || ''
  iceServerForm.transports = []
  for (const url of (server.urls || [])) {
    if (url.includes('transport=udp')) iceServerForm.transports.push('udp')
    else if (url.includes('transport=tcp') && url.startsWith('turns:')) iceServerForm.transports.push('tls')
    else if (url.includes('transport=tcp')) iceServerForm.transports.push('tcp')
    else if (isTurn && !url.includes('transport=')) iceServerForm.transports.push('udp')
  }
  if (iceServerForm.transports.length === 0 && isTurn) iceServerForm.transports = ['udp']
  iceServerDialogVisible.value = true
}

const removeIceServer = (index) => {
  iceServersList.value.splice(index, 1)
}

const onIceServerTypeChange = () => {
  if (iceServerForm.type === 'stun') {
    iceServerForm.transports = []
    iceServerForm.username = ''
    iceServerForm.credential = ''
  }
}

const confirmIceServer = () => {
  if (!iceServerForm.host) {
    ElMessage.warning('请输入服务器地址')
    return
  }
  
  const server = { region: iceServerForm.region }
  
  if (iceServerForm.type === 'stun') {
    server.urls = ['stun:' + iceServerForm.host]
  } else {
    const urls = []
    const host = iceServerForm.host
    for (const transport of iceServerForm.transports) {
      if (transport === 'tls') {
        const tlsHost = host.includes(':') ? host.replace(/:\d+/, ':5349') : host + ':5349'
        urls.push('turns:' + tlsHost + '?transport=tcp')
      } else {
        urls.push('turn:' + host + '?transport=' + transport)
      }
    }
    if (urls.length === 0) urls.push('turn:' + host)
    server.urls = urls
    if (iceServerForm.username) server.username = iceServerForm.username
    if (iceServerForm.credential) server.credential = iceServerForm.credential
  }
  
  if (iceServerEditIndex.value >= 0) {
    iceServersList.value[iceServerEditIndex.value] = server
  } else {
    iceServersList.value.push(server)
  }
  
  iceServerDialogVisible.value = false
}

const addDefaultIceServers = () => {
  iceServersList.value = [
    { urls: ['stun:stun.qq.com:3478'], region: 'cn' },
    { urls: ['stun:stun.l.google.com:19302'], region: 'global' }
  ]
}

// ⭐ iOS 滤镜默认值 — load / save / reset (UI 表单版)
//   把 form 对象一一复制到 reactive(iosFilterForm), 保持响应式绑定
const fillFormFrom = (src) => {
  const def = buildDefaultIosFilterForm()
  for (const key of Object.keys(def)) {
    const target = iosFilterForm[key]
    const fromObj = (src && typeof src === 'object' && src[key]) ? src[key] : def[key]
    for (const f of Object.keys(target)) {
      if (fromObj[f] !== undefined && fromObj[f] !== null) {
        target[f] = fromObj[f]
      } else {
        target[f] = def[key][f]
      }
    }
  }
}

const loadIosFilterDefaults = async () => {
  iosFilterLoading.value = true
  try {
    const res = await getIosFilterDefaults()
    const data = res.data ?? res
    const cfg = data.config ?? data
    let parsed
    try {
      parsed = typeof cfg === 'string' ? JSON.parse(cfg) : cfg
    } catch (e) {
      console.warn('⚠️ iOS 滤镜默认值 JSON 解析失败, 用 fallback:', e)
      parsed = null
    }
    fillFormFrom(parsed)
    console.log('✅ 加载 iOS 滤镜默认值', parsed)
  } catch (e) {
    console.warn('⚠️ 加载 iOS 滤镜默认值失败, 用前端 fallback:', e)
    fillFormFrom(null)
  } finally {
    iosFilterLoading.value = false
  }
}

const saveIosFilterDefaults = async () => {
  // 校验: 下限 < 默认 < 上限, 步进 > 0
  for (const item of iosFilterAdjustables) {
    const v = iosFilterForm[item.key]
    if (v.from >= v.to) {
      ElMessage.error(`${item.label}: 下限 (${v.from}) 必须小于上限 (${v.to})`)
      return
    }
    if (v.default < v.from || v.default > v.to) {
      ElMessage.error(`${item.label}: 默认值 (${v.default}) 必须在下限~上限范围内`)
      return
    }
    if (!v.stepSize || v.stepSize <= 0) {
      ElMessage.error(`${item.label}: 步进必须 > 0`)
      return
    }
  }
  // 序列化成后端期望的 JSON 字符串
  const payload = JSON.stringify(iosFilterForm)
  iosFilterSaving.value = true
  try {
    await setIosFilterDefaults({ config: payload })
    ElMessage.success('iOS 滤镜默认值已保存. PC 端下次打开滤镜面板生效.')
  } catch (e) {
    ElMessage.error('保存失败: ' + (e?.response?.data?.error || e.message))
  } finally {
    iosFilterSaving.value = false
  }
}

const resetIosFilterToFallback = () => {
  fillFormFrom(null)
  ElMessage.info('已恢复出厂默认 (未保存, 点"保存"才会写入)')
}

// ⭐ iOS 三链路 开关/硬件/LUT — load / save
const fillPipelineFrom = (src) => {
  const def = buildDefaultIosPipelineForm()
  const s = (src && typeof src === 'object') ? src : {}
  // switches
  for (const k of Object.keys(def.switches)) {
    iosPipelineForm.switches[k] = (s.switches && typeof s.switches[k] === 'boolean')
      ? s.switches[k] : def.switches[k]
  }
  // hardware (gain / whiteBalance)
  for (const hk of Object.keys(def.hardware)) {
    const t = iosPipelineForm.hardware[hk]
    const fromObj = (s.hardware && s.hardware[hk]) ? s.hardware[hk] : def.hardware[hk]
    for (const f of Object.keys(t)) {
      t[f] = (fromObj[f] !== undefined && fromObj[f] !== null) ? fromObj[f] : def.hardware[hk][f]
    }
  }
  // lut
  iosPipelineForm.lut.lutName = (s.lut && s.lut.lutName) ? s.lut.lutName : def.lut.lutName
}

const loadIosPipeline = async () => {
  iosPipelineLoading.value = true
  try {
    const res = await getIosPipeline()
    const data = res.data ?? res
    const cfg = data.config ?? data
    let parsed
    try {
      parsed = typeof cfg === 'string' ? JSON.parse(cfg) : cfg
    } catch (e) {
      console.warn('⚠️ iOS 三链路配置 JSON 解析失败, 用 fallback:', e)
      parsed = null
    }
    fillPipelineFrom(parsed)
    console.log('✅ 加载 iOS 三链路配置', parsed)
  } catch (e) {
    console.warn('⚠️ 加载 iOS 三链路配置失败, 用前端 fallback:', e)
    fillPipelineFrom(null)
  } finally {
    iosPipelineLoading.value = false
  }
}

const saveIosPipeline = async () => {
  // 校验硬件滑块: 下限 < 上限, 默认值在范围内, 步进 > 0
  for (const hk of Object.keys(iosPipelineForm.hardware)) {
    const v = iosPipelineForm.hardware[hk]
    const label = hk === 'gain' ? '增益' : '白平衡'
    if (v.from >= v.to) { ElMessage.error(`${label}: 下限 (${v.from}) 必须小于上限 (${v.to})`); return }
    if (v.default < v.from || v.default > v.to) { ElMessage.error(`${label}: 默认值 (${v.default}) 必须在下限~上限范围内`); return }
    if (!v.stepSize || v.stepSize <= 0) { ElMessage.error(`${label}: 步进必须 > 0`); return }
  }
  const payload = JSON.stringify(iosPipelineForm)
  iosPipelineSaving.value = true
  try {
    await setIosPipeline({ config: payload })
    ElMessage.success('iOS 三链路配置已保存. iOS 端下次登录/切档生效.')
  } catch (e) {
    ElMessage.error('保存失败: ' + (e?.response?.data?.error || e.message))
  } finally {
    iosPipelineSaving.value = false
  }
}

const resetIosPipelineToFallback = () => {
  fillPipelineFrom(null)
  ElMessage.info('已恢复出厂默认 (未保存, 点"保存"才会写入)')
}

// ========== PC 登录验证码（pc_login_captcha_mode / pc_login_captcha_type） ==========
const pcCaptchaLoading = ref(false)
const pcCaptchaSaving = ref(false)
const pcCaptcha = reactive({ scope: 'off', users: '', type: 'word_click' })

const loadPcCaptcha = async () => {
  pcCaptchaLoading.value = true
  try {
    const res = await getPcCaptcha()
    const mode = (res.mode || 'off').trim()
    if (mode.toLowerCase().startsWith('users:')) {
      pcCaptcha.scope = 'users'
      pcCaptcha.users = mode.substring(6)
    } else {
      pcCaptcha.scope = mode === 'always' ? 'always' : 'off'
      pcCaptcha.users = ''
    }
    pcCaptcha.type = res.type || 'word_click'
  } catch (e) {
    console.error(e)
  } finally {
    pcCaptchaLoading.value = false
  }
}

const savePcCaptcha = async () => {
  let mode = pcCaptcha.scope
  if (mode === 'users') {
    const list = pcCaptcha.users.split(/[,，\s]+/).map(s => s.trim()).filter(Boolean)
    if (!list.length) {
      ElMessage.warning('请填写要验证的账号')
      return
    }
    mode = 'users:' + list.join(',')
  }
  if (mode === 'always') {
    try {
      await ElMessageBox.confirm('开启后所有 PC 登录都要验证码，8.8.1 及更早版本会登不上，确定？', '全部 PC', { type: 'warning' })
    } catch (e) {
      return
    }
  }
  pcCaptchaSaving.value = true
  try {
    await setPcCaptcha({ mode, type: pcCaptcha.type })
    ElMessage.success('已保存，立即生效')
    loadPcCaptcha()
  } catch (e) {
    console.error(e)
  } finally {
    pcCaptchaSaving.value = false
  }
}

onMounted(() => {
  loadPcCaptcha()
  loadSrsConfig()
  loadAllConfigs()
  loadCleanupConfig()
  loadLogRetention()
  loadIosFilterDefaults()
  loadIosPipeline()
})
</script>

<style scoped lang="scss">
.page-container {
  padding: 20px;
}

.page-title {
  margin-bottom: 20px;
}

.config-card {
  .card-header {
    display: flex;
    justify-content: space-between;
    align-items: center;
  }
}

.form-tip {
  color: #909399;
  font-size: 12px;
  margin-left: 12px;
}

/* iOS 滤镜默认值 表格 */
.if-header {
  background: #F5F7FA;
  padding: 8px 0;
  border-radius: 4px;
  margin-bottom: 8px;
}
.if-col-title {
  text-align: center;
  font-size: 12px;
  color: #606266;
  font-weight: 600;
}
.if-row {
  margin-bottom: 8px;
  align-items: center;
  display: flex;
}
.if-row-label {
  font-size: 14px;
  color: #303133;
  font-weight: 600;
  text-align: center;
  padding: 6px 0;
  background: #FFF7E6;
  border-radius: 4px;
}
</style>
