<template>
  <div class="pc-codes-page">
    <h2>PC端激活码管理</h2>
    <p class="page-desc">管理PC控制端（Windows）激活码，支持豪华版和至尊版两种等级</p>
    
    <!-- 统计卡片 -->
    <div class="stats-cards">
      <div class="stat-card total">
        <div class="stat-icon">📊</div>
        <div class="stat-info">
          <div class="stat-value">{{ stats.total || 0 }}</div>
          <div class="stat-label">激活码总数</div>
        </div>
      </div>
      <div class="stat-card unused">
        <div class="stat-icon">🎟️</div>
        <div class="stat-info">
          <div class="stat-value">{{ stats.unused || 0 }}</div>
          <div class="stat-label">未使用</div>
        </div>
      </div>
      <div class="stat-card used">
        <div class="stat-icon">✅</div>
        <div class="stat-info">
          <div class="stat-value">{{ stats.used || 0 }}</div>
          <div class="stat-label">已使用</div>
        </div>
      </div>
      <div class="stat-card expired">
        <div class="stat-icon">⏰</div>
        <div class="stat-info">
          <div class="stat-value">{{ stats.expired || 0 }}</div>
          <div class="stat-label">已过期</div>
        </div>
      </div>
    </div>
    
    <el-tabs v-model="activeTab">
      <!-- 激活码列表 -->
      <el-tab-pane label="激活码列表" name="codes">
        <div class="toolbar">
          <el-button type="primary" @click="showGenerateDialog">
            <el-icon><Plus /></el-icon> 生成激活码
          </el-button>
          
          <div class="filters">
            <el-select v-model="filter.level" placeholder="等级" clearable style="width: 120px">
              <el-option label="豪华版" :value="1" />
              <el-option label="至尊版" :value="2" />
            </el-select>
            <el-select v-model="filter.status" placeholder="状态" clearable style="width: 120px">
              <el-option label="未使用" :value="0" />
              <el-option label="已使用" :value="1" />
              <el-option label="已过期" :value="2" />
            </el-select>
            <el-input v-model="filter.keyword" placeholder="搜索激活码" clearable style="width: 200px" />
            <el-button type="primary" @click="loadCodes">搜索</el-button>
          </div>
        </div>
        
        <el-table :data="codes" v-loading="loading" stripe>
          <el-table-column prop="code" label="激活码" width="200">
            <template #default="{row}">
              <span class="code-text">{{ row.code }}</span>
              <el-button link size="small" @click="copyCode(row.code)">
                <el-icon><CopyDocument /></el-icon>
              </el-button>
            </template>
          </el-table-column>
          <el-table-column prop="level" label="等级" width="100">
            <template #default="{row}">
              <el-tag :type="row.level === 2 ? 'danger' : 'warning'">
                {{ row.level === 2 ? '至尊版' : '豪华版' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="durationMonths" label="时长" width="80">
            <template #default="{row}">{{ row.durationMonths }}个月</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="100">
            <template #default="{row}">
              <el-tag :type="getStatusType(row.status)">{{ getStatusName(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="agentUsername" label="生成者" width="120" />
          <el-table-column prop="usedByUsername" label="使用者" width="120">
            <template #default="{row}">
              {{ row.usedByUsername || '-' }}
            </template>
          </el-table-column>
          <el-table-column prop="usedAt" label="使用时间" width="160">
            <template #default="{row}">
              {{ row.usedAt ? formatDate(row.usedAt) : '-' }}
            </template>
          </el-table-column>
          <el-table-column prop="expireAt" label="过期时间" width="160">
            <template #default="{row}">{{ formatDate(row.expireAt) }}</template>
          </el-table-column>
          <el-table-column prop="createdAt" label="创建时间" width="160">
            <template #default="{row}">{{ formatDate(row.createdAt) }}</template>
          </el-table-column>
        </el-table>
        
        <el-pagination
          v-model:current-page="pagination.page"
          v-model:page-size="pagination.size"
          :total="pagination.total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          @size-change="loadCodes"
          @current-change="loadCodes"
        />
      </el-tab-pane>
      
      <!-- 激活日志 -->
      <el-tab-pane label="激活日志" name="logs">
        <el-table :data="logs" v-loading="loadingLogs" stripe>
          <el-table-column prop="username" label="用户名" width="150" />
          <el-table-column prop="code" label="激活码" width="200">
            <template #default="{row}">{{ row.code || '(管理员修改)' }}</template>
          </el-table-column>
          <el-table-column prop="operationType" label="操作类型" width="100">
            <template #default="{row}">
              <el-tag :type="getOpType(row.operationType)">{{ getOpTypeName(row.operationType) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="等级变更" width="160">
            <template #default="{row}">
              {{ getLevelName(row.oldLevel) }} → {{ getLevelName(row.newLevel) }}
            </template>
          </el-table-column>
          <el-table-column prop="durationMonths" label="时长" width="80">
            <template #default="{row}">{{ row.durationMonths ? row.durationMonths + '月' : '-' }}</template>
          </el-table-column>
          <el-table-column prop="newExpireAt" label="到期时间" width="160">
            <template #default="{row}">{{ row.newExpireAt ? formatDate(row.newExpireAt) : '-' }}</template>
          </el-table-column>
          <el-table-column prop="agentUsername" label="代理" width="120">
            <template #default="{row}">{{ row.agentUsername || '-' }}</template>
          </el-table-column>
          <el-table-column prop="operator" label="操作人" width="210">
            <template #default="{row}">{{ row.subOperator || row.operator || row.agentUsername || '-' }}</template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="150">
            <template #default="{row}">{{ row.remark || '-' }}</template>
          </el-table-column>
          <el-table-column prop="createdAt" label="操作时间" width="160">
            <template #default="{row}">{{ formatDate(row.createdAt) }}</template>
          </el-table-column>
        </el-table>
        
        <el-pagination
          v-model:current-page="logPagination.page"
          v-model:page-size="logPagination.size"
          :total="logPagination.total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          @size-change="loadLogs"
          @current-change="loadLogs"
        />
      </el-tab-pane>
      
      <!-- PC账号管理（账号级：等级随账号走，同一账号任意设备登录都享受该等级） -->
      <el-tab-pane label="PC账号管理" name="users">
        <div class="toolbar">
          <div class="filters">
            <el-input v-model="userFilter.keyword" placeholder="搜索账号/昵称" clearable style="width: 220px" />
            <el-select v-model="userFilter.level" placeholder="等级筛选" clearable style="width: 120px">
              <el-option label="豪华版" :value="1" />
              <el-option label="至尊版" :value="2" />
            </el-select>
            <el-button type="primary" @click="loadPcUsers">搜索</el-button>
          </div>
        </div>
        
        <el-table :data="pcUsers" v-loading="loadingUsers" stripe>
          <el-table-column prop="username" label="账号" min-width="140">
            <template #default="{row}">
              <span class="code-text">{{ row.username }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="nickname" label="昵称" min-width="120">
            <template #default="{row}">{{ row.nickname || '-' }}</template>
          </el-table-column>
          <el-table-column label="等级" width="100">
            <template #default="{row}">
              <el-tag :type="row.pcActivationLevel === 2 ? 'danger' : 'warning'">
                {{ row.pcActivationLevelName || '豪华版' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="至尊版状态" width="120">
            <template #default="{row}">
              <template v-if="row.pcActivationLevel === 2">
                <el-tag :type="row.supremeValid ? 'success' : 'danger'" size="small">
                  {{ row.supremeValid ? '有效' : '已过期' }}
                </el-tag>
              </template>
              <span v-else style="color: #999">-</span>
            </template>
          </el-table-column>
          <el-table-column prop="pcActivationTime" label="激活时间" width="160">
            <template #default="{row}">{{ row.pcActivationTime ? formatDate(row.pcActivationTime) : '-' }}</template>
          </el-table-column>
          <el-table-column prop="pcActivationExpireAt" label="至尊版到期" width="160">
            <template #default="{row}">
              <span :class="{ 'expired-text': row.pcActivationLevel === 2 && !row.supremeValid }">
                {{ row.pcActivationExpireAt ? formatDate(row.pcActivationExpireAt) : '-' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="200" fixed="right">
            <template #default="{row}">
              <el-button size="small" type="primary" @click="showUserLevelDialog(row)">
                改等级
              </el-button>
              <el-button size="small" type="warning" @click="showUserExpireDialog(row)">
                改到期
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        
        <el-pagination
          v-model:current-page="userPagination.page"
          v-model:page-size="userPagination.size"
          :total="userPagination.total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          @size-change="loadPcUsers"
          @current-change="loadPcUsers"
        />
      </el-tab-pane>
    </el-tabs>
    
    <!-- 生成激活码对话框 -->
    <el-dialog v-model="generateDialog.visible" title="生成PC端激活码" width="500px">
      <el-form :model="generateDialog.form" label-width="100px">
        <el-form-item label="等级">
          <el-radio-group v-model="generateDialog.form.level">
            <el-radio :value="1">豪华版（默认{{ config.luxuryDefaultMonths }}个月）</el-radio>
            <el-radio :value="2">至尊版（默认{{ config.supremeDefaultMonths }}个月）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="数量">
          <el-input-number v-model="generateDialog.form.count" :min="1" :max="100" />
        </el-form-item>
        <el-form-item label="自定义时长">
          <el-input-number v-model="generateDialog.form.durationMonths" :min="1" :max="120" placeholder="使用默认值" />
          <span class="form-tip">月（留空使用默认值）</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="generateDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="doGenerateCodes" :loading="generateDialog.loading">生成</el-button>
      </template>
    </el-dialog>
    
    <!-- 生成结果对话框 -->
    <el-dialog v-model="resultDialog.visible" title="生成结果" width="600px">
      <div class="result-info">
        <p>成功生成 <strong>{{ resultDialog.codes.length }}</strong> 个激活码</p>
      </div>
      <el-table :data="resultDialog.codes" max-height="400">
        <el-table-column prop="code" label="激活码" width="200">
          <template #default="{row}">
            <span class="code-text">{{ row.code }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="levelName" label="等级" width="100" />
        <el-table-column prop="durationMonths" label="时长" width="100">
          <template #default="{row}">{{ row.durationMonths }}个月</template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="copyAllCodes">复制全部激活码</el-button>
        <el-button type="primary" @click="resultDialog.visible = false">确定</el-button>
      </template>
    </el-dialog>
    
    <!-- 修改账号等级对话框 -->
    <el-dialog v-model="userLevelDialog.visible" title="修改PC账号等级" width="500px">
      <el-form :model="userLevelDialog.form" label-width="100px">
        <el-form-item label="账号">
          <el-input :model-value="userLevelDialog.user?.username" disabled />
        </el-form-item>
        <el-form-item label="当前等级">
          <el-tag :type="userLevelDialog.user?.pcActivationLevel === 2 ? 'danger' : 'warning'">
            {{ userLevelDialog.user?.pcActivationLevelName || '豪华版' }}
          </el-tag>
          <el-tag v-if="userLevelDialog.user?.pcActivationLevel === 2 && !userLevelDialog.user?.supremeValid" 
                  type="danger" size="small" style="margin-left: 5px">已过期</el-tag>
        </el-form-item>
        <el-form-item label="新等级">
          <el-radio-group v-model="userLevelDialog.form.level">
            <el-radio :value="1">豪华版（永久有效）</el-radio>
            <el-radio :value="2">至尊版（有到期时间）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="时长" v-if="userLevelDialog.form.level === 2">
          <el-input-number v-model="userLevelDialog.form.durationMonths" :min="1" :max="120" />
          <span class="form-tip">个月（在当前到期时间上延长）</span>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="userLevelDialog.form.remark" placeholder="可选" />
        </el-form-item>
        <el-alert type="info" :closable="false" style="margin-top: 10px">
          PC端等级按账号管理，同一账号在任意设备登录都享受该等级
        </el-alert>
      </el-form>
      <template #footer>
        <el-button @click="userLevelDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="doChangeUserLevel" :loading="userLevelDialog.loading">确定</el-button>
      </template>
    </el-dialog>
    
    <!-- 修改账号到期时间对话框 -->
    <el-dialog v-model="userExpireDialog.visible" title="修改PC账号到期时间" width="500px">
      <el-form :model="userExpireDialog.form" label-width="100px">
        <el-form-item label="账号">
          <el-input :model-value="userExpireDialog.user?.username" disabled />
        </el-form-item>
        <el-form-item label="当前等级">
          <el-tag :type="userExpireDialog.user?.pcActivationLevel === 2 ? 'danger' : 'warning'">
            {{ userExpireDialog.user?.pcActivationLevelName || '豪华版' }}
          </el-tag>
        </el-form-item>
        <el-form-item label="当前到期">
          <span :class="{ 'expired-text': userExpireDialog.user?.pcActivationLevel === 2 && !userExpireDialog.user?.supremeValid }">
            {{ userExpireDialog.user?.pcActivationExpireAt ? formatDate(userExpireDialog.user.pcActivationExpireAt) : '无' }}
          </span>
        </el-form-item>
        <el-form-item label="新到期时间">
          <el-date-picker
            v-model="userExpireDialog.form.expireAt"
            type="datetime"
            placeholder="选择日期时间"
            format="YYYY-MM-DD HH:mm:ss"
            value-format="YYYY-MM-DDTHH:mm:ss"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="userExpireDialog.form.remark" placeholder="可选" />
        </el-form-item>
        <el-alert type="info" :closable="false" style="margin-top: 10px">
          修改到期时间会自动将账号等级设为至尊版
        </el-alert>
      </el-form>
      <template #footer>
        <el-button @click="userExpireDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="doChangeUserExpire" :loading="userExpireDialog.loading">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, CopyDocument } from '@element-plus/icons-vue'
import {
  getPcCodeConfig,
  getPcCodeStats,
  generatePcCodes,
  getPcCodes,
  getPcCodeLogs,
  changePcUserLevel,
  changePcUserExpire,
  getPcUsers
} from '@/api/admin'

// 配置
const config = ref({
  luxuryDefaultMonths: 12,
  supremeDefaultMonths: 12,
  codeExpireDays: 30
})

// 统计
const stats = ref({})

// Tab
const activeTab = ref('codes')

// 激活码列表
const codes = ref([])
const loading = ref(false)
const filter = reactive({
  level: null,
  status: null,
  keyword: ''
})
const pagination = reactive({
  page: 1,
  size: 20,
  total: 0
})

// 日志
const logs = ref([])
const loadingLogs = ref(false)
const logPagination = reactive({
  page: 1,
  size: 20,
  total: 0
})

// PC账号列表
const pcUsers = ref([])
const loadingUsers = ref(false)
const userFilter = reactive({
  keyword: '',
  level: null
})
const userPagination = reactive({
  page: 1,
  size: 20,
  total: 0
})

// 生成对话框
const generateDialog = reactive({
  visible: false,
  loading: false,
  form: {
    level: 1,
    count: 10,
    durationMonths: null
  }
})

// 结果对话框
const resultDialog = reactive({
  visible: false,
  codes: []
})

// 修改账号等级对话框
const userLevelDialog = reactive({
  visible: false,
  loading: false,
  user: null,
  form: {
    level: 2,
    durationMonths: 12,
    remark: ''
  }
})

// 修改账号到期对话框
const userExpireDialog = reactive({
  visible: false,
  loading: false,
  user: null,
  form: {
    expireAt: null,
    remark: ''
  }
})

// 加载配置
const loadConfig = async () => {
  try {
    const res = await getPcCodeConfig()
    config.value = res
  } catch (e) {
    console.error(e)
  }
}

// 加载统计
const loadStats = async () => {
  try {
    const res = await getPcCodeStats()
    stats.value = res
  } catch (e) {
    console.error(e)
  }
}

// 加载激活码
const loadCodes = async () => {
  loading.value = true
  try {
    const params = {
      page: pagination.page - 1,
      size: pagination.size,
      level: filter.level,
      status: filter.status,
      keyword: filter.keyword || undefined
    }
    const res = await getPcCodes(params)
    codes.value = res.content || []
    pagination.total = res.totalElements || 0
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '加载失败')
  } finally {
    loading.value = false
  }
}

// 加载日志
const loadLogs = async () => {
  loadingLogs.value = true
  try {
    const params = {
      page: logPagination.page - 1,
      size: logPagination.size
    }
    const res = await getPcCodeLogs(params)
    logs.value = res.content || []
    logPagination.total = res.totalElements || 0
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '加载失败')
  } finally {
    loadingLogs.value = false
  }
}

// 加载PC账号列表
const loadPcUsers = async () => {
  loadingUsers.value = true
  try {
    const params = {
      page: userPagination.page - 1,
      size: userPagination.size,
      keyword: userFilter.keyword || undefined,
      level: userFilter.level || undefined
    }
    const res = await getPcUsers(params)
    pcUsers.value = res.content || []
    userPagination.total = res.totalElements || 0
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '加载失败')
  } finally {
    loadingUsers.value = false
  }
}

// 显示生成对话框
const showGenerateDialog = () => {
  generateDialog.form = {
    level: 1,
    count: 10,
    durationMonths: null
  }
  generateDialog.visible = true
}

// 生成激活码
const doGenerateCodes = async () => {
  generateDialog.loading = true
  try {
    const res = await generatePcCodes(generateDialog.form)
    resultDialog.codes = res.codes || []
    resultDialog.visible = true
    generateDialog.visible = false
    loadStats()
    loadCodes()
    ElMessage.success(`成功生成 ${res.count} 个激活码`)
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '生成失败')
  } finally {
    generateDialog.loading = false
  }
}

// 复制激活码
const copyCode = (code) => {
  navigator.clipboard.writeText(code)
  ElMessage.success('已复制')
}

// 复制所有激活码
const copyAllCodes = () => {
  const text = resultDialog.codes.map(c => c.code).join('\n')
  navigator.clipboard.writeText(text)
  ElMessage.success('已复制全部激活码')
}

// 显示修改账号等级对话框
const showUserLevelDialog = (user) => {
  userLevelDialog.user = user
  userLevelDialog.form = {
    level: user.pcActivationLevel || 2,
    durationMonths: config.value.supremeDefaultMonths || 12,   // §104.10 由系统配置决定
    remark: ''
  }
  userLevelDialog.visible = true
  loadConfig()   // 顺手刷新一次默认值（总后台刚改过也能拿到）
}

// 修改账号等级
const doChangeUserLevel = async () => {
  userLevelDialog.loading = true
  try {
    await changePcUserLevel({
      userId: userLevelDialog.user.id,
      level: userLevelDialog.form.level,
      durationMonths: userLevelDialog.form.level === 2 ? userLevelDialog.form.durationMonths : undefined,
      remark: userLevelDialog.form.remark || undefined
    })
    ElMessage.success('账号等级修改成功')
    userLevelDialog.visible = false
    loadPcUsers()
    loadLogs()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '修改失败')
  } finally {
    userLevelDialog.loading = false
  }
}

// 显示修改账号到期对话框
const showUserExpireDialog = (user) => {
  userExpireDialog.user = user
  userExpireDialog.form = {
    expireAt: user.pcActivationExpireAt || null,
    remark: ''
  }
  userExpireDialog.visible = true
}

// 修改账号到期时间
const doChangeUserExpire = async () => {
  if (!userExpireDialog.form.expireAt) {
    ElMessage.warning('请选择到期时间')
    return
  }
  userExpireDialog.loading = true
  try {
    await changePcUserExpire({
      userId: userExpireDialog.user.id,
      expireAt: userExpireDialog.form.expireAt,
      remark: userExpireDialog.form.remark || undefined
    })
    ElMessage.success('账号到期时间修改成功')
    userExpireDialog.visible = false
    loadPcUsers()
    loadLogs()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '修改失败')
  } finally {
    userExpireDialog.loading = false
  }
}

// 辅助函数
const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  const date = new Date(dateStr)
  return date.toLocaleString('zh-CN')
}

const getStatusType = (status) => {
  switch (status) {
    case 0: return 'info'
    case 1: return 'success'
    case 2: return 'danger'
    default: return 'info'
  }
}

const getStatusName = (status) => {
  switch (status) {
    case 0: return '未使用'
    case 1: return '已使用'
    case 2: return '已过期'
    default: return '未知'
  }
}

const getOpType = (type) => {
  switch (type) {
    case 1: return 'success'
    case 2: return 'warning'
    case 3: return 'primary'
    default: return 'info'
  }
}

const getOpTypeName = (type) => {
  switch (type) {
    case 1: return '激活'
    case 2: return '续期'
    case 3: return '管理员修改'
    case 4: return '系统降级'
    default: return '未知'
  }
}

const getLevelName = (level) => {
  // PC端没有试用，最低是豪华版
  if (level === null || level === undefined) return '豪华版'
  switch (level) {
    case 1: return '豪华版'
    case 2: return '至尊版'
    default: return '豪华版'
  }
}

// (设备级管理不再需要用户级辅助函数)

// Tab切换时加载数据
watch(activeTab, (val) => {
  if (val === 'codes') {
    loadCodes()
  } else if (val === 'logs') {
    loadLogs()
  } else if (val === 'users') {
    loadPcUsers()
  }
})

onMounted(() => {
  loadConfig()
  loadStats()
  loadCodes()
})
</script>

<style scoped>
.pc-codes-page {
  padding: 20px;
}

.page-desc {
  color: #666;
  margin-bottom: 20px;
}

.stats-cards {
  display: flex;
  gap: 20px;
  margin-bottom: 20px;
}

.stat-card {
  flex: 1;
  background: #fff;
  border-radius: 8px;
  padding: 20px;
  display: flex;
  align-items: center;
  box-shadow: 0 2px 8px rgba(0,0,0,0.1);
}

.stat-card .stat-icon {
  font-size: 36px;
  margin-right: 16px;
}

.stat-card .stat-value {
  font-size: 28px;
  font-weight: bold;
}

.stat-card .stat-label {
  font-size: 14px;
  color: #666;
}

.stat-card.total { border-left: 4px solid #409eff; }
.stat-card.unused { border-left: 4px solid #67c23a; }
.stat-card.used { border-left: 4px solid #e6a23c; }
.stat-card.expired { border-left: 4px solid #f56c6c; }

.toolbar {
  display: flex;
  justify-content: space-between;
  margin-bottom: 16px;
}

.filters {
  display: flex;
  gap: 10px;
}

.code-text {
  font-family: monospace;
  font-size: 13px;
}

.result-info {
  margin-bottom: 16px;
}

.form-tip {
  margin-left: 10px;
  color: #999;
}

.el-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}

.expired-text {
  color: #f56c6c;
}
</style>
