<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import OperatorBar from '../components/OperatorBar.vue'
import {
  getCapabilities, identityRegister, identityClose, identityProviders,
  identityStatus, regionCert, regionResolve, demoIssue,
  dataOf, codeOf, errorOf
} from '../../../api/gb'

const caps = ref({})
const providers = ref([])
const providerNote = ref('')
const statusResult = ref(null)
const regionResult = ref(null)
const registerResult = ref(null)
const loading = ref(false)
const registering = ref(false)
const proof = ref('')

const form = reactive({
  connectorId: '',
  name: '',
  endpoint: '',
  regionCode: '',
  credentialFingerprint: '',
  capabilities: 'catalog,delivery,audit'
})

const statusQuery = reactive({ identityId: '' })
const regionQuery = reactive({ regionCode: '' })

const connector = computed(() => caps.value.connector || {})
const csr = computed(() => connector.value.csrDetail || {})
const infoKeys = [
  ['name', '连接器名称'], ['address', '连接器地址'], ['networkType', '网络接入类型'],
  ['subjectName', '主体名称'], ['subjectId', '主体标识'], ['vendorName', '厂商名称'],
  ['vendorUscc', '统一社会信用代码'], ['sn', '连接器序列号'], ['version', '版本'],
  ['type', '连接器类型'], ['deviceId', '设备标识']
]

async function load() {
  loading.value = true
  try {
    caps.value = await getCapabilities().then((r) => r.data || {})
    form.connectorId = form.connectorId || connector.value.sn || ''
    form.name = form.name || connector.value.name || ''
    form.endpoint = form.endpoint || connector.value.address || ''
    regionQuery.regionCode = regionQuery.regionCode || caps.value.identity?.regionCode || ''
  } catch (e) {
    ElMessage.error(`读取能力失败：${errorOf(e)}`)
  } finally {
    loading.value = false
  }
}

async function fetchProof() {
  try {
    const d = dataOf(await demoIssue(connector.value.sn || 'provider-connector-001'))
    proof.value = d.connectorProof || ''
    ElMessage.success(proof.value ? '已取得本地演示凭证' : '未返回凭证')
  } catch (e) {
    ElMessage.error(`获取凭证失败：${errorOf(e)}`)
  }
}

async function register() {
  const body = {
    connectorId: form.connectorId,
    name: form.name,
    endpoint: form.endpoint,
    regionCode: form.regionCode,
    credentialFingerprint: form.credentialFingerprint,
    capabilities: form.capabilities.split(/[,\s]+/).filter(Boolean)
  }
  if (!body.connectorId) {
    ElMessage.warning('connectorId 必填')
    return
  }
  registering.value = true
  try {
    const res = await identityRegister({
      connectorProof: proof.value,
      issuerConnectorId: body.connectorId,
      'X-Forwarded-For': '127.0.0.1'
    }, body)
    registerResult.value = { code: codeOf(res), message: res.data?.message, data: dataOf(res) }
    ElMessage.success('注册请求已提交')
    await loadProviders()
  } catch (e) {
    registerResult.value = { code: '', message: errorOf(e) }
    ElMessage.error(`注册失败：${errorOf(e)}（需要管理员令牌与有效 connectorProof）`)
  } finally {
    registering.value = false
  }
}

async function closeConnector() {
  if (!form.connectorId) return
  try {
    const res = await identityClose({
      connectorProof: proof.value,
      issuerConnectorId: form.connectorId,
      'X-Forwarded-For': '127.0.0.1'
    }, { connectorId: form.connectorId, reason: '管理台手工注销' })
    registerResult.value = { code: codeOf(res), message: res.data?.message, data: dataOf(res) }
    await loadProviders()
  } catch (e) {
    ElMessage.error(`注销失败：${errorOf(e)}`)
  }
}

async function loadProviders() {
  try {
    const d = dataOf(await identityProviders())
    providers.value = d.providers || []
    providerNote.value = d.note || ''
  } catch (e) {
    ElMessage.error(`读取提供方列表失败：${errorOf(e)}`)
  }
}

async function queryStatus() {
  try {
    const res = await identityStatus(statusQuery.identityId)
    statusResult.value = { code: codeOf(res), message: res.data?.message, data: dataOf(res) }
  } catch (e) {
    statusResult.value = { code: '', message: errorOf(e) }
  }
}

async function loadRegionCert() {
  try {
    const res = await regionCert(regionQuery.regionCode)
    regionResult.value = { cert: { code: codeOf(res), message: res.data?.message, data: dataOf(res) } }
  } catch (e) {
    regionResult.value = { cert: { code: '', message: errorOf(e) } }
  }
}

async function resolveRegion() {
  try {
    const res = await regionResolve({
      regionCode: regionQuery.regionCode,
      identityId: statusQuery.identityId || connector.value.sn
    })
    regionResult.value = { ...(regionResult.value || {}), resolve: { code: codeOf(res), message: res.data?.message, data: dataOf(res) } }
  } catch (e) {
    regionResult.value = { ...(regionResult.value || {}), resolve: { code: '', message: errorOf(e) } }
  }
}

