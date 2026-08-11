<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import client from '../../../api/client'

const router = useRouter()
const store = useConnectorStore()
const items = ref([])
const loading = ref(false)

async function fetchList() {
  loading.value = true
  try {
    const res = await client.post(`${store.baseUrl}/v4/contractnegotiations/request`, {
      '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
      '@type': 'QuerySpec',
      limit: 100,
      offset: 0
    })
    items.value = res.data || []
  } catch (e) {
    ElMessage.error('查询协商列表失败')
  } finally {
    loading.value = false
  }
}

onMounted(fetchList)

// EDC ContractNegotiationStates：终态用实色，进行中用 warning
function stateType(state) {
  if (state === 'FINALIZED') return 'success'
  if (state === 'TERMINATED') return 'danger'
  return 'warning'
}

function formatTime(ts) {
  return ts ? new Date(ts).toLocaleString() : '-'
}
</script>

<template>
  <div>
    <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px;">
      <h2>合约协商</h2>
      <el-button @click="fetchList" :loading="loading">
        <el-icon><Refresh /></el-icon>刷新
      </el-button>
    </div>
    <el-table :data="items" v-loading="loading" stripe style="width: 100%">
      <el-table-column prop="@id" label="协商 ID" min-width="200" />
      <el-table-column prop="state" label="状态" width="120">
        <template #default="{ row }">
          <el-tag :type="stateType(row.state)">
            {{ row.state || '-' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" min-width="170">
        <template #default="{ row }">
          {{ formatTime(row.createdAt) }}
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button size="small" @click="router.push(`/consumer/negotiations/${row['@id']}`)">详情</el-button>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>
