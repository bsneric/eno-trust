<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import OperatorBar from '../components/OperatorBar.vue'
import {
  securityStatus, updateAcl, decideDryRun, dataOf, errorOf
} from '../../../api/gb'

const status = ref({})
const decisions = ref([])
const loading = ref(false)
const aclSaving = ref(false)
const dryRunning = ref(false)
const dryResult = ref(null)

const aclForm = reactive({
  productId: '',
  identities: '',
  defaultPolicy: ''
})

const dryForm = reactive({
  action: '',
  operatorId: '',
  token: '',
  productId: '',
  consumerId: '',
  ip: '127.0.0.1'
})

const acl = computed(() => status.value.acl || {})
const aclRules = computed(() => {
  const rules = acl.value.rules || {}
  return Object.entries(rules).map(([productId, ids]) => ({ productId, identities: ids }))
})
const actions = computed(() => (status.value.roleMatrix || []).map((r) => r.action))
const counters = computed(() => status.value.counters || {})

async function load() {
  loading.value = true
  try {
    const d = dataOf(await securityStatus(30))
    status.value = d
    decisions.value = d.recentDecisions || []
  } catch (e) {
    ElMessage.error(`读取权限运行态失败：${errorOf(e)}`)
  } finally {
    loading.value = false
  }
}

async function saveAcl() {
  const body = {}
  if (aclForm.productId) {
    body.productId = aclForm.productId
    body.identities = aclForm.identities.split(/[,|\s]+/).filter(Boolean)
  }
  if (aclForm.defaultPolicy) body.defaultPolicy = aclForm.defaultPolicy
  if (!body.productId && !body.defaultPolicy) {
    ElMessage.warning('填 productId + 允许的身份，或只改默认策略')
    return
  }
  aclSaving.value = true
  try {
    const d = dataOf(await updateAcl(body))
    ElMessage.success(`已更新，当前规则 ${d.ruleCount} 条，立即参与判定`)
    await load()
  } catch (e) {
    ElMessage.error(`更新失败：${errorOf(e)}（改 ACL 只对管理员开放）`)
  } finally {
    aclSaving.value = false
  }
}

async function dryRun() {
  const body = {}
  if (dryForm.action) {
    body.action = dryForm.action
    body.operatorId = dryForm.operatorId
    body.token = dryForm.token
  }
  if (dryForm.productId) body.productId = dryForm.productId
  if (dryForm.consumerId) body.consumerId = dryForm.consumerId
  if (dryForm.ip) body.ip = dryForm.ip
  if (!body.action && !body.productId && !body.ip) {
    ElMessage.warning('至少填 action，或 productId / ip')
    return
  }
  dryRunning.value = true
  try {
    dryResult.value = dataOf(await decideDryRun(body))
  } catch (e) {
    dryResult.value = { error: errorOf(e) }
  } finally {
    dryRunning.value = false
  }
}

function decisionTag(d) {
  if (!d) return 'info'
  return d.allowed ? 'success' : 'danger'
}

