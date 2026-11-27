import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  {
    path: '/',
    redirect: '/dashboard'
  },
  {
    path: '/dashboard',
    name: 'Dashboard',
    component: () => import('../views/dashboard/DashboardView.vue'),
    meta: { title: '概览', icon: 'Odometer' }
  },
  // Provider 端
  {
    path: '/provider/assets',
    name: 'AssetList',
    component: () => import('../views/provider/assets/AssetListView.vue'),
    meta: { title: '资产管理', icon: 'Box', role: 'provider' }
  },
  {
    path: '/provider/assets/create',
    name: 'AssetCreate',
    component: () => import('../views/provider/assets/AssetCreateView.vue'),
    meta: { title: '创建资产', role: 'provider' }
  },
  {
    path: '/provider/assets/:id/edit',
    name: 'AssetEdit',
    component: () => import('../views/provider/assets/AssetEditView.vue'),
    meta: { title: '编辑资产', role: 'provider' }
  },
  {
    path: '/provider/policies',
    name: 'PolicyList',
    component: () => import('../views/provider/policies/PolicyListView.vue'),
    meta: { title: '策略管理', icon: 'Document', role: 'provider' }
  },
  {
    path: '/provider/policies/create',
    name: 'PolicyCreate',
    component: () => import('../views/provider/policies/PolicyCreateView.vue'),
    meta: { title: '创建策略', role: 'provider' }
  },
  {
    path: '/provider/policies/:id/edit',
    name: 'PolicyEdit',
    component: () => import('../views/provider/policies/PolicyEditView.vue'),
    meta: { title: '编辑策略', role: 'provider' }
  },
  {
    path: '/provider/contract-definitions',
    name: 'ContractDefList',
    component: () => import('../views/provider/contract-definitions/ContractDefListView.vue'),
    meta: { title: '合约定义', icon: 'Connection', role: 'provider' }
  },
  {
    path: '/provider/contract-definitions/create',
    name: 'ContractDefCreate',
    component: () => import('../views/provider/contract-definitions/ContractDefCreateView.vue'),
    meta: { title: '创建合约定义', role: 'provider' }
  },
  {
    path: '/provider/contract-definitions/:id/edit',
    name: 'ContractDefEdit',
    component: () => import('../views/provider/contract-definitions/ContractDefEditView.vue'),
    meta: { title: '编辑合约定义', role: 'provider' }
  },
  // Consumer 端
  {
    path: '/consumer/catalog',
    name: 'Catalog',
    component: () => import('../views/consumer/catalog/CatalogView.vue'),
    meta: { title: '目录查询', icon: 'Search', role: 'consumer' }
  },
  {
    path: '/consumer/negotiations',
    name: 'NegotiationList',
    component: () => import('../views/consumer/negotiations/NegotiationListView.vue'),
    meta: { title: '合约协商', icon: 'ChatLineSquare', role: 'consumer' }
  },
  {
    path: '/consumer/negotiations/:id',
    name: 'NegotiationDetail',
    component: () => import('../views/consumer/negotiations/NegotiationDetailView.vue'),
    meta: { title: '协商详情', role: 'consumer' }
  },
  {
    path: '/consumer/transfer',
    name: 'TransferList',
    component: () => import('../views/consumer/transfer/TransferListView.vue'),
    meta: { title: '传输管理', icon: 'Upload', role: 'consumer' }
  },
  {
    path: '/consumer/transfer/:id',
    name: 'TransferDetail',
    component: () => import('../views/consumer/transfer/TransferDetailView.vue'),
    meta: { title: '传输详情', role: 'consumer' }
  },
  {
    path: '/consumer/contracts',
    name: 'ContractAgreementList',
    component: () => import('../views/consumer/contracts/ContractAgreementView.vue'),
    meta: { title: '合约协议', icon: 'List', role: 'consumer' }
  },
  // 国标接口（NDI—TR—2025—05）：两个角色都有，不按 role 过滤
  {
    path: '/gb/catalog',
    name: 'GbCatalog',
    component: () => import('../views/gb/catalog/GbCatalogView.vue'),
    meta: { title: '国标目录', icon: 'Search' }
  },
  {
    path: '/gb/audit',
    name: 'GbAudit',
    component: () => import('../views/gb/audit/GbAuditView.vue'),
    meta: { title: '审计日志', icon: 'Files' }
  },
  {
    path: '/gb/security',
    name: 'GbSecurity',
    component: () => import('../views/gb/security/GbSecurityView.vue'),
    meta: { title: '权限与 ACL', icon: 'Lock' }
  },
  {
    path: '/gb/identity',
    name: 'GbIdentity',
    component: () => import('../views/gb/identity/GbIdentityView.vue'),
    meta: { title: '身份注册', icon: 'Postcard' }
  },
  // 设置
  {
    path: '/settings',
    name: 'Settings',
    component: () => import('../views/SettingsView.vue'),
    meta: { title: '连接配置', icon: 'Setting' }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

export default router
