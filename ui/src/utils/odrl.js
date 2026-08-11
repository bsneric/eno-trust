// 本地模型（编辑器 v-model）：
// {
//   permissions:  [ { action: 'use', constraints: [ { operand: 'location', operator: 'eq', value: 'eu' } ] } ],
//   prohibitions: [],
//   obligations:  []
// }
//
// 序列化输出严格对齐官方样例 create-policy.json 的短形式（leftOperand/operator 用短名，
// 靠嵌套 @context 展开成完整命名空间），这是 EDC 0.17 实际接受的格式。

const EDC_VOCAB = 'https://w3id.org/edc/v0.0.1/ns/'
const ODRL_NS = 'http://www.w3.org/ns/odrl/2/'
const ODRL_CTX = 'http://www.w3.org/ns/odrl.jsonld'

export function emptyModel() {
  return { permissions: [], prohibitions: [], obligations: [] }
}

// UI 运算符 → ODRL IRI 前缀形式。
// 用 odrl: 前缀而不用裸词，因为 EDC 捆绑的 odrl.jsonld 把裸词 neq 错映射成 odrl:neg；
// Operator.IN 在 ODRL 里的表示是 isPartOf（见 EDC 源码 Operator 枚举）。
const OPERATOR_MAP = {
  eq: 'odrl:eq',
  neq: 'odrl:neq',
  in: 'odrl:isPartOf'
}

function toOdrlConstraint(c) {
  return {
    '@type': 'AtomicConstraint',
    leftOperand: c.operand,
    operator: OPERATOR_MAP[c.operator] || c.operator,
    rightOperand: c.value
  }
}

function toOdrlRules(rules) {
  return rules.map((rule) => {
    const odrlRule = { action: rule.action }
    if (rule.constraints.length === 1) {
      odrlRule.constraint = toOdrlConstraint(rule.constraints[0])
    } else if (rule.constraints.length > 1) {
      odrlRule.constraint = rule.constraints.map(toOdrlConstraint)
    }
    return odrlRule
  })
}

export function toOdrl(id, model) {
  return {
    '@context': { '@vocab': EDC_VOCAB, odrl: ODRL_NS },
    '@type': 'PolicyDefinition',
    '@id': id,
    policy: {
      '@context': ODRL_CTX,
      '@type': 'Set',
      permission: toOdrlRules(model.permissions),
      prohibition: toOdrlRules(model.prohibitions),
      obligation: toOdrlRules(model.obligations)
    }
  }
}

export function shortOperand(leftOperand) {
  if (typeof leftOperand !== 'string') return leftOperand
  // 兼容存量策略：leftOperand 可能是完整命名空间 URL，也可能是 EDC 压缩后的 edc: 前缀
  if (leftOperand.startsWith(EDC_VOCAB)) return leftOperand.slice(EDC_VOCAB.length)
  if (leftOperand.startsWith('edc:')) return leftOperand.slice(4)
  return leftOperand
}

// shortOperand 的逆：把 catalog 返回的 edc: 前缀操作数转成完整 IRI，
// 供 ContractRequest.policy 在 odrl.jsonld context 下使用（该 context 不含 edc 前缀定义）
export function fullOperand(leftOperand) {
  if (typeof leftOperand !== 'string') return leftOperand
  if (leftOperand.startsWith('edc:')) return EDC_VOCAB + leftOperand.slice(4)
  return leftOperand
}

// ODRL 运算符 → UI 运算符。EDC 存储时压缩成短词（eq/neq/isPartOf），也可能存完整 IRI 或 {@id}
const OPERATOR_REVERSE = {
  eq: 'eq',
  neq: 'neq',
  ispartof: 'in',
  isanyof: 'in',
  isallof: 'in',
  isnoneof: 'in'
}

function shortOperator(operator) {
  let raw = operator
  if (operator && typeof operator === 'object' && operator['@id']) {
    raw = operator['@id']
  }
  if (typeof raw !== 'string') return raw
  const name = raw.replace(/^.*(?:[/:])([^/]+)$/, '$1').toLowerCase()
  return OPERATOR_REVERSE[name] || name
}

function fromOdrlConstraint(c) {
  if (!c) return null
  return {
    operand: shortOperand(c.leftOperand),
    operator: shortOperator(c.operator),
    value: c.rightOperand
  }
}

function fromOdrlRules(rules) {
  return (rules || []).map((rule) => {
    // EDC 存储的约束可能是单对象，也可能是数组，统一归一化成数组
    const raw = rule.constraints || rule.constraint || []
    const arr = Array.isArray(raw) ? raw : [raw]
    return {
      action: rule.action,
      constraints: arr.map(fromOdrlConstraint).filter(Boolean)
    }
  })
}

export function fromOdrl(policyBody) {
  return {
    permissions: fromOdrlRules(policyBody?.permission),
    prohibitions: fromOdrlRules(policyBody?.prohibition),
    obligations: fromOdrlRules(policyBody?.obligation)
  }
}
