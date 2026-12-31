<template>
  <div class="pc-codes-page">
    <h2>PC端激活码管理</h2>
    <p class="page-desc">管理PC控制端（Windows）激活码，支持豪华版和至尊版两种等级</p>
    
    <!-- 统计卡片（§58 子代理隐藏「总数/已使用」两卡=累计/已用口径） -->
    <div class="stats-cards">
      <div class="stat-card total" v-if="false">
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
      <div class="stat-card used" v-if="false">
        <div class="stat-icon">✅</div>
        <div class="stat-info">
          <div class="stat-value">{{ stats.used || 0 }}</div>
          <div class="stat-label">已使用</div>
        </div>
      </div>
      <div class="stat-card luxury">
        <div class="stat-icon">⭐</div>
        <div class="stat-info">
          <div class="stat-value">{{ stats.luxuryUnused || 0 }}</div>
          <div class="stat-label">豪华版未用</div>
        </div>
      </div>
      <div class="stat-card supreme">
        <div class="stat-icon">👑</div>
        <div class="stat-info">
          <div class="stat-value">{{ stats.supremeUnused || 0 }}</div>
          <div class="stat-label">至尊版未用</div>
        </div>
      </div>
    </div>
    
    <el-tabs v-model="activeTab">
      <!-- 激活码列表（§58 子代理不显示） -->
      <el-tab-pane label="激活码列表" name="codes" v-if="false">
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
            <el-input v-model="filter.keyword" placeholder="搜索激活码/昵称/账号" clearable style="width: 240px" />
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
      
      <!-- PC用户升级（通过昵称搜索，内部按设备管理） -->
      <el-tab-pane label="PC用户升级" name="upgrade">
        <div class="upgrade-section">
          <div class="quota-info">
            <el-alert type="info" :closable="false">
              <template #title>
                PC至尊版配额剩余：<strong>{{ pcQuota.quotaPcSupreme || 0 }}</strong> 个
                &nbsp;&nbsp;PC原画质配额剩余：<strong>{{ pcQuota.quotaPcOriginal || 0 }}</strong> 个
                <template v-if="false">（累计：{{ pcQuota.totalPcSupreme || 0 }}，已用：{{ pcQuota.usedPcSupreme || 0 }}）</template>
              </template>
            </el-alert>
          </div>
          
          <!-- 没写关键词 = 自己开通 / 操作过的；写了 = 昵称 / 账号搜全网，设备号有全网权限才搜全网，备注只在名下搜 -->
          <SearchBar
            style="margin-top: 16px"
            :no-owner-remark="true" :fields="['keyword', 'keywordField', 'level', 'status', 'banned', 'sub', 'time']"
            keyword-placeholder="昵称 / 账号 / 设备号 / 备注"
            :levels="PC_LEVELS"
            :statuses="PC_STATUSES"
            :time-fields="PC_TIME_FIELDS"
            @search="handlePcSearch"
          />
          
          <el-table :data="searchResults" v-loading="searchingDevice" stripe>
            <el-table-column prop="nickname" label="昵称" min-width="150">
              <template #default="{row}">
                {{ row.nickname || '-' }}
                <el-tag v-if="row.banned" type="danger" size="small">已封禁</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="备注" width="150" show-overflow-tooltip>
              <template #default="{row}">{{ row.remark || '-' }}</template>
            </el-table-column>
            <el-table-column label="开通时间" width="150">
              <template #default="{row}">{{ formatTime(row.activationTime) }}</template>
            </el-table-column>
            <el-table-column label="当前等级" width="100">
              <template #default="{row}">
                <el-tag :type="row.activationLevel === 2 ? 'danger' : 'warning'">
                  {{ row.activationLevelName || '豪华版' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="至尊版到期" width="160">
              <template #default="{row}">
                {{ row.activationExpireAt ? formatDate(row.activationExpireAt) : '-' }}
              </template>
            </el-table-column>
            <el-table-column label="至尊版状态" width="120">
              <template #default="{row}">
                <template v-if="row.activationLevel === 2">
                  <el-tag :type="row.supremeValid ? 'success' : 'danger'" size="small">
                    {{ row.supremeValid ? '有效' : '已过期' }}
                  </el-tag>
                </template>
                <span v-else style="color: #999">-</span>
              </template>
            </el-table-column>
            <el-table-column label="PC原画质" width="170">
              <template #default="{row}">
                <template v-if="row.pcOriginalActive">
                  <el-tag type="success" size="small">已开通</el-tag>
                  <span style="margin-left: 6px; color: #666; font-size: 12px">{{ formatDate(row.pcOriginalExpireAt) }}</span>
                </template>
                <span v-else style="color: #999">未开通</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" :width="pcOpsColWidth" fixed="right">
              <template #default="{row}">
                <el-button 
                  type="danger" 
                  size="small" 
                  @click="showUpgradeDialog(row)"
                  :disabled="row.activationLevel === 2 && row.supremeValid"
                >
                  升级至尊版
                </el-button>
                <el-button type="success" size="small" @click="doOpenPcOriginal(row)">
                  {{ row.pcOriginalActive ? '续期原画质' : '开通原画质' }}
                </el-button>
                <!-- §59d 改PC等级 / 延长到期（总后台在客户管理→权限里开通后才显示） -->
                <el-button 
                  v-if="userStore.canChangePcLevel"
                  type="primary" 
                  size="small" 
                  @click="showChangePcLevelDialog(row)"
                >
                  改等级
                </el-button>
                <el-button 
                  v-if="userStore.canChangePcExpire"
                  type="warning" 
                  size="small" 
                  @click="showChangePcExpireDialog(row)"
                >
                  延长到期
                </el-button>
                <!-- 应对泄露的 PC 账号：改登录名 / 昵称（总后台客户管理→权限「修改PC账号」开了才显示） -->
                <el-button
                  v-if="userStore.hasPerm('permPcRename')"
                  size="small"
                  @click="pcRenameRef.open({ id: row.userId, nickname: row.nickname })"
                >
                  修改账号
                </el-button>
                <!-- 总后台客户管理→权限「查看PC密码」：无 / 名下 / 全网，每行能不能看由后端定 -->
                <el-button v-if="row.canViewPassword" size="small" @click="showPcPassword(row)">密码</el-button>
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
        </div>
      </el-tab-pane>
      
      <!-- 激活日志 -->
      <el-tab-pane label="激活日志" name="logs">
        <SearchBar
          :no-owner-remark="true" :fields="['keyword', 'keywordField', 'level', 'type', 'banned', 'sub', 'time']"
          :levels="PC_LEVELS"
          :types="PC_OP_TYPES"
          type-label="操作类型"
          @search="handleLogSearch"
        />
        <el-table :data="logs" v-loading="loadingLogs" stripe class="clickable-table" @row-click="row => detail = pcLogItems(row)">
          <el-table-column prop="nickname" label="昵称" width="150" />
          <el-table-column label="备注" width="150" show-overflow-tooltip>
            <template #default="{row}">{{ row.memberRemark || '-' }}</template>
          </el-table-column>
          <el-table-column prop="code" label="激活码" width="200">
            <template #default="{row}">{{ row.code || '-' }}</template>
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
          <el-table-column label="子帐户操作" width="210" show-overflow-tooltip>
            <template #default="{ row }">{{ row.subOperator || '-' }}</template>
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
    </el-tabs>
    
    <DetailDialog title="PC 日志详情" :items="detail" @close="detail = null" />
    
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
    
    <!-- 升级至尊版对话框 -->
    <el-dialog v-model="upgradeDialog.visible" title="升级PC用户至至尊版" width="500px">
      <el-form :model="upgradeDialog.form" label-width="100px">
        <el-form-item label="用户昵称">
          <el-input :model-value="upgradeDialog.device?.nickname" disabled />
        </el-form-item>
        <el-form-item label="当前等级">
          <el-tag :type="upgradeDialog.device?.activationLevel === 2 ? 'danger' : 'warning'">
            {{ upgradeDialog.device?.activationLevelName || '豪华版' }}
          </el-tag>
        </el-form-item>
        <el-form-item label="升级至">
          <el-tag type="danger">至尊版</el-tag>
        </el-form-item>
        <el-form-item label="时长">
          <el-input-number v-model="upgradeDialog.form.durationMonths" :min="1" :max="120" />
          <span class="form-tip">个月（留空使用默认值）</span>
        </el-form-item>
      </el-form>
      <div style="color: #e6a23c; margin-top: 10px; font-size: 13px">
        ⚠️ 此操作将消耗1个PC至尊版配额（当前剩余：{{ pcQuota.quotaPcSupreme || 0 }}）
      </div>
      <template #footer>
        <el-button @click="upgradeDialog.visible = false">取消</el-button>
        <el-button type="danger" @click="doUpgradePcDevice" :loading="upgradeDialog.loading">确认升级</el-button>
      </template>
    </el-dialog>
    
    <!-- §59d 改PC等级对话框（不消耗配额，走总后台同一套逻辑；受「PC端等级修改」权限控制） -->
    <PcRenameDialog ref="pcRenameRef" :submit-fn="renamePcAccount" @done="loadPcUsers" />

    <el-dialog v-model="changePcLevelDialog.visible" title="修改PC账号等级" width="480px">
      <el-form :model="changePcLevelDialog.form" label-width="100px">
        <el-form-item label="用户昵称">
          <el-input :model-value="changePcLevelDialog.device?.nickname" disabled />
        </el-form-item>
        <el-form-item label="当前等级">
          <el-tag :type="changePcLevelDialog.device?.activationLevel === 2 ? 'danger' : 'warning'">
            {{ changePcLevelDialog.device?.activationLevelName || '未激活' }}
          </el-tag>
        </el-form-item>
        <el-form-item label="新等级">
          <el-select v-model="changePcLevelDialog.form.level" style="width: 100%">
            <el-option :value="1" label="豪华版" />
            <el-option :value="2" label="至尊版" />
          </el-select>
        </el-form-item>
        <el-form-item label="时长(月)">
          <el-input-number v-model="changePcLevelDialog.form.durationMonths" :min="1" :max="120" style="width: 100%" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="changePcLevelDialog.form.remark" placeholder="可选" />
        </el-form-item>
      </el-form>
      <el-alert type="info" :closable="false">
        不消耗配额。当前等级未过期时在原到期时间上叠加时长，已过期/未激活则从现在起算
      </el-alert>
      <template #footer>
        <el-button @click="changePcLevelDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="doChangePcLevel" :loading="changePcLevelDialog.loading">确认修改</el-button>
      </template>
    </el-dialog>
    
    <!-- §59d 延长到期对话框（直接改PC账号到期时间；受「延长等级时间」权限控制） -->
    <el-dialog v-model="changePcExpireDialog.visible" title="延长PC等级时间" width="480px">
      <el-form :model="changePcExpireDialog.form" label-width="100px">
        <el-form-item label="用户昵称">
          <el-input :model-value="changePcExpireDialog.device?.nickname" disabled />
        </el-form-item>
        <el-form-item label="当前到期">
          <span>{{ changePcExpireDialog.device?.activationExpireAt ? formatDate(changePcExpireDialog.device.activationExpireAt) : '未激活/无到期时间' }}</span>
        </el-form-item>
        <el-form-item label="新到期时间">
          <el-date-picker
            v-model="changePcExpireDialog.form.expireAt"
            type="datetime"
            placeholder="选择新的到期时间"
            value-format="YYYY-MM-DDTHH:mm:ss"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="changePcExpireDialog.form.remark" placeholder="可选" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="changePcExpireDialog.visible = false">取消</el-button>
        <el-button type="warning" @click="doChangePcExpire" :loading="changePcExpireDialog.loading">确认修改</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, CopyDocument } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  getPcCodeConfig,
  getPcCodeStats,
  generatePcCodes,
  getPcCodes,
  getPcCodeLogs,
  getPcUsers,
  upgradePcUser,
  openPcOriginal,
  getPcQuota,
  changePcUserLevel,
  changePcUserExpire,
  renamePcAccount
} from '@/api/agent'
import PcRenameDialog from '@/components/PcRenameDialog.vue'
import SearchBar from '@/components/SearchBar.vue'
import DetailDialog from '@/components/DetailDialog.vue'
import { formatTime } from '@/utils/search'
import { pcLogItems } from '@/utils/logDetail'

