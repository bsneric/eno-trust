<script setup>
import { ArrowRight } from '@element-plus/icons-vue'
import { useRouter, useRoute } from 'vue-router'
import { useConnectorStore } from '../stores/connector'
import { computed } from 'vue'

const router = useRouter()
const route = useRoute()
const store = useConnectorStore()

const pageTitle = computed(() => route.meta?.title || 'eno-trust')

function handleSelect(index) {
  router.push(index)
}

function onRoleChange(r) {
  store.switchRole(r)
  // 如果当前页面不在对应角色下，跳转到 dashboard
  const roles = route.meta?.role
  if (roles && roles !== r) {
    router.push('/dashboard')
  }
}
</script>

<template>
  <el-container style="height: 100vh">
    <!-- 侧边栏 -->
    <el-aside width="220px" class="app-aside">
      <div class="logo-area">
        <el-icon :size="24"><Connection /></el-icon>
        <span class="logo-text">eno-trust</span>
      </div>

      <el-radio-group
        :model-value="store.role"
        class="role-switch"
        size="small"
        @change="onRoleChange"
      >
        <el-radio-button value="provider">Provider</el-radio-button>
        <el-radio-button value="consumer">Consumer</el-radio-button>
      </el-radio-group>

      <el-menu
        :default-active="route.path"
        class="app-menu"
        @select="handleSelect"
      >
        <el-menu-item index="/dashboard">
          <el-icon><Odometer /></el-icon>
          <span>概览</span>
        </el-menu-item>

        <template v-for="group in store.menuGroups" :key="group.label">
          <el-divider class="menu-divider" />
          <div class="menu-group-label">{{ group.label }}</div>
          <el-menu-item
            v-for="item in group.items"
            :key="item.path"
            :index="item.path"
          >
            <el-icon><component :is="item.icon" /></el-icon>
            <span>{{ item.title }}</span>
          </el-menu-item>
        </template>

        <el-divider class="menu-divider" />
        <el-menu-item index="/settings">
          <el-icon><Setting /></el-icon>
          <span>连接配置</span>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <!-- 主区域 -->
    <el-container>
      <el-header class="app-header">
        <el-breadcrumb :separator-icon="ArrowRight">
          <el-breadcrumb-item :to="{ path: '/dashboard' }">首页</el-breadcrumb-item>
          <el-breadcrumb-item v-if="pageTitle !== '概览'">{{ pageTitle }}</el-breadcrumb-item>
        </el-breadcrumb>
      </el-header>

      <el-main class="app-main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.app-aside {
  background-color: #304156;
  display: flex;
  flex-direction: column;
  overflow-y: auto;
}

.logo-area {
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #fff;
  font-size: 18px;
  font-weight: 600;
}

.role-switch {
  display: flex;
  justify-content: center;
  margin: 0 12px 12px;
}

.role-switch .el-radio-button__inner {
  border-radius: 0;
}

.app-menu {
  border-right: none;
  background-color: transparent;
}

.app-menu .el-menu-item {
  color: #bfcbd9;
}

.app-menu .el-menu-item:hover,
.app-menu .el-menu-item.is-active {
  background-color: #1f2d3d;
  color: #fff;
}

.menu-divider {
  margin: 4px 12px;
  border-color: #3a4a5e;
}

.menu-group-label {
  padding: 4px 20px;
  font-size: 12px;
  color: #5e6d82;
  text-transform: uppercase;
  letter-spacing: 1px;
}

.app-header {
  background: #fff;
  border-bottom: 1px solid #e6e6e6;
  display: flex;
  align-items: center;
  padding: 0 20px;
}

.app-main {
  background-color: #f0f2f5;
  padding: 20px;
}
</style>
