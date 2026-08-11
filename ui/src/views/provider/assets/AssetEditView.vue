<script setup>
import { ref, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConnectorStore } from '../../../stores/connector'
import client from '../../../api/client'

const route = useRoute()
const router = useRouter()
const store = useConnectorStore()
const loading = ref(false)
const saving = ref(false)
const assetId = route.params.id
const showOauth = ref([])

const form = ref({
  '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
  '@type': 'Asset',
  '@id': '',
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
    if (!form.value.dataAddress.path) {
      form.value.dataAddress.path = ''
    }
  } else {
    delete form.value.dataAddress.path
    if (!form.value.dataAddress.baseUrl) {
      form.value.dataAddress.baseUrl = ''
    }
  }
})

async function loadAsset() {
  loading.value = true
  try {
    const res = await client.get(`${store.baseUrl}/v4/assets/${assetId}`)
    const asset = res.data
    const da = asset.dataAddress || {}
    form.value['@id'] = asset['@id'] || assetId
    form.value.properties = {
      name: asset.properties?.name || '',
      description: asset.properties?.description || '',
      contenttype: asset.properties?.contenttype || 'application/json'
    }
    // 根据返回的 dataAddress.type 重建表单
    if (da.type === 'File') {
      form.value.dataAddress = {
        type: 'File',
        path: da.path || ''
      }
    } else {
      form.value.dataAddress = {
        type: da.type || 'HttpData',
        baseUrl: da.baseUrl || da['https://w3id.org/edc/v0.0.1/ns/baseUrl'] || ''
      }
      // OAuth2 属性
      if (da['oauth2:clientId']) form.value.dataAddress['oauth2:clientId'] = da['oauth2:clientId']
      if (da['oauth2:tokenUrl']) form.value.dataAddress['oauth2:tokenUrl'] = da['oauth2:tokenUrl']
      if (da['oauth2:clientSecretKey']) form.value.dataAddress['oauth2:clientSecretKey'] = da['oauth2:clientSecretKey']
      if (da['oauth2:scope']) form.value.dataAddress['oauth2:scope'] = da['oauth2:scope']
    }
  } catch (e) {
    ElMessage.error('加载资产失败')
  } finally {
    loading.value = false
  }
}

async function submit() {
  saving.value = true
  try {
    const body = JSON.parse(JSON.stringify(form.value))
    await client.put(`${store.baseUrl}/v4/assets`, body)
    ElMessage.success('更新成功')
    router.push('/provider/assets')
  } catch (e) {
    ElMessage.error('更新失败')
  } finally {
    saving.value = false
  }
}

onMounted(loadAsset)
</script>

<template>
  <div v-loading="loading">
    <h2>编辑资产</h2>
    <el-form :model="form" label-width="120px" style="max-width: 700px; margin-top: 16px;">
      <el-form-item label="资产 ID">
        <el-input :model-value="form['@id']" disabled />
      </el-form-item>
      <el-form-item label="名称" required>
        <el-input v-model="form.properties.name" />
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

      <template v-if="form.dataAddress.type === 'HttpData'">
        <el-form-item label="数据源 URL" required>
          <el-input v-model="form.dataAddress.baseUrl" />
        </el-form-item>
        <el-collapse v-model="showOauth" style="margin-bottom: 16px;">
          <el-collapse-item title="OAuth2 认证（可选）" name="oauth">
            <el-form-item label="Client ID">
              <el-input v-model="form.dataAddress['oauth2:clientId']" />
            </el-form-item>
            <el-form-item label="Token URL">
              <el-input v-model="form.dataAddress['oauth2:tokenUrl']" />
            </el-form-item>
            <el-form-item label="密钥别名">
              <el-input v-model="form.dataAddress['oauth2:clientSecretKey']" />
            </el-form-item>
            <el-form-item label="Scope">
              <el-input v-model="form.dataAddress['oauth2:scope']" />
            </el-form-item>
          </el-collapse-item>
        </el-collapse>
      </template>

      <template v-if="form.dataAddress.type === 'File'">
        <el-form-item label="文件路径" required>
          <el-input v-model="form.dataAddress.path" />
        </el-form-item>
      </template>

      <el-form-item>
        <el-button type="primary" @click="submit" :loading="saving">保存</el-button>
        <el-button @click="router.back()">取消</el-button>
      </el-form-item>
    </el-form>
  </div>
</template>
