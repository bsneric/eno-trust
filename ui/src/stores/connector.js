import { defineStore } from 'pinia'
import { ref, computed } from 'vue'

export const useConnectorStore = defineStore('connector', () => {
  const role = ref('provider')

  const providerUrl = ref('/api/provider')
  const consumerUrl = ref('/api/consumer')

  const baseUrl = computed(() =>
    role.value === 'provider' ? providerUrl.value : consumerUrl.value
  )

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
    }
  ])

  return { role, baseUrl, switchRole, menuGroups }
})
