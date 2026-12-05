<template>
  <div class="login-ad">
    <!-- §59 登录广告：三端（iOS / Android / Android-OTG）登录成功后弹框展示 -->
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>登录广告（iOS / Android / OTG专版 登录后弹框）</span>
          <el-button :loading="loading" size="small" @click="loadConfig">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon title="说明" class="tip-alert">
        <div>· 三端 App 登录成功后拉取此配置：<b>开关打开</b>且内容有更新 → 弹广告框（WebView），底部有「已读，不再提醒」按钮。</div>
        <div>· 点「已读」后该版本不再弹；<b>每次保存都算一个新版本</b>，保存后所有用户下次登录会重新弹一次。</div>
        <div>· 内容支持 HTML：可写链接 <code>&lt;a href="https://..."&gt;文字&lt;/a&gt;</code>（App 内点击会用外部浏览器打开）、图片 <code>&lt;img src="外链URL"&gt;</code>、加粗/换行等。纯文字直接写也可以，换行用 <code>&lt;br&gt;</code>。</div>
        <div>· 开关关闭 = 三端不弹，随时可关。</div>
      </el-alert>

      <el-form label-width="100px" class="config-form" v-loading="loading">
        <el-form-item label="启用广告">
          <el-switch v-model="form.enabled" />
          <span class="form-tip">关闭后三端登录不弹</span>
        </el-form-item>
        <el-form-item label="标题">
          <el-input v-model="form.title" placeholder="弹框标题，如：公告 / 活动通知" style="width: 320px" maxlength="30" show-word-limit />
        </el-form-item>
        <el-form-item label="内容(HTML)">
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="12"
            placeholder='支持 HTML，例如：&#10;&lt;h3&gt;新版本上线啦&lt;/h3&gt;&#10;&lt;p&gt;详情点击 &lt;a href="https://example.com"&gt;这里&lt;/a&gt; 查看&lt;/p&gt;&#10;&lt;img src="https://example.com/banner.png"&gt;'
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="saving" @click="saveConfig">保存（发布新版本）</el-button>
          <el-button @click="openPagePreview">在新窗口预览</el-button>
          <span class="form-tip" v-if="form.version">当前版本：{{ formatVersion(form.version) }}</span>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 实时预览（与三端 WebView 同一份模板样式的近似效果） -->
    <el-card shadow="never" style="margin-top: 16px;">
      <template #header>
        <div class="card-header"><span>实时预览（{{ form.title || '公告' }}）</span></div>
      </template>
      <iframe class="preview-frame" :srcdoc="previewHtml"></iframe>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getLoginAdConfig, setLoginAdConfig } from '@/api/admin'

const loading = ref(false)
const saving = ref(false)

const form = reactive({
  enabled: false,
  title: '公告',
  content: '',
  version: 0
})

// 与后端 /api/config/login-ad/page 模板保持同款基础样式
const previewHtml = computed(() =>
  `<!DOCTYPE html><html><head><meta charset="utf-8">` +
  `<meta name="viewport" content="width=device-width, initial-scale=1">` +
  `<style>body{margin:0;padding:16px;font-family:-apple-system,'PingFang SC','Microsoft YaHei',sans-serif;` +
  `font-size:15px;line-height:1.7;color:#303133;word-wrap:break-word;}` +
  `img{max-width:100%;height:auto;} a{color:#409EFF;word-break:break-all;}</style></head><body>` +
  (form.content || '<p style="color:#909399">（内容为空）</p>') + `</body></html>`
)

const loadConfig = async () => {
  loading.value = true
  try {
    const res = await getLoginAdConfig()
    const cfg = JSON.parse(res.config || '{}')
    form.enabled = cfg.enabled === true
    form.title = cfg.title || '公告'
    form.content = cfg.content || ''
    form.version = cfg.version || 0
  } catch (e) {
    console.error(e)
    ElMessage.error('加载广告配置失败')
  } finally {
    loading.value = false
  }
}

const saveConfig = async () => {
  if (form.enabled && !form.content.trim()) {
    ElMessage.warning('启用广告时内容不能为空')
    return
  }
  saving.value = true
  try {
    // version=保存时间戳：客户端本地记「已读version」，version 变了重新弹
    const version = Date.now()
    await setLoginAdConfig({
      config: JSON.stringify({
        enabled: form.enabled,
        title: form.title || '公告',
        content: form.content,
        version
      })
    })
    form.version = version
    ElMessage.success('保存成功，用户下次登录将看到新广告')
  } catch (e) {
    console.error(e)
    ElMessage.error('保存失败')
  } finally {
    saving.value = false
  }
}

const openPagePreview = () => {
  // 三端 WebView 加载的就是这个地址（注意：预览的是「已保存」的内容，未保存的编辑不生效）
  window.open('/api/config/login-ad/page', '_blank')
}

const formatVersion = (v) => {
  try {
    return new Date(v).toLocaleString('zh-CN', { hour12: false })
  } catch (e) {
    return String(v)
  }
}

onMounted(loadConfig)
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.tip-alert {
  margin-bottom: 18px;
}

.config-form {
  max-width: 860px;
}

.form-tip {
  margin-left: 12px;
  font-size: 12px;
  color: #909399;
}

.preview-frame {
  width: 100%;
  height: 420px;
  border: 1px solid #dcdfe6;
  border-radius: 4px;
  background: #fff;
}
</style>
