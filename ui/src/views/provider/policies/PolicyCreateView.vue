<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import client from '../../../api/client'
import { emptyModel, toOdrl } from '../../../utils/odrl'
import PolicyRuleEditor from './components/PolicyRuleEditor.vue'

const router = useRouter()
const store = useConnectorStore()
const saving = ref(false)

const form = reactive({ id: '' })
const model = ref(emptyModel())

function validate() {
  if (!form.id.trim()) {
    ElMessage.warning('请输入策略 ID')
    return false
  }
  for (const key of ['permissions', 'prohibitions', 'obligations']) {
    for (const rule of model.value[key]) {
      if (!rule.action) {
        ElMessage.warning('规则的动作不能为空')
        return false
      }
      for (const c of rule.constraints) {
        if (!c.operand || !c.value) {
          ElMessage.warning('约束的维度或期望值不能为空')
          return false
        }
      }
    }
  }
  return true
}

async function submit() {
  if (!validate()) return
  saving.value = true
  try {
    await client.post(`${store.baseUrl}/v4/policydefinitions`, toOdrl(form.id.trim(), model.value))
    ElMessage.success('创建成功')
    router.push('/provider/policies')
  } catch (e) {
    ElMessage.error('创建失败')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div>
    <h2>创建策略</h2>
    <el-form :model="form" label-width="120px" style="max-width: 760px; margin-top: 16px;">
      <el-form-item label="策略 ID" required>
        <el-input v-model="form.id" placeholder="唯一标识，如 my-policy-001" />
      </el-form-item>
      <el-form-item label="规则">
        <PolicyRuleEditor v-model="model" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="submit" :loading="saving">创建</el-button>
        <el-button @click="router.back()">取消</el-button>
      </el-form-item>
    </el-form>
  </div>
</template>
