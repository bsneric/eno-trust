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
    const res = await client.post(`${store.baseUrl}/v4/contractdefinitions/request`, {
      '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
      '@type': 'QuerySpec',
      limit: 100,
      offset: 0
    })
    items.value = res.data || []
  } catch (e) {
    ElMessage.error('查询合约定义失败')
  } finally {
    loading.value = false
  }
}

async function removeItem(id) {
  try {
    await ElMessageBox.confirm('确定删除该合约定义？', '确认')
    await client.delete(`${store.baseUrl}/v4/contractdefinitions/${id}`)
    ElMessage.success('已删除')
    fetchList()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error('删除失败')
  }
}

onMounted(fetchList)
</script>

<template>
  <div>
    <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px;">
      <h2>合约定义</h2>
      <el-button type="primary" @click="router.push('/provider/contract-definitions/create')">
        <el-icon><Plus /></el-icon>创建合约定义
      </el-button>
    </div>
    <el-table :data="items" v-loading="loading" stripe style="width: 100%">
      <el-table-column prop="@id" label="合约 ID" min-width="200" />
      <el-table-column prop="accessPolicyId" label="访问策略" width="180" />
      <el-table-column prop="contractPolicyId" label="合约策略" width="180" />
      <el-table-column label="操作" width="160">
        <template #default="{ row }">
          <el-button size="small" @click="router.push(`/provider/contract-definitions/${row['@id']}/edit`)">编辑</el-button>
          <el-button size="small" type="danger" @click="removeItem(row['@id'])">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>
