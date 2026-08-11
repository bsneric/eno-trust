<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import client from '../../../api/client'

const route = useRoute()
const router = useRouter()
const store = useConnectorStore()
const item = ref(null)
const loading = ref(false)

async function loadDetail() {
  loading.value = true
  try {
    const res = await client.get(`${store.baseUrl}/v4/contractnegotiations/${route.params.id}`)
    item.value = res.data
  } catch (e) {
    ElMessage.error('加载协商详情失败')
  } finally {
    loading.value = false
  }
}

onMounted(loadDetail)
</script>

<template>
  <div v-loading="loading">
    <h2>协商详情</h2>
    <el-descriptions v-if="item" :column="1" border style="margin-top: 16px;">
      <el-descriptions-item label="协商 ID">{{ item['@id'] }}</el-descriptions-item>
      <el-descriptions-item label="状态">
        <el-tag :type="item.state === 'FINALIZED' ? 'success' : item.state === 'TERMINATED' ? 'danger' : 'warning'">
          {{ item.state }}
        </el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="对端地址">{{ item.counterPartyAddress || '-' }}</el-descriptions-item>
      <el-descriptions-item label="创建时间">{{ item.createdAt ? new Date(item.createdAt).toLocaleString() : '-' }}</el-descriptions-item>
      <el-descriptions-item label="协议 ID">{{ item.contractAgreementId || '-' }}</el-descriptions-item>
      <el-descriptions-item label="失败原因" v-if="item.errorDetail">
        <span style="color: #f56c6c;">{{ item.errorDetail }}</span>
      </el-descriptions-item>
    </el-descriptions>
    <el-button style="margin-top: 16px;" @click="router.back()">返回</el-button>
  </div>
</template>
