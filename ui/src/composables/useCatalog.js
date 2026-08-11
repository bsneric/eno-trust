import { ref } from 'vue'
import { fetchPolicyCatalog } from '../api/provider/policyCatalog'

// 模块级单例，多个组件共用一份目录，避免重复请求
const operands = ref([])
const loaded = ref(false)

// 操作数 key → 中文标签。新增后端约束维度时在此追加；未知 key 回退显示原文
const labelMap = {
  location: '位置',
  participant: '参与方',
  timeLimit: '时间限制'
}

export function useCatalog() {
  async function load() {
    if (loaded.value) return
    try {
      const res = await fetchPolicyCatalog()
      operands.value = res.data?.operands || []
      loaded.value = true
    } catch (e) {
      operands.value = []
    }
  }

  function label(key) {
    return labelMap[key] || key
  }

  return { operands, load, label }
}
