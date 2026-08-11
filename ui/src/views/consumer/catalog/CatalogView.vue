<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import { startNegotiation } from '../../../api/consumer/negotiations'
import { fullOperand } from '../../../utils/odrl'
import client from '../../../api/client'

const router = useRouter()
const store = useConnectorStore()
const catalog = ref([])
const loading = ref(false)
const negotiating = ref(false)
const dialogVisible = ref(false)
const dialogLoading = ref(false)
const currentAsset = ref(null)
const currentOffer = ref(null)
const negotiationForm = ref({
  counterPartyId: 'provider',
  counterPartyAddress: 'http://localhost:19194/protocol/2025-1'
})

async function fetchCatalog() {
  loading.value = true
  try {
    const res = await client.post(`${store.baseUrl}/v4/catalog/request`, {
      '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
      '@type': 'CatalogRequest',
      counterPartyId: 'provider',
      counterPartyAddress: 'http://localhost:19194/protocol/2025-1',
      protocol: 'dataspace-protocol-http:2025-1'
    })
    // EDC v4 目录返回字段是短名：dataset / hasPolicy / edc:name（旧版本可能是 dcat:dataset / odrl:hasPolicy / properties）
    const raw = res.data?.dataset || res.data?.['dcat:dataset'] || res.data
    catalog.value = Array.isArray(raw) ? raw : raw ? [raw] : []
  } catch (e) {
    ElMessage.error('查询目录失败')
  } finally {
    loading.value = false
  }
}

// 从 dataset 里取 offer 列表。EDC 返回的 hasPolicy 可能是对象或数组
function offers(row) {
  const raw = row['odrl:hasPolicy'] || row['hasPolicy']
  if (!raw) return []
  return Array.isArray(raw) ? raw : [raw]
}

function offerId(row) {
  return offers(row)[0]?.['@id'] || ''
}

function assetName(row) {
  return row['edc:name'] || row.properties?.name || row.name || '-'
}

function assetDesc(row) {
  return row['edc:description'] || row.properties?.description || '-'
}

function openNegotiate(row) {
  const list = offers(row)
  if (!list.length) {
    ElMessage.warning('该资产没有可用的策略报价，无法发起协商')
    return
  }
  currentAsset.value = row
  currentOffer.value = list[0]
  negotiationForm.value.counterPartyId = 'provider'
  negotiationForm.value.counterPartyAddress = 'http://localhost:19194/protocol/2025-1'
  dialogVisible.value = true
}

async function submitNegotiation() {
  const offer = currentOffer.value
  if (!offer?.['@id']) return
  dialogLoading.value = true
  try {
    // EDC 0.17 的 agreement 校验要求 ContractRequest.policy 与 Provider 端 offer 完全一致，
    // 所以必须带完整 permission 结构（不能只带 @id 引用），且 leftOperand 需用完整 IRI
    //（odrl.jsonld context 里没有 edc: 前缀定义）
    const permission = (offer.permission || []).map((p) => ({
      action: p.action,
      ...(p.constraint ? { constraint: p.constraint.map((c) => ({ ...c, leftOperand: fullOperand(c.leftOperand) })) } : {})
    }))
    await startNegotiation({
      '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
      '@type': 'ContractRequest',
      counterPartyId: negotiationForm.value.counterPartyId,
      counterPartyAddress: negotiationForm.value.counterPartyAddress,
      protocol: 'dataspace-protocol-http:2025-1',
      policy: {
        '@context': 'http://www.w3.org/ns/odrl.jsonld',
        '@id': offer['@id'],
        '@type': 'Offer',
        assigner: 'provider',
        target: currentAsset.value['@id'],
        ...(permission.length ? { permission } : {})
      }
    })
    ElMessage.success('已发起协商')
    dialogVisible.value = false
    router.push('/consumer/negotiations')
  } catch (e) {
    ElMessage.error(`发起协商失败：${e?.response?.data?.message || '未知错误'}`)
  } finally {
    dialogLoading.value = false
  }
}

onMounted(fetchCatalog)
</script>

<template>
  <div>
    <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px;">
      <h2>目录查询</h2>
      <el-button @click="fetchCatalog" :loading="loading">
        <el-icon><Refresh /></el-icon>刷新
      </el-button>
    </div>
    <el-table :data="catalog" v-loading="loading" stripe style="width: 100%">
      <el-table-column prop="@id" label="资产 ID" min-width="200" />
      <el-table-column label="名称" min-width="160">
        <template #default="{ row }">
          {{ assetName(row) }}
        </template>
      </el-table-column>
      <el-table-column label="描述" min-width="200">
        <template #default="{ row }">
          {{ assetDesc(row) }}
        </template>
      </el-table-column>
      <el-table-column label="策略报价" min-width="140">
        <template #default="{ row }">
          <el-tag v-if="offerId(row)" size="small" type="success">可用</el-tag>
          <el-tag v-else size="small" type="info">无</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button size="small" type="primary" @click="openNegotiate(row)">发起协商</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" title="发起协商" width="480px">
      <el-form :model="negotiationForm" label-width="140px">
        <el-form-item label="资产 ID">
          <el-input :model-value="currentAsset?.['@id']" disabled />
        </el-form-item>
        <el-form-item label="策略报价">
          <el-input :model-value="currentOffer?.['@id'] || '-'" disabled />
        </el-form-item>
        <el-form-item label="对端 ID">
          <el-input v-model="negotiationForm.counterPartyId" />
        </el-form-item>
        <el-form-item label="对端地址">
          <el-input v-model="negotiationForm.counterPartyAddress" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="dialogLoading" @click="submitNegotiation">发起协商</el-button>
      </template>
    </el-dialog>
  </div>
</template>
