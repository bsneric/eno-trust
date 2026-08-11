<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import client from '../../../api/client'
import { shortOperand } from '../../../utils/odrl'
import { useCatalog } from '../../../composables/useCatalog'

const router = useRouter()
const store = useConnectorStore()
const policies = ref([])
const loading = ref(false)

const { load, label } = useCatalog()

async function fetchPolicies() {
  loading.value = true
  try {
    const res = await client.post(`${store.baseUrl}/v4/policydefinitions/request`, {
      '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
      '@type': 'QuerySpec',
      limit: 100,
      offset: 0
    })
    policies.value = res.data || []
  } catch (e) {
    ElMessage.error('查询策略失败')
  } finally {
    loading.value = false
  }
}

async function removePolicy(id) {
  try {
    await ElMessageBox.confirm('确定删除该策略？', '确认')
    await client.delete(`${store.baseUrl}/v4/policydefinitions/${id}`)
    ElMessage.success('已删除')
    fetchPolicies()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error('删除失败')
  }
}

function summarize(row) {
  const p = row.policy || {}
  const rules = [...(p.permission || []), ...(p.prohibition || []), ...(p.obligation || [])]
  if (!rules.length) return '无限制'
  return rules
    .map((r) => {
      const raw = r.constraints || r.constraint || []
      const cs = Array.isArray(raw) ? raw : [raw]
      const desc = cs
        .map((c) => label(shortOperand(c?.leftOperand)))
        .filter(Boolean)
        .join('、')
      return desc ? `${r.action || '?'}（${desc}）` : r.action || '?'
    })
    .join('；')
}

onMounted(() => {
  fetchPolicies()
  load()
})
</script>

<template>
  <div>
    <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px;">
      <h2>策略管理</h2>
      <el-button type="primary" @click="router.push('/provider/policies/create')">
        <el-icon><Plus /></el-icon>创建策略
      </el-button>
    </div>
    <el-table :data="policies" v-loading="loading" stripe style="width: 100%">
      <el-table-column prop="@id" label="策略 ID" min-width="200" />
      <el-table-column label="规则摘要" min-width="260">
        <template #default="{ row }">{{ summarize(row) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="160">
        <template #default="{ row }">
          <el-button size="small" @click="router.push(`/provider/policies/${row['@id']}/edit`)">编辑</el-button>
          <el-button size="small" type="danger" @click="removePolicy(row['@id'])">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>