// 搜索条件的选项
const PC_LEVELS = [{ value: 1, label: '豪华版' }, { value: 2, label: '至尊版' }]
const PC_STATUSES = [{ value: 'valid', label: '有效期内' }, { value: 'expired', label: '已过期' }, { value: 'original', label: '已开原画质' }]
const PC_TIME_FIELDS = [{ value: 'activated', label: '开通时间' }, { value: 'expire', label: '到期时间' }, { value: 'created', label: '注册时间' }, { value: 'login', label: '最近登录' }]
const PC_OP_TYPES = [{ value: 1, label: '激活' }, { value: 2, label: '续期' }, { value: 3, label: '管理员修改' }, { value: 4, label: '系统降级' }]

// 配置
const config = ref({
  luxuryDefaultMonths: 12,
  supremeDefaultMonths: 12,
  codeExpireDays: 30
})

// 统计
const stats = ref({})

// §58/§94：激活码列表 tab 恒隐藏（与代理管理权限解绑），默认落到「PC用户升级」
const userStore = useUserStore()

// Tab
const activeTab = ref('upgrade')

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
const detail = ref(null)       // 点开的那条日志
let logSearch = {}
const logPagination = reactive({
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

// ==================== PC设备升级相关 ====================
let pcSearch = {}              // 当前生效的搜索条件
const userPagination = reactive({ page: 1, size: 20, total: 0 })
const searchResults = ref([])
const searchingDevice = ref(false)

// PC至尊版配额
const pcQuota = reactive({
  quotaPcSupreme: 0,
  totalPcSupreme: 0,
  usedPcSupreme: 0,
  quotaPcOriginal: 0
})

// 升级对话框
const upgradeDialog = reactive({
  visible: false,
  loading: false,
  device: null,
  form: {
    durationMonths: null
  }
})

// §59d 操作列宽度：按已开通的权限动态加宽
const pcOpsColWidth = computed(() =>
  250 + (userStore.canChangePcLevel ? 76 : 0) + (userStore.canChangePcExpire ? 90 : 0)
  + (userStore.hasPerm('permPcRename') ? 90 : 0) + (userStore.hasPerm('permPcPassword') ? 64 : 0))

const pcRenameRef = ref(null)

// §59d 改PC等级对话框
const changePcLevelDialog = reactive({
  visible: false,
  loading: false,
  device: null,
  form: {
    level: 2,
    durationMonths: 12,
    remark: ''
  }
})

// §59d 延长到期对话框
const changePcExpireDialog = reactive({
  visible: false,
  loading: false,
  device: null,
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
      ...logSearch,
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

const handleLogSearch = (params) => {
  logSearch = params
  logPagination.page = 1
  loadLogs()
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
  if (level === null || level === undefined) return '试用'
  switch (level) {
    case 0: return '试用'
    case 1: return '豪华版'
    case 2: return '至尊版'
    default: return '试用'
  }
}

// ==================== PC设备升级功能 ====================

// 加载PC至尊版配额
const loadPcQuota = async () => {
  try {
    const res = await getPcQuota()
    pcQuota.quotaPcSupreme = res.quotaPcSupreme || 0
    pcQuota.totalPcSupreme = res.totalPcSupreme || 0
    pcQuota.usedPcSupreme = res.usedPcSupreme || 0
    pcQuota.quotaPcOriginal = res.quotaPcOriginal || 0
  } catch (e) {
    console.error('加载PC配额失败', e)
  }
}

// PC 用户列表。PC 登录等级以账号（User.pc_*）为准，升级 / 改等级走的都是账号级接口
const loadPcUsers = async () => {
  searchingDevice.value = true
  try {
    const res = await getPcUsers({ ...pcSearch, page: userPagination.page - 1, size: userPagination.size })
    // 归一化为表格/弹框使用的字段名
    searchResults.value = (res.content || []).map(u => ({
      userId: u.id,
      nickname: u.nickname,
      banned: u.banned,
      remark: u.remark,
      activationTime: u.pcActivationTime,
      activationLevel: u.pcActivationLevel || 1,
      activationLevelName: u.pcActivationLevelName || '豪华版',
      activationExpireAt: u.pcActivationExpireAt,
      supremeValid: u.pcActivationLevel === 2 && u.pcActivationValid === true,
      pcOriginalActive: u.pcOriginalActive === true,
      pcOriginalExpireAt: u.pcOriginalExpireAt,
      canViewPassword: u.canViewPassword === true,
      passwordPlain: u.passwordPlain,
      secondaryPasswordPlain: u.secondaryPasswordPlain
    }))
    userPagination.total = res.totalElements || 0
  } catch (e) {
    console.error(e)   // 提示由 request.js 统一弹
  } finally {
    searchingDevice.value = false
  }
}

const handlePcSearch = (params) => {
  pcSearch = params
  userPagination.page = 1
  loadPcUsers()
}

const showPcPassword = (row) => {
  ElMessageBox.alert(
    `登录密码：${row.passwordPlain || '（未记录）'}\n二级密码：${row.secondaryPasswordPlain || '（未开启）'}`,
    `PC 账号密码 - ${row.nickname || '该账号'}`,
    { confirmButtonText: '知道了', customStyle: { whiteSpace: 'pre-line' } }
  ).catch(() => {})
}

// 显示升级对话框
const showUpgradeDialog = (device) => {
  if (pcQuota.quotaPcSupreme <= 0) {
    ElMessage.error('PC至尊版配额不足，请联系总代理分配配额')
    return
  }
  upgradeDialog.device = device
  upgradeDialog.form.durationMonths = null
  upgradeDialog.visible = true
}

// 执行升级
// §62：改走账号级接口 /pc-codes/upgrade-user（等级写入 User.pc_*，任意设备登录都生效）
const doUpgradePcDevice = async () => {
  if (!upgradeDialog.device) return
  
  upgradeDialog.loading = true
  try {
    const data = {
      userId: upgradeDialog.device.userId
    }
    if (upgradeDialog.form.durationMonths) {
      data.durationMonths = upgradeDialog.form.durationMonths
    }
    
    const res = await upgradePcUser(data)
    ElMessage.success(res.message || '升级成功')
    upgradeDialog.visible = false
    
    // 刷新数据
    loadPcQuota()
    loadPcUsers()
    loadStats()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '升级失败')
  } finally {
    upgradeDialog.loading = false
  }
}

// PC原画质：P 键弹框条件之一（总后台开关设成「要原画质」时，还要手机账号开通原画质）
const doOpenPcOriginal = async (row) => {
  if (pcQuota.quotaPcOriginal <= 0) {
    ElMessage.error('PC原画质配额不足，请联系总代理分配配额')
    return
  }
  try {
    await ElMessageBox.confirm(
      `${row.nickname || '该账号'}：${row.pcOriginalActive ? '续期（从到期日往后加）' : '开通'} PC原画质，时长按总后台默认。\n将消耗 1 个PC原画质配额（当前剩余 ${pcQuota.quotaPcOriginal}）。`,
      row.pcOriginalActive ? '续期 PC原画质' : '开通 PC原画质', { type: 'warning' })
  } catch { return }
  try {
    const res = await openPcOriginal(row.userId)
    ElMessage.success(`PC原画质已开通，到期 ${formatDate(res.pcOriginalExpireAt)}`)
    loadPcQuota()
    loadPcUsers()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || e.message || '开通失败')
  }
}

// ==================== §59d 改PC等级 / 延长到期（权限开通后可用） ====================

const showChangePcLevelDialog = (device) => {
  changePcLevelDialog.device = device
  changePcLevelDialog.form.level = device.activationLevel === 1 ? 1 : 2
  changePcLevelDialog.form.durationMonths = config.value.supremeDefaultMonths || 12   // §104.10 由总后台系统配置决定
  changePcLevelDialog.form.remark = ''
  changePcLevelDialog.visible = true
}

const doChangePcLevel = async () => {
  if (!changePcLevelDialog.device) return
  changePcLevelDialog.loading = true
  try {
    const res = await changePcUserLevel({
      userId: changePcLevelDialog.device.userId,
      level: changePcLevelDialog.form.level,
      durationMonths: changePcLevelDialog.form.durationMonths || undefined,
      remark: changePcLevelDialog.form.remark || undefined
    })
    ElMessage.success(res.message || '等级修改成功')
    changePcLevelDialog.visible = false
    loadPcUsers()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '等级修改失败')
  } finally {
    changePcLevelDialog.loading = false
  }
}

const showChangePcExpireDialog = (device) => {
  changePcExpireDialog.device = device
  // 预填当前到期时间，方便在其基础上延长
  changePcExpireDialog.form.expireAt = device.activationExpireAt
    ? String(device.activationExpireAt).substring(0, 19)
    : null
  changePcExpireDialog.form.remark = ''
  changePcExpireDialog.visible = true
}

const doChangePcExpire = async () => {
  if (!changePcExpireDialog.device) return
  if (!changePcExpireDialog.form.expireAt) {
    ElMessage.error('请选择新的到期时间')
    return
  }
  changePcExpireDialog.loading = true
  try {
    const res = await changePcUserExpire({
      userId: changePcExpireDialog.device.userId,
      expireAt: changePcExpireDialog.form.expireAt,
      remark: changePcExpireDialog.form.remark || undefined
    })
    ElMessage.success(res.message || '到期时间修改成功')
    changePcExpireDialog.visible = false
    loadPcUsers()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '到期时间修改失败')
  } finally {
    changePcExpireDialog.loading = false
  }
}