onMounted(async () => {
  await load()
  await loadProviders()
})
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h2>身份注册</h2>
        <p class="sub">身份国标 8.2 表 1 · 连接器注册 / 身份状态 / 提供方列表 / 区域证书与节点解析</p>
      </div>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </div>

    <OperatorBar />

    <el-row :gutter="12">
      <el-col :span="14">
        <el-card shadow="never">
          <div class="card-head">
            <b>连接器身份基础信息（IAM-01，12 项）</b>
            <el-tag size="small" type="info">完整度 {{ connector.completeness ?? 0 }}/12</el-tag>
          </div>
          <el-table :data="infoKeys.map(([k, label]) => ({ label, value: connector[k] }))" size="small" stripe>
            <el-table-column prop="label" label="项" width="180" />
            <el-table-column prop="value" label="值" min-width="240" />
          </el-table>
        </el-card>
      </el-col>
      <el-col :span="10">
        <el-card shadow="never">
          <div class="card-head"><b>证书签名请求（第 12 项）</b>
            <el-tag size="small" :type="csr.sha256 ? 'success' : 'info'">{{ csr.sha256 ? '已就绪' : '缺失' }}</el-tag>
          </div>
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="DN">{{ csr.subject || '-' }}</el-descriptions-item>
            <el-descriptions-item label="SHA-256"><span class="mono">{{ csr.sha256 || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="CSR 文件"><span class="mono">{{ csr.csrFile || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="私钥文件"><span class="mono">{{ csr.privateKeyFile || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="启动时生成">{{ csr.generatedOnStartup ? '是' : '否（复用已有文件）' }}</el-descriptions-item>
          </el-descriptions>
          <el-alert v-if="csr.note" type="warning" :closable="false" show-icon :title="csr.note" style="margin-top: 8px" />
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="12" style="margin-top: 12px">
      <el-col :span="12">
        <el-card shadow="never">
          <div class="card-head"><b>注册接入连接器</b><span class="muted">需要管理员令牌 + connectorProof</span></div>
          <el-form :model="form" label-width="130px" size="small">
            <el-form-item label="connectorId"><el-input v-model="form.connectorId" /></el-form-item>
            <el-form-item label="name"><el-input v-model="form.name" /></el-form-item>
            <el-form-item label="endpoint"><el-input v-model="form.endpoint" /></el-form-item>
            <el-form-item label="regionCode"><el-input v-model="form.regionCode" placeholder="可留空" /></el-form-item>
            <el-form-item label="凭证指纹"><el-input v-model="form.credentialFingerprint" placeholder="注册时校验凭证是否存在" /></el-form-item>
            <el-form-item label="capabilities">
              <el-input v-model="form.capabilities" placeholder="逗号分隔" />
            </el-form-item>
            <el-form-item label="connectorProof">
              <el-input v-model="proof" placeholder="留空会被统一认证拒绝">
                <template #append><el-button @click="fetchProof">取凭证</el-button></template>
              </el-input>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="registering" @click="register">提交注册</el-button>
              <el-button type="danger" plain @click="closeConnector">注销该连接器</el-button>
            </el-form-item>
          </el-form>
          <pre v-if="registerResult" class="json">{{ JSON.stringify(registerResult, null, 2) }}</pre>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card shadow="never">
          <div class="card-head"><b>身份状态 / 提供方列表</b><span class="muted">本地信任锚为空时双向认证不成立</span></div>
          <div class="inline">
            <el-input v-model="statusQuery.identityId" placeholder="identityId，如 provider" size="small" style="width: 240px" />
            <el-button size="small" type="primary" @click="queryStatus">查状态</el-button>
            <el-button size="small" @click="loadProviders">刷新提供方</el-button>
          </div>
          <pre v-if="statusResult" class="json">{{ JSON.stringify(statusResult, null, 2) }}</pre>
          <el-table :data="providers" size="small" stripe style="margin-top: 8px">
            <el-table-column prop="identityId" label="identityId" min-width="180" />
            <el-table-column prop="name" label="名称" min-width="140" />
            <template #empty><span class="muted">{{ providerNote || '没有根凭证' }}</span></template>
          </el-table>
        </el-card>

        <el-card shadow="never" style="margin-top: 12px">
          <div class="card-head"><b>区域证书 / 区域节点解析（IAM-08）</b></div>
          <div class="inline">
            <el-input v-model="regionQuery.regionCode" placeholder="区域编码" size="small" style="width: 200px" />
            <el-button size="small" @click="loadRegionCert">取区域证书</el-button>
            <el-button size="small" @click="resolveRegion">解析区域节点</el-button>
          </div>
          <el-alert type="info" :closable="false" show-icon style="margin-top: 8px"
                    title="未接入区域节点时这两个接口返回 12005（接口暂不可用），不会用假数据冒充" />
          <pre v-if="regionResult" class="json">{{ JSON.stringify(regionResult, null, 2) }}</pre>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<style scoped>
.page-head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 12px; }
.page-head h2 { margin: 0 0 4px; }
.sub { margin: 0; color: #909399; font-size: 12px; }
.card-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.inline { display: flex; gap: 8px; align-items: center; }
.muted { color: #909399; font-size: 12px; }
.mono { font-family: ui-monospace, Menlo, Consolas, monospace; font-size: 12px; word-break: break-all; }
.json { background: #f5f7fa; padding: 10px; font-size: 12px; max-height: 260px; overflow: auto; margin: 8px 0 0; }
</style>
