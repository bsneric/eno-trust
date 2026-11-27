<script setup>
import { computed } from 'vue'
import { useConnectorStore } from '../../../stores/connector'

/**
 * 运维令牌栏（SEC-04 角色分离）。
 *
 * 只把令牌存在浏览器本地（localStorage），不发往服务端以外的地方；
 * 页面上给出演示令牌快捷项，是为了让"换个角色再试一次"这件事能一键做，
 * 不是因为这东西该进代码——生产必须用 scripts/gen-operator-token.sh 换掉。
 */
const store = useConnectorStore()

const presets = computed(() => {
  const p = store.role === 'provider'
  return [
    { label: '管理员', id: p ? 'ops-admin' : 'consumer-admin', token: p ? 'admin-token-demo' : 'consumer-admin-token-demo' },
    { label: '运营员', id: p ? 'ops-operator' : 'consumer-operator', token: p ? 'operator-token-demo' : 'consumer-operator-token-demo' },
    { label: '审计员', id: p ? 'ops-auditor' : 'consumer-auditor', token: p ? 'auditor-token-demo' : 'consumer-auditor-token-demo' }
  ]
})

function apply(p) {
  store.setOperator(p.id, p.token)
}
</script>

<template>
  <el-card shadow="never" class="operator-bar">
    <div class="row">
      <span class="label">运维令牌</span>
      <el-input :model-value="store.operatorId" placeholder="operatorId"
                style="width: 170px" size="small"
                @update:model-value="(v) => store.setOperator(v, store.operatorToken)" />
      <el-input :model-value="store.operatorToken" placeholder="token（只在本地保存）"
                style="width: 220px" size="small" show-password
                @update:model-value="(v) => store.setOperator(store.operatorId, v)" />
      <span class="label">演示令牌</span>
      <el-button v-for="p in presets" :key="p.id" size="small" @click="apply(p)">{{ p.label }}</el-button>
      <el-button size="small" @click="store.setOperator('', '')">清空</el-button>
    </div>
    <div class="hint">
      角色矩阵写在代码里（改配置不能给自己加权限）：管理员管身份与 ACL、运营员只能触发上报、
      审计员只能读日志。管理员看不了日志、审计员删不了日志，这是故意设计的。
    </div>
  </el-card>
</template>

<style scoped>
.operator-bar { margin-bottom: 12px; }
.row { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
.label { font-size: 12px; color: #909399; }
.hint { margin-top: 8px; font-size: 12px; color: #909399; line-height: 1.6; }
</style>