// Tab切换时加载数据
watch(activeTab, (val) => {
  if (val === 'codes') {
    loadCodes()
  } else if (val === 'logs') {
    loadLogs()
  } else if (val === 'upgrade') {
    loadPcQuota()
  }
})

onMounted(() => {
  loadConfig()
  loadStats()
  loadPcQuota()
  loadPcUsers()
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
  gap: 16px;
  margin-bottom: 20px;
  flex-wrap: wrap;
}

.stat-card {
  flex: 1;
  min-width: 150px;
  background: #fff;
  border-radius: 8px;
  padding: 16px;
  display: flex;
  align-items: center;
  box-shadow: 0 2px 8px rgba(0,0,0,0.1);
}

.stat-card .stat-icon {
  font-size: 28px;
  margin-right: 12px;
}

.stat-card .stat-value {
  font-size: 24px;
  font-weight: bold;
}

.stat-card .stat-label {
  font-size: 12px;
  color: #666;
}

.stat-card.total { border-left: 4px solid #409eff; }
.stat-card.unused { border-left: 4px solid #67c23a; }
.stat-card.used { border-left: 4px solid #e6a23c; }
.stat-card.luxury { border-left: 4px solid #f0a020; }
.stat-card.supreme { border-left: 4px solid #e63946; }

.toolbar {
  display: flex;
  justify-content: space-between;
  margin-bottom: 16px;
  flex-wrap: wrap;
  gap: 10px;
}

.filters {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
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

.upgrade-section {
  padding: 10px 0;
}

.quota-info {
  margin-bottom: 10px;
}
</style>
