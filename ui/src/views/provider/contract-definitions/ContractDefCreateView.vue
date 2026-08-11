<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import client from '../../../api/client'

const router = useRouter()
const store = useConnectorStore()
const saving = ref(false)
const policies = ref([])

const form = ref({
  '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
  '@type': 'ContractDefinition',
  '@id': '',
  accessPolicyId: '',
  contractPolicyId: '',
  assetsSelector: []
})

async function loadPolicies() {
  try {
    const res = await client.post(`${store.baseUrl}/v4/policydefinitions/request`, {
      '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
      '@type': 'QuerySpec',
      limit: 100,
      offset: 0
    })
    policies.value = (res.data || []).map(p => p['@id'])
  } catch (_e) {
    // ignore
  }
}

async function submit() {
  if (!form.value['@id'] || !form.value.accessPolicyId || !form.value.contractPolicyId) {
    ElMessage.warning('请填写必填字段')
    return
  }
  saving.value = true
  try {
    await client.post(`${store.baseUrl}/v4/contractdefinitions`, form.value)
    ElMessage.success('创建成功')
    router.push('/provider/contract-definitions')
  } catch (e) {
    ElMessage.error('创建失败')
  } finally {
    saving.value = false
  }
}

onMounted(loadPolicies)
</script>

<template>
  <div>
    <h2>创建合约定义</h2>
    <el-form :model="form" label-width="140px" style="max-width: 700px; margin-top: 16px;">
      <el-form-item label="合约定义 ID" required>
        <el-input v-model="form['@id']" placeholder="唯一标识" />
      </el-form-item>
      <el-form-item label="访问策略" required>
        <el-select v-model="form.accessPolicyId" filterable allow-create style="width: 100%">
          <el-option v-for="p in policies" :key="p" :label="p" :value="p" />
        </el-select>
      </el-form-item>
      <el-form-item label="合约策略" required>
        <el-select v-model="form.contractPolicyId" filterable allow-create style="width: 100%">
          <el-option v-for="p in policies" :key="p" :label="p" :value="p" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="submit" :loading="saving">创建</el-button>
        <el-button @click="router.back()">取消</el-button>
      </el-form-item>
    </el-form>
  </div>
</template>
