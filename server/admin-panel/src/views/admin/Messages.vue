<template>
  <div class="messages-container">
    <!-- 统计卡片 -->
    <el-row :gutter="20" class="stats-row">
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card">
          <div class="stat-item">
            <div class="stat-value">{{ stats.total || 0 }}</div>
            <div class="stat-label">总留言数</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card pending">
          <div class="stat-item">
            <div class="stat-value">{{ stats.pending || 0 }}</div>
            <div class="stat-label">待回复</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card replied">
          <div class="stat-item">
            <div class="stat-value">{{ stats.replied || 0 }}</div>
            <div class="stat-label">已回复</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card closed">
          <div class="stat-item">
            <div class="stat-value">{{ stats.closed || 0 }}</div>
            <div class="stat-label">已关闭</div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 筛选栏 -->
    <el-card class="filter-card">
      <el-row :gutter="20">
        <el-col :span="6">
          <el-select v-model="filter.status" placeholder="选择状态" clearable @change="loadMessages">
            <el-option label="全部" :value="null" />
            <el-option label="待回复" :value="0" />
            <el-option label="已回复" :value="1" />
            <el-option label="已关闭" :value="2" />
          </el-select>
        </el-col>
        <el-col :span="8">
          <el-input
            v-model="filter.keyword"
            placeholder="搜索用户名/昵称"
            clearable
            @keyup.enter="loadMessages"
          >
            <template #append>
              <el-button @click="loadMessages">
                <el-icon><Search /></el-icon>
              </el-button>
            </template>
          </el-input>
        </el-col>
        <el-col :span="10" style="text-align: right;">
          <el-button type="primary" @click="showConfigDialog">
            <el-icon><Setting /></el-icon>
            字数设置
          </el-button>
          <el-button @click="loadMessages">
            <el-icon><Refresh /></el-icon>
            刷新
          </el-button>
        </el-col>
      </el-row>
    </el-card>

    <!-- 留言列表 -->
    <el-card class="table-card">
      <el-table :data="messages" v-loading="loading" style="width: 100%">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column label="用户" width="150">
          <template #default="{ row }">
            <div>{{ row.nickname || row.username }}</div>
            <div class="sub-text">{{ row.username }}</div>
          </template>
        </el-table-column>
        <el-table-column label="留言内容" min-width="200">
          <template #default="{ row }">
            <el-text class="message-content">{{ row.content }}</el-text>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="getStatusType(row.status)">{{ row.statusName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="回复" min-width="180">
          <template #default="{ row }">
            <!-- §56.11 无限回复：显示最新一条 + 回复总数 -->
            <div v-if="row.replies && row.replies.length > 0">
              <el-text class="reply-content">{{ row.replies[row.replies.length - 1].content }}</el-text>
              <div class="sub-text">
                {{ row.replies[row.replies.length - 1].adminName }} · {{ formatTime(row.replies[row.replies.length - 1].createdAt) }}
                <el-tag v-if="row.replies.length > 1" size="small" type="info" style="margin-left: 4px;">共{{ row.replies.length }}条</el-tag>
              </div>
            </div>
            <div v-else-if="row.replyContent">
              <el-text class="reply-content">{{ row.replyContent }}</el-text>
              <div class="sub-text">{{ row.replyAdminName }} · {{ formatTime(row.replyAt) }}</div>
            </div>
            <span v-else class="no-reply">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="ipAddress" label="IP" width="130" />
        <el-table-column label="时间" width="160">
          <template #default="{ row }">
            {{ formatTime(row.createdAt) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <!-- §56.11 无限回复：已回复的留言也可以继续回复 -->
            <el-button
              v-if="row.status !== 2"
              type="primary"
              size="small"
              @click="openReplyDialog(row)"
            >
              {{ row.replies && row.replies.length > 0 ? '继续回复' : '回复' }}
            </el-button>
            <el-button
              v-if="row.status !== 2"
              type="warning"
              size="small"
              @click="handleClose(row)"
            >
              关闭
            </el-button>
            <el-button
              type="danger"
              size="small"
              @click="handleDelete(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 分页 -->
      <el-pagination
        v-model:current-page="pagination.page"
        v-model:page-size="pagination.size"
        :total="pagination.total"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        @size-change="loadMessages"
        @current-change="loadMessages"
        style="margin-top: 20px; justify-content: flex-end;"
      />
    </el-card>

    <!-- 回复对话框 -->
    <el-dialog v-model="replyDialogVisible" title="回复留言" width="500px">
      <div v-if="currentMessage" class="reply-dialog">
        <div class="original-message">
          <div class="label">用户留言：</div>
          <div class="content">{{ currentMessage.content }}</div>
          <div class="meta">
            {{ currentMessage.nickname || currentMessage.username }} · {{ formatTime(currentMessage.createdAt) }}
          </div>
        </div>
        <!-- §56.11 历史回复（对话流，可无限追加） -->
        <div v-if="currentMessage.replies && currentMessage.replies.length > 0" class="history-replies">
          <div class="label" style="margin-top: 10px;">历史回复（{{ currentMessage.replies.length }} 条）：</div>
          <div v-for="r in currentMessage.replies" :key="r.id" class="history-reply-item">
            <div class="content">{{ r.content }}</div>
            <div class="meta">
              {{ r.adminName }} · {{ formatTime(r.createdAt) }}
              <el-tag size="small" :type="r.readByUser ? 'success' : 'warning'" style="margin-left: 4px;">
                {{ r.readByUser ? '用户已读' : '用户未读' }}
              </el-tag>
            </div>
          </div>
        </div>
        <el-divider />
        <el-form>
          <el-form-item label="回复内容">
            <el-input
              v-model="replyContent"
              type="textarea"
              :rows="4"
              placeholder="请输入回复内容"
              maxlength="500"
              show-word-limit
            />
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <el-button @click="replyDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitReply" :loading="replying">提交回复</el-button>
      </template>
    </el-dialog>

    <!-- 字数设置对话框 -->
    <el-dialog v-model="configDialogVisible" title="留言字数设置" width="400px">
      <el-form>
        <el-form-item label="最大字数">
          <el-input-number
            v-model="configForm.maxLength"
            :min="10"
            :max="1000"
            :step="10"
          />
          <span style="margin-left: 10px; color: #909399;">范围: 10-1000</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="configDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveConfig" :loading="savingConfig">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh, Setting } from '@element-plus/icons-vue'
import {
  getMessages,
  getMessageStats,
  replyMessage,
  closeMessage,
  deleteMessage,
  getMessageConfig,
  setMessageConfig
} from '@/api/admin'

// 数据
const loading = ref(false)
const messages = ref([])
const stats = ref({})
const filter = ref({
  status: null,
  keyword: ''
})
const pagination = ref({
  page: 1,
  size: 20,
  total: 0
})

// 回复对话框
const replyDialogVisible = ref(false)
const currentMessage = ref(null)
const replyContent = ref('')
const replying = ref(false)

// 配置对话框
const configDialogVisible = ref(false)
const configForm = ref({ maxLength: 200 })
const savingConfig = ref(false)

// 加载留言列表
const loadMessages = async () => {
  loading.value = true
  try {
    const params = {
      page: pagination.value.page - 1,
      size: pagination.value.size
    }
    if (filter.value.status !== null) {
      params.status = filter.value.status
    }
    if (filter.value.keyword) {
      params.keyword = filter.value.keyword
    }

    const res = await getMessages(params)
    messages.value = res.content || []
    pagination.value.total = res.totalElements || 0
  } catch (e) {
    ElMessage.error(e.message || '加载失败')
  } finally {
    loading.value = false
  }
}

// 加载统计
const loadStats = async () => {
  try {
    const res = await getMessageStats()
    stats.value = res
  } catch (e) {
    console.error('加载统计失败', e)
  }
}

// 获取状态类型
const getStatusType = (status) => {
  switch (status) {
    case 0: return 'warning'
    case 1: return 'success'
    case 2: return 'info'
    default: return ''
  }
}

// 格式化时间
const formatTime = (time) => {
  if (!time) return '-'
  return new Date(time).toLocaleString('zh-CN')
}

// 打开回复对话框
const openReplyDialog = (row) => {
  currentMessage.value = row
  replyContent.value = ''
  replyDialogVisible.value = true
}

// 提交回复
const submitReply = async () => {
  if (!replyContent.value.trim()) {
    ElMessage.warning('请输入回复内容')
    return
  }

  replying.value = true
  try {
    await replyMessage(currentMessage.value.id, { content: replyContent.value })
    ElMessage.success('回复成功')
    replyDialogVisible.value = false
    loadMessages()
    loadStats()
  } catch (e) {
    ElMessage.error(e.message || '回复失败')
  } finally {
    replying.value = false
  }
}

// 关闭留言
const handleClose = async (row) => {
  try {
    await ElMessageBox.confirm('确定要关闭此留言吗？', '确认', { type: 'warning' })
    await closeMessage(row.id)
    ElMessage.success('已关闭')
    loadMessages()
    loadStats()
  } catch (e) {
    if (e !== 'cancel') {
      ElMessage.error(e.message || '操作失败')
    }
  }
}

// 删除留言
const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm('确定要删除此留言吗？删除后无法恢复', '确认删除', { type: 'error' })
    await deleteMessage(row.id)
    ElMessage.success('已删除')
    loadMessages()
    loadStats()
  } catch (e) {
    if (e !== 'cancel') {
      ElMessage.error(e.message || '删除失败')
    }
  }
}

// 显示配置对话框
const showConfigDialog = async () => {
  try {
    const res = await getMessageConfig()
    configForm.value.maxLength = res.maxLength || 200
    configDialogVisible.value = true
  } catch (e) {
    ElMessage.error('获取配置失败')
  }
}

// 保存配置
const saveConfig = async () => {
  savingConfig.value = true
  try {
    await setMessageConfig({ maxLength: configForm.value.maxLength })
    ElMessage.success('配置已保存')
    configDialogVisible.value = false
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    savingConfig.value = false
  }
}

onMounted(() => {
  loadMessages()
  loadStats()
})
</script>

<style scoped lang="scss">
.messages-container {
  padding: 20px;
}

.stats-row {
  margin-bottom: 20px;
}

.stat-card {
  .stat-item {
    text-align: center;
    padding: 10px 0;
  }
  
  .stat-value {
    font-size: 28px;
    font-weight: bold;
    color: #303133;
  }
  
  .stat-label {
    font-size: 14px;
    color: #909399;
    margin-top: 5px;
  }
  
  &.pending .stat-value {
    color: #e6a23c;
  }
  
  &.replied .stat-value {
    color: #67c23a;
  }
  
  &.closed .stat-value {
    color: #909399;
  }
}

.filter-card {
  margin-bottom: 20px;
}

.table-card {
  .message-content {
    display: -webkit-box;
    -webkit-line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
    line-height: 1.5;
  }
  
  .reply-content {
    display: -webkit-box;
    -webkit-line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
    line-height: 1.5;
    color: #67c23a;
  }
  
  .sub-text {
    font-size: 12px;
    color: #909399;
    margin-top: 4px;
  }
  
  .no-reply {
    color: #c0c4cc;
  }
}

.reply-dialog {
  .original-message {
    background: #f5f7fa;
    padding: 15px;
    border-radius: 8px;
    
    .label {
      font-weight: bold;
      margin-bottom: 8px;
      color: #606266;
    }
    
    .content {
      line-height: 1.6;
      color: #303133;
      margin-bottom: 8px;
    }
    
    .meta {
      font-size: 12px;
      color: #909399;
    }
  }

  // §56.11 历史回复列表（对话流）
  .history-replies {
    max-height: 220px;
    overflow-y: auto;

    .label {
      font-weight: bold;
      margin-bottom: 6px;
      color: #606266;
    }

    .history-reply-item {
      background: #ecf5ff;
      padding: 10px 12px;
      border-radius: 8px;
      margin-bottom: 8px;

      .content {
        line-height: 1.5;
        color: #303133;
        margin-bottom: 4px;
      }

      .meta {
        font-size: 12px;
        color: #909399;
      }
    }
  }
}
</style>
