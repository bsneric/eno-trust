<script setup>
import { computed } from 'vue'
import { useCatalog } from '../../../../composables/useCatalog'

const props = defineProps({
  constraint: { type: Object, required: true },
  operands: { type: Array, default: () => [] }
})

const emit = defineEmits(['remove'])

const { label } = useCatalog()

// P1 只支持标量运算符 eq/neq。in（多值）在 EDC 0.17 管理 API 里数组 rightOperand 序列化有缺陷，
// 往返会损坏，推迟支持；等升级 EDC 或换表达方式再放开。
const operatorOptions = [
  { value: 'eq', label: '等于' },
  { value: 'neq', label: '不等于' }
]

const valueText = computed({
  get() {
    return props.constraint.value ?? ''
  },
  set(v) {
    props.constraint.value = v
  }
})
</script>

<template>
  <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap;">
    <el-select v-model="constraint.operand" placeholder="约束维度" filterable style="width: 180px">
      <el-option v-for="op in operands" :key="op.key" :label="label(op.key)" :value="op.key" />
    </el-select>
    <el-select v-model="constraint.operator" placeholder="比较方式" style="width: 130px">
      <el-option v-for="op in operatorOptions" :key="op.value" :label="op.label" :value="op.value" />
    </el-select>
    <el-input
      v-model="valueText"
      :placeholder="constraint.operator === 'in' ? '多个值用逗号分隔' : '期望值'"
      style="width: 220px"
    />
    <el-button type="danger" link @click="emit('remove')">删除</el-button>
  </div>
</template>
