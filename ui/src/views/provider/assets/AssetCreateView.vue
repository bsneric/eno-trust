<script setup>
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import client from '../../../api/client'

const router = useRouter()
const store = useConnectorStore()
const saving = ref(false)
const showOauth = ref([])

const form = ref({
  '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
  '@type': 'Asset',
  properties: {
    name: '',
    description: '',
    contenttype: 'application/json'
  },
  dataAddress: {
    type: 'HttpData',
    baseUrl: ''
  }
})

// 切换地址类型时清理无关字段
watch(() => form.value.dataAddress.type, (newType) => {
  if (newType === 'File') {
    delete form.value.dataAddress.baseUrl
    delete form.value.dataAddress['oauth2:clientId']
    delete form.value.dataAddress['oauth2:tokenUrl']
    delete form.value.dataAddress['oauth2:clientSecretKey']
    delete form.value.dataAddress['oauth2:scope']
    form.value.dataAddress.path = ''
  } else {
    delete form.value.dataAddress.path
    form.value.dataAddress.baseUrl = ''
  }
})

async function submit() {
  if (!form.value.properties.name) {
    ElMessage.warning('请输入资产名称')
    return
  }
  const da = form.value.dataAddress
  if (da.type === 'HttpData' && !da.baseUrl) {
    ElMessage.warning('请输入数据源 URL')
    return
  }
  if (da.type === 'File' && !da.path) {
    ElMessage.warning('请输入文件路径')
    return
  }
  saving.value = true
  try {
    const body = JSON.parse(JSON.stringify(form.value))
    const res = await client.post(`${store.baseUrl}/v4/assets`, body)
    const assetId = res.data?.['@id'] || res.data?.id || ''
    ElMessage.success(`创建成功${assetId ? '，资产 ID: ' + assetId : ''}`)
    router.push('/provider/assets')
  } catch (e) {
    const detail = e.response?.data?.[0]?.message || ''
    ElMessage.error('创建失败' + (detail ? ': ' + detail : ''))
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div>
    <h2>创建资产</h2>
    <el-form :model="form" label-width="120px" style="max-width: 700px; margin-top: 16px;">
      <el-form-item label="名称" required>
        <el-input v-model="form.properties.name" placeholder="资产名称" />
      </el-form-item>
      <el-form-item label="描述">
        <el-input v-model="form.properties.description" type="textarea" :rows="2" />
      </el-form-item>
      <el-divider>数据地址</el-divider>
      <el-form-item label="地址类型">
        <el-select v-model="form.dataAddress.type">
          <el-option label="HttpData" value="HttpData" />
          <el-option label="File" value="File" />
        </el-select>
      </el-form-item>

      <!-- HttpData 字段 -->
      <template v-if="form.dataAddress.type === 'HttpData'">
        <el-form-item label="数据源 URL" required>
          <el-input v-model="form.dataAddress.baseUrl" placeholder="https://example.com/api/data" />
        </el-form-item>
        <el-collapse v-model="showOauth" style="margin-bottom: 16px;">
          <el-collapse-item title="OAuth2 认证（可选）" name="oauth">
            <el-form-item label="Client ID">
              <el-input v-model="form.dataAddress['oauth2:clientId']" placeholder="oauth2:clientId" />
            </el-form-item>
            <el-form-item label="Token URL">
              <el-input v-model="form.dataAddress['oauth2:tokenUrl']" placeholder="https://idp.example.com/oauth2/token" />
            </el-form-item>
            <el-form-item label="密钥别名">
              <el-input v-model="form.dataAddress['oauth2:clientSecretKey']" placeholder="Vault 中的密钥别名" />
            </el-form-item>
            <el-form-item label="Scope">
              <el-input v-model="form.dataAddress['oauth2:scope']" placeholder="可选，如 read" />
            </el-form-item>
          </el-collapse-item>
        </el-collapse>
      </template>

      <!-- File 字段 -->
      <template v-if="form.dataAddress.type === 'File'">
        <el-form-item label="文件路径" required>
          <el-input v-model="form.dataAddress.path" placeholder="/data/files/sample.txt" />
        </el-form-item>
      </template>

      <el-form-item>
        <el-button type="primary" @click="submit" :loading="saving">创建</el-button>
        <el-button @click="router.back()">取消</el-button>
      </el-form-item>
    </el-form>
  </div>
</template>
