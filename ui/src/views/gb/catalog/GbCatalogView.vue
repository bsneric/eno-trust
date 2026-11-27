<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import { catalogSearch, catalogDetail, demoIssue, dataOf, codeOf, errorOf } from '../../../api/gb'
import { sm3Hex } from '../../../utils/sm3'

const store = useConnectorStore()
const loading = ref(false)
const detailLoading = ref(false)
const detailVisible = ref(false)
const detail = ref(null)
const proof = ref('')
const proofLoading = ref(false)
const rows = ref([])
const total = ref(0)
const source = ref('')
const lastCode = ref('')
const lastMessage = ref('')

function hex(n) {
  const chars = '0123456789abcdef'
  let s = ''
  for (let i = 0; i < n; i++) s += chars[Math.floor(Math.random() * 16)]
  return s
}

// 国标头有长度上限：sequenceNum/ctrlInstructiontId/target/issuer 都是 32 位
const form = reactive({
  sequenceNum: hex(32),
  ctrlInstructionId: 'CTRL' + hex(24),
  targetConnectorId: 'provider-connector-001',
  issuerConnectorId: 'consumer-connector-002',
  keywords: '',
  order: 'dsc',
  limit: '10',
  offset: '0',
  withBodyHash: true
})

const body = computed(() => JSON.stringify({
  keywords: form.keywords,
  order: form.order,
  offset: form.offset,
  limit: form.limit
}))

const bodyHash = computed(() => (form.withBodyHash ? sm3Hex(body.value) : ''))

const instanceLabel = computed(() =>
  store.role === 'provider' ? '提供方 19191' : '消费方 29191')

function headers(productId) {
  const h = {
    sequenceNum: form.sequenceNum,
    productId,
    ctrlInstructiontId: form.ctrlInstructionId,
    targetConnectorId: form.targetConnectorId,
    issuerConnectorId: form.issuerConnectorId,
    'X-Forwarded-For': '127.0.0.1'
  }
  if (proof.value) h.connectorProof = proof.value
  if (bodyHash.value) h.bodyHash = bodyHash.value
  return h
}

async function fetchProof() {
  proofLoading.value = true
  try {
    const res = await demoIssue(form.issuerConnectorId)
    proof.value = dataOf(res).connectorProof || ''
    ElMessage.success(proof.value ? '已取得本地演示凭证' : '未返回凭证')
  } catch (e) {
    ElMessage.error(`获取凭证失败：${errorOf(e)}`)
  } finally {
    proofLoading.value = false
  }
}

async function search() {
  loading.value = true
  try {
    // 检索时 productId 头按标准填"本次关注的产品"；无条件检索用占位值
    const res = await catalogSearch(headers(form.keywords ? 'PRODUCT-QUERY' : 'PRODUCT-ALL'), JSON.parse(body.value))
    lastCode.value = codeOf(res)
    lastMessage.value = res.data?.message || ''
    const d = dataOf(res)
    rows.value = d.resultData || []
    total.value = Number(d.total ?? rows.value.length)
    source.value = d.source || ''
  } catch (e) {
    rows.value = []
    lastCode.value = ''
    lastMessage.value = errorOf(e)
    ElMessage.error(`检索失败：${errorOf(e)}`)
  } finally {
    loading.value = false
  }
}

async function openDetail(row) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    const res = await catalogDetail(headers(row.productId), { productId: row.productId })
    detail.value = {
      code: codeOf(res),
      message: res.data?.message,
      product: dataOf(res).product || {}
    }
  } catch (e) {
    detail.value = { code: '', message: errorOf(e), product: {} }
  } finally {
    detailLoading.value = false
  }
}

function syncIds() {
  // 角色切换后把头里的目标/发起方换过来，避免拿提供方的 id 去调消费方
  if (store.role === 'provider') {
    form.targetConnectorId = 'provider-connector-001'
    form.issuerConnectorId = 'consumer-connector-002'
  } else {
    form.targetConnectorId = 'consumer-connector-002'
    form.issuerConnectorId = 'provider'
  }
  form.sequenceNum = hex(32)
  form.ctrlInstructionId = 'CTRL' + hex(24)
}

