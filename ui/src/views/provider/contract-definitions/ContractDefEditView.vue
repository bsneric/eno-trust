<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import client from '../../../api/client'

const route = useRoute()
const router = useRouter()
const store = useConnectorStore()
const loading = ref(false)
const saving = ref(false)

const form = ref({
  '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
  '@type': 'ContractDefinition',
  '@id': route.params.id,
  accessPolicyId: '',
  contractPolicyId: '',
  assetsSelector: []
})

async function loadItem() {
  loading.value = true
  try {
    const res = await client.get(`${store.baseUrl}/v4/contractdefinitions/${route.params.id}`)
    const d = res.data
    form.value.accessPolicyId = d.accessPolicyId || ''
    form.value.contractPolicyId = d.contractPolicyId || ''
  } catch (e) {
    ElMessage.error('加载合约定义失败')
  } finally {
    loading.value = false
  }
}

async function submit() {
  saving.value = true
  try {
    await client.put(`${store.baseUrl}/v4/contractdefinitions`, form.value)
    ElMessage.success('更新成功')
    router.push('/provider/contract-definitions')
  } catch (e) {
    ElMessage.error('更新失败')
  } finally {
    saving.value = false
  }
}

onMounted(loadItem)
</script>

<template>
  <div v-loading="loading">
    <h2>编辑合约定义</h2>
    <el-form :model="form" label-width="140px" style="max-width: 700px; margin-top: 16px;">
      <el-form-item label="合约定义 ID">
        <el-input :model-value="form['@id']" disabled />
      </el-form-item>
      <el-form-item label="访问策略" required>
        <el-input v-model="form.accessPolicyId" />
      </el-form-item>
      <el-form-item label="合约策略" required>
        <el-input v-model="form.contractPolicyId" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="submit" :loading="saving">保存</el-button>
        <el-button @click="router.back()">取消</el-button>
      </el-form-item>
    </el-form>
  </div>
</template>
