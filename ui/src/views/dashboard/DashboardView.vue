<script setup>
import { useConnectorStore } from '../../stores/connector'
const store = useConnectorStore()
</script>

<template>
  <div>
    <h2>概览</h2>
    <p style="color: #909399; margin-top: 8px;">当前角色：{{ store.role === 'provider' ? 'Provider' : 'Consumer' }}</p>
  </div>
</template>
