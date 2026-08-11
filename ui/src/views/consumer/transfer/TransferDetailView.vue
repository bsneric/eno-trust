<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import { getEdr } from '../../../api/consumer/edr'
import client from '../../../api/client'

const route = useRoute()
const router = useRouter()
const store = useConnectorStore()
const item = ref(null)
const loading = ref(false)
const edr = ref(null)
const edrLoading = ref(false)

async function loadDetail() {
  loading.value = true
  try {
    const res = await client.get(`${store.baseUrl}/v4/transferprocesses/${route.params.id}`)
    item.value = res.data
  } catch (e) {
    ElMessage.error('加载传输详情失败')
  } finally {
    loading.value = false
  }
}

async function loadEdr() {
  edrLoading.value = true
  try {
    const res = await getEdr(route.params.id)
    edr.value = res.data
  } catch (e) {
    ElMessage.error('暂无 EDR（传输可能未成功或尚未生成令牌）')
  } finally {
    edrLoading.value = false
  }
}

function copy(text) {
  navigator.clipboard?.writeText(text).then(() => ElMessage.success('已复制'))
}

onMounted(loadDetail)
</script>

<template>
  <div v-loading="loading">
    <h2>传输详情</h2>
    <el-descriptions v-if="item" :column="1" border style="margin-top: 16px;">
      <el-descriptions-item label="传输 ID">{{ item['@id'] }}</el-descriptions-item>
      <el-descriptions-item label="状态">
        <el-tag :type="item.state === 'COMPLETED' ? 'success' : item.state === 'TERMINATED' ? 'danger' : item.state === 'STARTED' ? 'primary' : 'warning'">
          {{ item.state }}
        </el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="传输类型">{{ item.transferType || '-' }}</el-descriptions-item>
      <el-descriptions-item label="协议 ID">{{ item.contractId || '-' }}</el-descriptions-item>
      <el-descriptions-item label="创建时间">{{ item.createdAt ? new Date(item.createdAt).toLocaleString() : '-' }}</el-descriptions-item>
    </el-descriptions>

    <div v-if="item" style="margin-top: 16px;">
      <el-button @click="loadEdr" :loading="edrLoading">查看 EDR</el-button>
    </div>

    <div v-if="edr" style="margin-top: 16px;">
      <el-divider content-position="left">EDR（数据访问令牌）</el-divider>
      <el-descriptions :column="1" border>
        <el-descriptions-item label="端点">
          <span style="margin-right: 8px;">{{ edr.endpoint || '-' }}</span>
          <el-button v-if="edr.endpoint" link type="primary" @click="copy(edr.endpoint)">复制</el-button>
        </el-descriptions-item>
        <el-descriptions-item label="认证类型">{{ edr.authType || '-' }}</el-descriptions-item>
        <el-descriptions-item label="令牌">
          <span style="word-break: break-all; margin-right: 8px;">{{ edr.authorization || '-' }}</span>
          <el-button v-if="edr.authorization" link type="primary" @click="copy(edr.authorization)">复制</el-button>
        </el-descriptions-item>
      </el-descriptions>

      <div v-if="edr.endpoint && edr.authorization" style="margin-top: 12px;">
        <el-alert type="info" :closable="false">
          <template #title>
            浏览器无法直接拉取数据（EDC 数据平面 public API 未开 CORS），请用 curl 拉取：
          </template>
          <code style="display: block; margin-top: 6px; white-space: pre-wrap;">curl -H "Authorization: bearer {{ edr.authorization }}" {{ edr.endpoint }}/</code>
        </el-alert>
      </div>
    </div>

    <el-button style="margin-top: 16px;" @click="router.back()">返回</el-button>
  </div>
</template>
