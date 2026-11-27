<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import OperatorBar from '../components/OperatorBar.vue'
import {
  auditStats, auditVerify, auditQuery, auditUsage, auditPrune,
  dataOf, errorOf
} from '../../../api/gb'

const stats = ref({})
const verify = ref(null)
const usage = ref(null)
const records = ref([])
const queryTotal = ref(0)
const loadingStats = ref(false)
const loadingVerify = ref(false)
const loadingQuery = ref(false)
const loadingPrune = ref(false)

const query = reactive({
  category: '',
  event: '',
  identityId: '',
  from: '',
  to: '',
  limit: 20
})

const categories = computed(() => {
  const raw = stats.value.categories || ''
  return raw.split(',').map((s) => s.trim()).filter(Boolean)
})

const chainOk = computed(() => stats.value.chainVerified === true)
const counts = computed(() => stats.value.categoryCounts || {})

async function loadStats() {
  loadingStats.value = true
  try {
    stats.value = dataOf(await auditStats())
  } catch (e) {
    ElMessage.error(`读取日志快照失败：${errorOf(e)}`)
  } finally {
    loadingStats.value = false
  }
}

async function runVerify() {
  loadingVerify.value = true
  try {
    verify.value = dataOf(await auditVerify())
    if (verify.value.ok) ElMessage.success('哈希链校验通过')
    else ElMessage.warning('校验发现问题，见下方明细')
    await loadStats()
  } catch (e) {
    ElMessage.error(`验链失败：${errorOf(e)}`)
  } finally {
    loadingVerify.value = false
  }
}

async function loadUsage() {
  try {
    usage.value = dataOf(await auditUsage())
  } catch (e) {
    ElMessage.error(`读取用量失败：${errorOf(e)}`)
  }
}

async function runQuery() {
  loadingQuery.value = true
  try {
    const params = { limit: query.limit }
    for (const k of ['category', 'event', 'identityId', 'from', 'to']) {
      if (query[k]) params[k] = query[k]
    }
    const d = dataOf(await auditQuery(params))
    records.value = d.records || []
    queryTotal.value = Number(d.total ?? records.value.length)
  } catch (e) {
    records.value = []
    ElMessage.error(`查询失败：${errorOf(e)}（审计查询只对审计员开放）`)
  } finally {
    loadingQuery.value = false
  }
}

