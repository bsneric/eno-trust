import { defineStore } from 'pinia'
import { ref, computed, watch } from 'vue'

export const useConnectorStore = defineStore('connector', () => {
  const role = ref('provider')

  const providerUrl = ref('/api/provider')
  const consumerUrl = ref('/api/consumer')

  const baseUrl = computed(() =>
    role.value === 'provider' ? providerUrl.value : consumerUrl.value
  )

  // 国标接口在连接器的业务端口（19191 / 29191），不走 management 端口，
  // 所以单独一套基地址；前缀在 vite/nginx 里各自反代到对应实例。
  const gbBase = computed(() =>
    role.value === 'provider' ? '/api/gb-provider' : '/api/gb-consumer'
  )

  // 运维令牌（SEC-04 角色分离用）。只存浏览器本地，不进代码、不进配置。
  const stored = (() => {
    try {
      return JSON.parse(localStorage.getItem('gb-operator') || '{}')
    } catch {
      return {}
    }
  })()
  const operatorId = ref(stored.operatorId || '')
  const operatorToken = ref(stored.operatorToken || '')

  watch([operatorId, operatorToken], () => {
    localStorage.setItem('gb-operator', JSON.stringify({
      operatorId: operatorId.value,
      operatorToken: operatorToken.value
    }))
  })

  function setOperator(id, token) {
    operatorId.value = id
    operatorToken.value = token
  }

  function switchRole(r) {
    role.value = r
  }

  // 侧边栏菜单定义
  const menuGroups = computed(() => [
    {
      label: 'Provider',
      items: [
        { path: '/provider/assets', title: '资产管理', icon: 'Box' },
        { path: '/provider/policies', title: '策略管理', icon: 'Document' },
        { path: '/provider/contract-definitions', title: '合约定义', icon: 'Connection' }
      ]
    },
    {
      label: 'Consumer',
      items: [
        { path: '/consumer/catalog', title: '目录查询', icon: 'Search' },
        { path: '/consumer/negotiations', title: '合约协商', icon: 'ChatLineSquare' },
        { path: '/consumer/transfer', title: '传输管理', icon: 'Upload' },
        { path: '/consumer/contracts', title: '合约协议', icon: 'List' }
      ]
    },
    {
      // 国标接口两个角色都有：提供方对外提供服务，消费方同样要能查目录、看审计、管身份
      label: '国标（NDI—TR—2025—05）',
      items: [
        { path: '/gb/catalog', title: '国标目录', icon: 'Search' },
        { path: '/gb/audit', title: '审计日志', icon: 'Files' },
        { path: '/gb/security', title: '权限与 ACL', icon: 'Lock' },
        { path: '/gb/identity', title: '身份注册', icon: 'Postcard' }
      ]
    }
  ])

  return {
    role,
    baseUrl,
    gbBase,
    operatorId,
    operatorToken,
    setOperator,
    switchRole,
    menuGroups
  }
})
