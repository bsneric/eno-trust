<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import { startTransfer } from '../../../api/consumer/transfer'
import client from '../../../api/client'

const router = useRouter()
const store = useConnectorStore()
const items = ref([])
const loading = ref(false)
const dialogVisible = ref(false)
const dialogLoading = ref(false)
const current = ref(null)
const transferForm = ref({
  counterPartyAddress: 'http://localhost:19194/protocol/2025-1'
})

async function fetchList() {
  loading.value = true
  try {
    const res = await client.post(`${store.baseUrl}/v4/contractagreements/request`, {
      '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
      '@type': 'QuerySpec',
      limit: 100,
      offset: 0
    })
    items.value = res.data || []
  } catch (e) {
    ElMessage.error('查询合约协议失败')
  } finally {
    loading.value = false
  }
}

function openTransfer(row) {
  current.value = row
  transferForm.value.counterPartyAddress = 'http://localhost:19194/protocol/2025-1'
  dialogVisible.value = true
}

async function submitTransfer() {
  dialogLoading.value = true
  try {
    // Consumer Pull 模式：无需 dataDestination，传输成功后 EDR 入缓存。
    // 注意 v4 接口的类型是 TransferRequest（TransferRequestDto 是 v3 的，提交会被拒）
    await startTransfer({
      '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
      '@type': 'TransferRequest',
      connectorId: 'provider',
      counterPartyAddress: transferForm.value.counterPartyAddress,
      contractId: current.value['@id'],
      protocol: 'dataspace-protocol-http:2025-1',
      transferType: 'HttpData-PULL'
    })
    ElMessage.success('已发起传输')
    dialogVisible.value = false
    router.push('/consumer/transfer')
  } catch (e) {
    ElMessage.error(`发起传输失败：${e?.response?.data?.message || '未知错误'}`)
  } finally {
    dialogLoading.value = false
  }
}

onMounted(fetchList)
</script>

<template>
  <div>
    <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px;">
      <h2>合约协议</h2>
      <el-button @click="fetchList" :loading="loading">
        <el-icon><Refresh /></el-icon>刷新
      </el-button>
    </div>
    <el-table :data="items" v-loading="loading" stripe style="width: 100%">
      <el-table-column prop="@id" label="协议 ID" min-width="200" />
      <el-table-column prop="assetId" label="资产 ID" min-width="200" />
      <el-table-column prop="providerId" label="提供方" width="140" />
      <el-table-column prop="consumerId" label="消费方" width="140" />
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button size="small" type="primary" @click="openTransfer(row)">发起传输</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" title="发起传输" width="480px">
      <el-form :model="transferForm" label-width="140px">
        <el-form-item label="协议 ID">
          <el-input :model-value="current?.['@id']" disabled />
        </el-form-item>
        <el-form-item label="资产 ID">
          <el-input :model-value="current?.assetId" disabled />
        </el-form-item>
        <el-form-item label="传输类型">
          <el-input model-value="HttpData-PULL（消费者拉取）" disabled />
        </el-form-item>
        <el-form-item label="对端地址">
          <el-input v-model="transferForm.counterPartyAddress" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="dialogLoading" @click="submitTransfer">发起传输</el-button>
      </template>
    </el-dialog>
  </div>
</template>