onMounted(syncIds)
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h2>国标目录查询</h2>
        <p class="sub">NDI—TR—2025—05 附录 A：/catalogSearch 与 /catalogDetail，五必填请求头 + 可选 bodyHash</p>
      </div>
      <div class="head-actions">
        <el-tag type="info">{{ instanceLabel }}</el-tag>
        <el-button @click="syncIds">重置请求头</el-button>
        <el-button type="primary" :loading="loading" @click="search">检索</el-button>
      </div>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="请求头由页面自动生成：sequenceNum / ctrlInstructiontId 为随机 32 位十六进制，bodyHash 为请求体的 SM3 摘要（标准里是可选头，这里默认带上以便验证完整性）"
      style="margin-bottom: 12px"
    />

    <el-card shadow="never" style="margin-bottom: 12px">
      <el-form :model="form" label-width="120px" size="small">
        <el-row :gutter="12">
          <el-col :span="8">
            <el-form-item label="sequenceNum">
              <el-input v-model="form.sequenceNum" maxlength="32" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="ctrlInstructiontId">
              <el-input v-model="form.ctrlInstructionId" maxlength="32" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="bodyHash">
              <el-checkbox v-model="form.withBodyHash">带上 SM3 摘要</el-checkbox>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="8">
            <el-form-item label="targetConnectorId">
              <el-input v-model="form.targetConnectorId" maxlength="32" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="issuerConnectorId">
              <el-input v-model="form.issuerConnectorId" maxlength="32" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="connectorProof">
              <el-input v-model="proof" placeholder="留空则会被统一认证拒绝（12009）">
                <template #append>
                  <el-button :loading="proofLoading" @click="fetchProof">取凭证</el-button>
                </template>
              </el-input>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="10">
            <el-form-item label="keywords">
              <el-input v-model="form.keywords" placeholder="空格分隔，按 AND 匹配；留空返回全部" />
            </el-form-item>
          </el-col>
          <el-col :span="4">
            <el-form-item label="order">
              <el-select v-model="form.order">
                <el-option label="dsc 倒序" value="dsc" />
                <el-option label="asc 正序" value="asc" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="5">
            <el-form-item label="limit">
              <el-input v-model="form.limit" />
            </el-form-item>
          </el-col>
          <el-col :span="5">
            <el-form-item label="offset">
              <el-input v-model="form.offset" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="bodyHash 值">
          <code class="mono">{{ bodyHash || '（未启用）' }}</code>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <div class="result-head">
        <span>
          返回码 <b>{{ lastCode || '-' }}</b>　{{ lastMessage }}
        </span>
        <span>
          共 <b>{{ total }}</b> 条　数据源
          <el-tag size="small" :type="source === 'EDC_ASSET_INDEX' ? 'success' : 'warning'">
            {{ source || '未知' }}
          </el-tag>
        </span>
      </div>
      <el-table :data="rows" v-loading="loading" stripe size="small">
        <el-table-column prop="productId" label="productId" min-width="200" />
        <el-table-column prop="productName" label="productName" min-width="180" />
        <el-table-column prop="dscription" label="dscription（标准原拼写）" min-width="220" />
        <el-table-column prop="connectorId" label="connectorId" min-width="180" />
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <span class="muted">没有结果。demo 模式下先经 /api/catalogRegister 登记条目，edc 模式下资产 id 即 productId。</span>
        </template>
      </el-table>
    </el-card>

    <el-dialog v-model="detailVisible" title="目录详情 /catalogDetail" width="720px">
      <div v-loading="detailLoading">
        <el-descriptions v-if="detail?.product" :column="1" border size="small">
          <el-descriptions-item label="productId">{{ detail.product.productId }}</el-descriptions-item>
          <el-descriptions-item label="productName">{{ detail.product.productName }}</el-descriptions-item>
          <el-descriptions-item label="dscription">{{ detail.product.dscription }}</el-descriptions-item>
          <el-descriptions-item label="connectorId">{{ detail.product.connectorId }}</el-descriptions-item>
          <el-descriptions-item label="metadata">{{ detail.product.metadata }}</el-descriptions-item>
          <el-descriptions-item label="updatedAt">{{ detail.product.updatedAt }}</el-descriptions-item>
          <el-descriptions-item label="source">{{ detail.product.source }}</el-descriptions-item>
          <el-descriptions-item label="note">{{ detail.product.note }}</el-descriptions-item>
        </el-descriptions>
        <el-alert v-if="detail?.message" :title="`${detail.code} ${detail.message}`" type="warning"
                  :closable="false" show-icon style="margin-top: 12px" />
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 12px; }
.page-head h2 { margin: 0 0 4px; }
.sub { margin: 0; color: #909399; font-size: 12px; }
.head-actions { display: flex; gap: 8px; align-items: center; }
.result-head { display: flex; justify-content: space-between; font-size: 13px; color: #606266; margin-bottom: 8px; }
.mono { font-family: ui-monospace, Menlo, Consolas, monospace; font-size: 12px; color: #606266; }
.muted { color: #909399; font-size: 12px; }
</style>