onMounted(load)
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h2>权限与 ACL</h2>
        <p class="sub">连接器国标 8.2 a/b · 角色互斥 + 产品/来源 IP 白名单，判定结果逐条入操作日志</p>
      </div>
      <el-button :loading="loading" @click="load">刷新运行态</el-button>
    </div>

    <OperatorBar />

    <el-row :gutter="12">
      <el-col :span="6">
        <el-card shadow="never" class="stat">
          <div class="k">角色分离</div>
          <div class="v">
            <el-tag :type="status.roleSeparationEnabled ? 'success' : 'info'">
              {{ status.roleSeparationEnabled ? '启用' : '未启用' }}
            </el-tag>
          </div>
          <div class="s">账号 {{ status.operatorCount ?? 0 }} 个（只存令牌 SHA-256 摘要）</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never" class="stat">
          <div class="k">资源 ACL</div>
          <div class="v">
            <el-tag :type="status.aclEnabled ? 'success' : 'info'">
              {{ status.aclEnabled ? '启用' : '未启用' }}
            </el-tag>
          </div>
          <div class="s">规则 {{ status.aclRuleCount ?? 0 }} 条 · 默认 {{ status.defaultAclPolicy }}</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never" class="stat">
          <div class="k">网络白名单</div>
          <div class="v small">
            <el-tag v-for="ip in status.networkWhitelist || []" :key="ip" size="small" style="margin-right: 4px">
              {{ ip }}
            </el-tag>
          </div>
          <div class="s">来源 IP 只信 X-Forwarded-For 首段</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never" class="stat">
          <div class="k">判定计数</div>
          <div class="v small mono">
            角色 {{ counters.roleChecks ?? 0 }}/拒 {{ counters.roleDenied ?? 0 }} ·
            网络 {{ counters.networkChecks ?? 0 }}/拒 {{ counters.networkDenied ?? 0 }} ·
            资源 {{ counters.resourceChecks ?? 0 }}/拒 {{ counters.resourceDenied ?? 0 }}
          </div>
          <div class="s">计数来自真实请求，干跑不计</div>
        </el-card>
      </el-col>
    </el-row>

    <el-alert v-if="status.boundary" type="warning" :closable="false" show-icon
              :title="status.boundary" style="margin-top: 12px" />

    <el-row :gutter="12" style="margin-top: 12px">
      <el-col :span="12">
        <el-card shadow="never">
          <div class="card-head"><b>角色矩阵（硬编码）</b><span class="muted">改矩阵要改代码、走评审</span></div>
          <el-table :data="status.roleMatrix || []" size="small" stripe>
            <el-table-column prop="action" label="动作" width="170" />
            <el-table-column prop="description" label="含义" min-width="150" />
            <el-table-column prop="allowedRoles" label="允许角色" width="110" />
          </el-table>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card shadow="never">
          <div class="card-head"><b>账号</b><span class="muted">令牌明文不在工程里</span></div>
          <el-table :data="status.operators || []" size="small" stripe>
            <el-table-column prop="operatorId" label="operatorId" min-width="150" />
            <el-table-column prop="role" label="角色" width="110" />
            <el-table-column prop="roleLabel" label="角色名" width="120" />
          </el-table>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="12" style="margin-top: 12px">
      <el-col :span="12">
        <el-card shadow="never">
          <div class="card-head"><b>ACL 规则</b><span class="muted">未命中即按默认策略处理</span></div>
          <el-table :data="aclRules" size="small" stripe>
            <el-table-column prop="productId" label="productId" min-width="180" />
            <el-table-column label="允许的身份" min-width="220">
              <template #default="{ row }">
                <el-tag v-for="id in row.identities" :key="id" size="small" style="margin-right: 4px">{{ id }}</el-tag>
              </template>
            </el-table-column>
            <template #empty><span class="muted">没有规则，默认策略生效</span></template>
          </el-table>
          <el-divider />
          <div class="card-head"><b>改规则（管理员）</b><span class="muted">改完立即参与下一次判定</span></div>
          <el-form :model="aclForm" label-width="110px" size="small">
            <el-form-item label="productId">
              <el-input v-model="aclForm.productId" placeholder="留空则只改默认策略" />
            </el-form-item>
            <el-form-item label="允许的身份">
              <el-input v-model="aclForm.identities" placeholder="逗号或竖线分隔，如 org-guest-001,provider" />
            </el-form-item>
            <el-form-item label="默认策略">
              <el-select v-model="aclForm.defaultPolicy" clearable placeholder="不改">
                <el-option label="deny（未命中拒绝）" value="deny" />
                <el-option label="allow（未命中放行）" value="allow" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="aclSaving" @click="saveAcl">下发</el-button>
            </el-form-item>
          </el-form>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card shadow="never">
          <div class="card-head"><b>判定干跑</b><span class="muted">不计入计数、不写日志，只核对矩阵</span></div>
          <el-form :model="dryForm" label-width="110px" size="small">
            <el-form-item label="动作">
              <el-select v-model="dryForm.action" clearable placeholder="选一个受保护动作">
                <el-option v-for="a in actions" :key="a" :label="a" :value="a" />
              </el-select>
            </el-form-item>
            <el-form-item label="operatorId">
              <el-input v-model="dryForm.operatorId" placeholder="如 ops-auditor" />
            </el-form-item>
            <el-form-item label="token">
              <el-input v-model="dryForm.token" show-password />
            </el-form-item>
            <el-form-item label="productId">
              <el-input v-model="dryForm.productId" placeholder="资源层判定用" />
            </el-form-item>
            <el-form-item label="consumerId">
              <el-input v-model="dryForm.consumerId" placeholder="资源层判定用" />
            </el-form-item>
            <el-form-item label="来源 IP">
              <el-input v-model="dryForm.ip" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="dryRunning" @click="dryRun">干跑</el-button>
            </el-form-item>
          </el-form>
          <pre v-if="dryResult" class="json">{{ JSON.stringify(dryResult, null, 2) }}</pre>
        </el-card>
      </el-col>
    </el-row>

    <el-card shadow="never" style="margin-top: 12px">
      <div class="card-head"><b>最近判定</b><span class="muted">真实请求产生的判定，这才是合规证据</span></div>
      <el-table :data="decisions" size="small" stripe v-loading="loading">
        <el-table-column prop="at" label="时间" width="215" />
        <el-table-column prop="layer" label="层" width="90" />
        <el-table-column prop="action" label="动作" width="160" />
        <el-table-column prop="principal" label="主体" width="140" />
        <el-table-column prop="role" label="角色" width="100" />
        <el-table-column label="结论" width="90">
          <template #default="{ row }">
            <el-tag :type="decisionTag(row)" size="small">{{ row.allowed ? '放行' : '拒绝' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="code" label="返回码" width="90" />
        <el-table-column prop="detail" label="说明" min-width="240" />
        <template #empty><span class="muted">还没有判定记录</span></template>
      </el-table>
    </el-card>
  </div>
</template>

<style scoped>
.page-head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 12px; }
.page-head h2 { margin: 0 0 4px; }
.sub { margin: 0; color: #909399; font-size: 12px; }
.stat .k { font-size: 12px; color: #909399; }
.stat .v { font-size: 20px; font-weight: 600; margin: 6px 0 4px; }
.stat .v.small { font-size: 13px; font-weight: 500; }
.stat .s { font-size: 12px; color: #909399; }
.card-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.muted { color: #909399; font-size: 12px; }
.mono { font-family: ui-monospace, Menlo, Consolas, monospace; }
.json { background: #f5f7fa; padding: 10px; font-size: 12px; max-height: 320px; overflow: auto; margin: 0; }
</style>
