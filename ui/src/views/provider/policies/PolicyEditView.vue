<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import client from '../../../api/client'
import { fromOdrl, toOdrl } from '../../../utils/odrl'
import PolicyRuleEditor from './components/PolicyRuleEditor.vue'

const route = useRoute()
const router = useRouter()
const store = useConnectorStore()
const loading = ref(false)
const saving = ref(false)

const id = route.params.id
const model = ref({ permissions: [], prohibitions: [], obligations: [] })

async function submit() {
  saving.value = true
  try {
    // 更新接口为 PUT /v4/policydefinitions/{id}
    await client.put(`${store.baseUrl}/v4/policydefinitions/${id}`, toOdrl(id, model.value))
    ElMessage.success('更新成功')
    router.push('/provider/policies')
  } catch (e) {
    ElMessage.error('更新失败')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  loading.value = true
  try {
    const res = await client.get(`${store.baseUrl}/v4/policydefinitions/${id}`)
    model.value = fromOdrl(res.data.policy)
  } catch (e) {
    ElMessage.error('加载策略失败')
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div v-loading="loading">
    <h2>编辑策略</h2>
    <el-form label-width="120px" style="max-width: 760px; margin-top: 16px;">
      <el-form-item label="策略 ID">
        <el-input :model-value="id" disabled />
      </el-form-item>
      <el-form-item label="规则">
        <PolicyRuleEditor v-model="model" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="submit" :loading="saving">保存</el-button>
        <el-button @click="router.back()">取消</el-button>
      </el-form-item>
    </el-form>
  </div>
</template>
