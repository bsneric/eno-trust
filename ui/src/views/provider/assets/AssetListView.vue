<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import client from '../../../api/client'

const router = useRouter()
const store = useConnectorStore()
const assets = ref([])
const loading = ref(false)

async function fetchAssets() {
  loading.value = true
  try {
    const res = await client.post(`${store.baseUrl}/v4/assets/request`, {
      '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
      '@type': 'QuerySpec',
      limit: 100,
      offset: 0
    })
    assets.value = res.data || []
  } catch (e) {
    ElMessage.error('查询资产失败')
  } finally {
    loading.value = false
  }
}

async function removeAsset(id) {
  try {
    await ElMessageBox.confirm('确定删除该资产？', '确认')
    await client.delete(`${store.baseUrl}/v4/assets/${id}`)
    ElMessage.success('已删除')
    fetchAssets()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error('删除失败')
  }
}

onMounted(fetchAssets)
</script>

<template>
  <div>
    <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px;">
      <h2>资产管理</h2>
      <el-button type="primary" @click="router.push('/provider/assets/create')">
        <el-icon><Plus /></el-icon>创建资产
      </el-button>
    </div>

    <el-table :data="assets" v-loading="loading" stripe style="width: 100%">
      <el-table-column prop="@id" label="资产 ID" min-width="200" />
      <el-table-column label="名称" min-width="160">
        <template #default="{ row }">
          {{ row.properties?.name || '-' }}
        </template>
      </el-table-column>
      <el-table-column label="类型" width="120">
        <template #default="{ row }">
          {{ row.dataAddress?.type || '-' }}
        </template>
      </el-table-column>
      <el-table-column label="操作" width="160">
        <template #default="{ row }">
          <el-button size="small" @click="router.push(`/provider/assets/${row['@id']}/edit`)">编辑</el-button>
          <el-button size="small" type="danger" @click="removeAsset(row['@id'])">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>
