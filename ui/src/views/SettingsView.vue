<script setup>
import { useConnectorStore } from '../stores/connector'
import { ref } from 'vue'

const store = useConnectorStore()
const localRole = ref(store.role)

function apply() {
  store.switchRole(localRole.value)
}
</script>

<template>
  <div>
    <h2>连接配置</h2>
    <el-form label-width="140px" style="max-width: 500px; margin-top: 16px;">
      <el-form-item label="当前角色">
        <el-radio-group v-model="localRole" @change="apply">
          <el-radio-button value="provider">Provider</el-radio-button>
          <el-radio-button value="consumer">Consumer</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="Provider API">
        <el-input :model-value="store.providerUrl" disabled />
      </el-form-item>
      <el-form-item label="Consumer API">
        <el-input :model-value="store.consumerUrl" disabled />
      </el-form-item>
    </el-form>
  </div>
</template>
