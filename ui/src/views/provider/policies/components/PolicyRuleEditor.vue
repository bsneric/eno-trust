<script setup>
import { onMounted, ref, watch } from 'vue'
import { useCatalog } from '../../../../composables/useCatalog'
import ConstraintEditor from './ConstraintEditor.vue'

const props = defineProps({
  modelValue: { type: Object, required: true }
})

const { operands, load } = useCatalog()

onMounted(load)

const sections = [
  { key: 'permissions', title: '许可' },
  { key: 'prohibitions', title: '禁止' },
  { key: 'obligations', title: '义务' }
]

const activeTab = ref('permissions')

// 当前 tab 变空时（删除最后一条规则，或编辑页异步回填后当前类型本就无规则），
// 自动跳到第一个非空的 tab，避免停留在空 tab 上
watch(
  () => sections.map((s) => props.modelValue[s.key].length).join(','),
  () => {
    if (props.modelValue[activeTab.value]?.length) return
    const first = sections.find((s) => props.modelValue[s.key].length)
    if (first) activeTab.value = first.key
  }
)

// 动作列表与后端 PolicyFunctionsExtension 绑定的动作集合保持一致（均绑定 ALL_SCOPES），
// 不能在这里随便加，否则提交会被 EDC 以"未绑定到任何作用域"拒绝。
// value 为传给后端的英文动作（ODRL 词汇），label 仅用于界面中文展示
const actionOptions = [
  { value: 'use', label: '使用' },
  { value: 'distribute', label: '分发' },
  { value: 'sell', label: '出售' },
  { value: 'modify', label: '修改' },
  { value: 'reproduce', label: '复制' },
  { value: 'anonymize', label: '匿名化' },
  { value: 'delete', label: '删除' },
  { value: 'read', label: '读取' }
]

function addRule(sectionKey) {
  props.modelValue[sectionKey].push({ action: 'use', constraints: [] })
}

function removeRule(sectionKey, index) {
  props.modelValue[sectionKey].splice(index, 1)
}

function addConstraint(rule) {
  rule.constraints.push({ operand: '', operator: 'eq', value: '' })
}

function removeConstraint(rule, index) {
  rule.constraints.splice(index, 1)
}
</script>

<template>
  <el-tabs v-model="activeTab" type="border-card" style="width: 100%;">
    <el-tab-pane v-for="section in sections" :key="section.key" :name="section.key">
      <template #label>
        {{ section.title }}
        <el-tag size="small" type="info" style="margin-left: 4px;">
          {{ modelValue[section.key].length }}
        </el-tag>
      </template>

      <div v-if="!modelValue[section.key].length" style="color: #909399; padding: 4px 0 12px;">
        暂无{{ section.title }}规则
      </div>

      <div
        v-for="(rule, rIndex) in modelValue[section.key]"
        :key="rIndex"
        style="border: 1px solid #e4e7ed; border-radius: 6px; padding: 12px; margin-bottom: 12px;"
      >
        <div style="display: flex; align-items: center; gap: 8px; margin-bottom: 8px;">
          <el-select v-model="rule.action" placeholder="动作" style="width: 160px">
            <el-option v-for="a in actionOptions" :key="a.value" :label="a.label" :value="a.value" />
          </el-select>
          <el-button type="danger" link @click="removeRule(section.key, rIndex)">删除规则</el-button>
        </div>

        <div v-for="(c, cIndex) in rule.constraints" :key="cIndex" style="margin-bottom: 8px;">
          <ConstraintEditor :constraint="c" :operands="operands" @remove="removeConstraint(rule, cIndex)" />
        </div>

        <el-button link type="primary" @click="addConstraint(rule)">
          <el-icon><Plus /></el-icon>添加约束
        </el-button>
      </div>

      <el-button type="primary" plain @click="addRule(section.key)">
        <el-icon><Plus /></el-icon>添加规则
      </el-button>
    </el-tab-pane>
  </el-tabs>
</template>