async function runPrune() {
  try {
    await ElMessageBox.confirm(
      '清理会按留存期把过期日文件移入 archive/，超过归档留存期才删除。被清理的序号会写入 deleted-seqs.jsonl 存根，验链时与"删记录"区分。继续？',
      '执行留存清理',
      { type: 'warning', confirmButtonText: '清理', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  loadingPrune.value = true
  try {
    const d = dataOf(await auditPrune())
    ElMessage.success(`清理完成：归档 ${d.archived ?? 0} 个、删除 ${d.purged ?? 0} 个`)
    await loadStats()
    await runVerify()
  } catch (e) {
    ElMessage.error(`清理失败：${errorOf(e)}（清理只对管理员开放）`)
  } finally {
    loadingPrune.value = false
  }
}

function detailText(detail) {
  if (detail == null) return ''
  if (typeof detail === 'string') return detail
  return JSON.stringify(detail)
}

onMounted(async () => {
  await loadStats()
  await loadUsage()
})
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h2>审计日志</h2>
        <p class="sub">SC-07/SC-08 · 三类日志各一条 SHA-256 哈希链，改字段、删行、断链都能查出来</p>
      </div>
      <div class="head-actions">
        <el-button :loading="loadingStats" @click="loadStats">刷新快照</el-button>
        <el-button type="primary" :loading="loadingVerify" @click="runVerify">校验哈希链</el-button>
        <el-button type="danger" plain :loading="loadingPrune" @click="runPrune">留存清理（管理员）</el-button>
      </div>
    </div>

    <OperatorBar />

    <el-row :gutter="12">
      <el-col :span="6">
        <el-card shadow="never" class="stat">
          <div class="k">记录数</div>
          <div class="v">{{ stats.recordCount ?? '-' }}</div>
          <div class="s">文件 {{ stats.fileCount ?? '-' }} 个 · 归档 {{ stats.archivedFileCount ?? '-' }} 个</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never" class="stat">
          <div class="k">链状态</div>
          <div class="v">
            <el-tag :type="chainOk ? 'success' : 'danger'" size="large">
              {{ chainOk ? '通过' : '异常' }}
            </el-tag>
          </div>
          <div class="s">校验 {{ stats.chainChecked ?? 0 }} 条 · 篡改 {{ stats.chainContentTampered ?? 0 }} · 断链 {{ stats.chainLinkBroken ?? 0 }}</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never" class="stat">
          <div class="k">分类条数</div>
          <div class="v small">
            <span v-for="c in categories" :key="c" class="cat">{{ c }} {{ counts[c] ?? 0 }}</span>
          </div>
          <div class="s">留存 {{ stats.retentionDays }} 天 · 归档 {{ stats.archiveRetentionDays }} 天</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never" class="stat">
          <div class="k">落盘目录</div>
          <div class="v path">{{ stats.dir || '-' }}</div>
          <div class="s">{{ stats.tamperEvidence || '' }} · 追加写 {{ stats.appendOnlyEnabled ? '开' : '关' }}</div>
        </el-card>
      </el-col>
    </el-row>

    <el-card v-if="verify" shadow="never" style="margin-top: 12px">
      <div class="verify-head">
        <b>验链结果</b>
        <el-tag :type="verify.ok ? 'success' : 'danger'">{{ verify.ok ? 'ok = true' : 'ok = false' }}</el-tag>
      </div>
      <el-descriptions :column="4" border size="small" style="margin-top: 8px">
        <el-descriptions-item label="检出记录">{{ verify.checked }}</el-descriptions-item>
        <el-descriptions-item label="内容被改">{{ verify.contentTampered }}</el-descriptions-item>
        <el-descriptions-item label="链断">{{ verify.linkBroken }}</el-descriptions-item>
        <el-descriptions-item label="文件内删除">{{ verify.deletedInFile }}</el-descriptions-item>
        <el-descriptions-item label="序号跳跃">{{ verify.seqGaps }}</el-descriptions-item>
        <el-descriptions-item label="无法解析">{{ verify.unparsable }}</el-descriptions-item>
        <el-descriptions-item label="机制" :span="2">{{ verify.mechanism }}</el-descriptions-item>
      </el-descriptions>
      <el-alert v-if="verify.issues?.length" type="error" :closable="false" show-icon
                :title="`发现 ${verify.issues.length} 个问题`" style="margin-top: 8px">
        <div v-for="(i, idx) in verify.issues.slice(0, 8)" :key="idx" class="issue">{{ i }}</div>
      </el-alert>
      <el-alert v-if="verify.boundary" type="warning" :closable="false" show-icon
                :title="verify.boundary" style="margin-top: 8px" />
    </el-card>

    <el-card shadow="never" style="margin-top: 12px">
      <div class="card-head">
        <b>审计溯源 /gb/audit/query</b>
        <span class="muted">活动目录与 archive/ 归档一起查</span>
      </div>
      <div class="query-row">
        <el-select v-model="query.category" placeholder="分类" clearable style="width: 120px" size="small">
          <el-option v-for="c in categories" :key="c" :label="c" :value="c" />
        </el-select>
        <el-input v-model="query.event" placeholder="事件（如 DATA_API）" style="width: 170px" size="small" />
        <el-input v-model="query.identityId" placeholder="身份标识" style="width: 170px" size="small" />
        <el-input v-model="query.from" placeholder="起始时间 ISO-8601" style="width: 190px" size="small" />
        <el-input v-model="query.to" placeholder="结束时间" style="width: 190px" size="small" />
        <el-input v-model="query.limit" placeholder="limit" style="width: 80px" size="small" />
        <el-button type="primary" size="small" :loading="loadingQuery" @click="runQuery">查询</el-button>
      </div>
      <el-table :data="records" v-loading="loadingQuery" size="small" stripe style="margin-top: 8px">
        <el-table-column prop="seq" label="#" width="60" />
        <el-table-column prop="ts" label="时间" width="210" />
        <el-table-column prop="category" label="分类" width="90" />
        <el-table-column prop="event" label="事件" width="190" />
        <el-table-column prop="result" label="结果" width="130" />
        <el-table-column prop="principalId" label="主体" width="150" />
        <el-table-column label="详情" min-width="220">
          <template #default="{ row }">
            <span class="mono">{{ detailText(row.detail) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="_file" label="文件" width="180" />
        <template #empty>
          <span class="muted">共 {{ queryTotal }} 条。查询需要审计员令牌，管理员会被拒——这是角色互斥，不是 bug。</span>
        </template>
      </el-table>
    </el-card>

    <el-card shadow="never" style="margin-top: 12px">
      <div class="card-head">
        <b>用量聚合 /gb/audit/usage</b>
        <el-button size="small" @click="loadUsage">刷新</el-button>
      </div>
      <el-descriptions v-if="usage" :column="4" border size="small">
        <el-descriptions-item label="规则">{{ usage.ruleText }}</el-descriptions-item>
        <el-descriptions-item label="样本">{{ usage.samples }}</el-descriptions-item>
        <el-descriptions-item label="分组">{{ usage.groupCount }}</el-descriptions-item>
        <el-descriptions-item label="调用次数">{{ usage.totals?.count }}</el-descriptions-item>
        <el-descriptions-item label="时长(ms)">{{ usage.totals?.durationMs }}</el-descriptions-item>
        <el-descriptions-item label="字节">{{ usage.totals?.bytes }}</el-descriptions-item>
      </el-descriptions>
      <el-table v-if="usage?.rows?.length" :data="usage.rows" size="small" stripe style="margin-top: 8px">
        <el-table-column v-for="(v, k) in usage.rows[0]" :key="k" :prop="k" :label="k" min-width="120" />
      </el-table>
      <p class="note">{{ usage?.note }}</p>
    </el-card>
  </div>
</template>

<style scoped>
.page-head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 12px; }
.page-head h2 { margin: 0 0 4px; }
.sub { margin: 0; color: #909399; font-size: 12px; }
.head-actions { display: flex; gap: 8px; }
.stat .k { font-size: 12px; color: #909399; }
.stat .v { font-size: 22px; font-weight: 600; margin: 6px 0 4px; }
.stat .v.small { font-size: 14px; font-weight: 500; }
.stat .path { font-size: 12px; font-weight: 400; word-break: break-all; }
.stat .s { font-size: 12px; color: #909399; }
.cat { margin-right: 10px; }
.verify-head { display: flex; align-items: center; gap: 10px; }
.issue { font-size: 12px; font-family: ui-monospace, Menlo, Consolas, monospace; }
.card-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.query-row { display: flex; gap: 8px; flex-wrap: wrap; }
.mono { font-family: ui-monospace, Menlo, Consolas, monospace; font-size: 11px; }
.muted { color: #909399; font-size: 12px; }
.note { margin: 8px 0 0; font-size: 12px; color: #909399; }
</style>
