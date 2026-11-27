/**
 * 国标接口访问层。
 *
 * 两件容易搞错的事在这里统一处理：
 *   1. 基地址按角色切换：/api/gb-provider → 19191/api，/api/gb-consumer → 29191/api
 *      （vite 与 nginx 各配了一条反代，见 vite.config.js / ui/nginx/default.conf）
 *   2. 运维令牌只在需要角色的接口上带；令牌存在 store 里，页面不用各自拼头
 */
import client from '../client'
import { useConnectorStore } from '../../stores/connector'

function store() {
  return useConnectorStore()
}

/** 国标五必填头 + 可选 connectorProof / bodyHash。 */
export function gbHeaders({ sequenceNum, productId, ctrlInstructionId, targetConnectorId,
                            issuerConnectorId, connectorProof, bodyHash }) {
  const h = {
    sequenceNum,
    productId,
    ctrlInstructiontId: ctrlInstructionId,
    targetConnectorId,
    issuerConnectorId
  }
  if (connectorProof) h.connectorProof = connectorProof
  if (bodyHash) h.bodyHash = bodyHash
  // 白名单生效时来源 IP 只认这个头；本地联调固定回环
  h['X-Forwarded-For'] = '127.0.0.1'
  return h
}

/** 运维令牌头（只有配了令牌才带，避免空值把请求变成"匿名但带了头"）。 */
export function operatorHeaders() {
  const s = store()
  const h = {}
  if (s.operatorId) h['X-GB-Operator-Id'] = s.operatorId
  if (s.operatorToken) h['X-GB-Operator-Token'] = s.operatorToken
  return h
}

export function gbGet(path, params, headers) {
  return client.get(`${store().gbBase}${path}`, {
    params,
    headers: { ...operatorHeaders(), ...(headers || {}) }
  })
}

export function gbPost(path, body, headers) {
  return client.post(`${store().gbBase}${path}`, body ?? {}, {
    headers: { ...operatorHeaders(), ...(headers || {}) }
  })
}

// ── 能力与状态 ────────────────────────────────────────────────
export const getCapabilities = () => gbGet('/gb/capabilities')
export const getProfile = () => gbGet('/gb/profile')

// ── 7.2 目录 ──────────────────────────────────────────────────
export const catalogSearch = (headers, body) => gbPost('/catalogSearch', body, headers)
export const catalogDetail = (headers, body) => gbPost('/catalogDetail', body, headers)

// ── 7.3 交付（管理台只做取证性调用，不做批量传输）────────────────
export const postData = (headers, body) => gbPost('/data', body, headers)

// ── 审计 ──────────────────────────────────────────────────────
export const auditStats = () => gbGet('/gb/audit/stats')
export const auditVerify = () => gbGet('/gb/audit/verify')
export const auditQuery = (params) => gbGet('/gb/audit/query', params)
export const auditUsage = () => gbGet('/gb/audit/usage')
export const auditPrune = () => gbPost('/gb/audit/prune', {})

// ── 权限与 ACL ────────────────────────────────────────────────
export const securityStatus = (limit) => gbGet('/gb/security/status', { limit: limit || 20 })
export const securityDecisions = (limit) => gbGet('/gb/security/decisions', { limit: limit || 20 })
export const updateAcl = (body) => gbPost('/gb/security/acl', body)
export const decideDryRun = (body) => gbPost('/gb/security/test/decide', body)

// ── 运行状态上报 ──────────────────────────────────────────────
export const statusReportSnapshot = () => gbGet('/gb/statusReport')
export const triggerStatusReport = () => gbPost('/gb/statusReport/trigger', {})

// ── 身份 ──────────────────────────────────────────────────────
export const identityRegister = (headers, body) => gbPost('/identity/connector/register', body, headers)
export const identityUpdate = (headers, body) => gbPost('/identity/connector/update', body, headers)
export const identityClose = (headers, body) => gbPost('/identity/connector/close', body, headers)
export const identityProviders = () => gbGet('/identity/provider/list')
export const identityStatus = (identityId) => gbGet('/identity/status', { identityId })
export const regionCert = (regionCode) => gbGet('/identity/region/cert', { regionCode })
export const regionResolve = (body) => gbPost('/identity/region/resolve', body)

// ── 统一认证：本地演示凭证（自检联调用） ────────────────────────
export const demoIssue = (identityId) =>
  gbPost('/auth/demoIssue', { identityId, ttlSeconds: '3600' })

/** 统一取出业务数据（国标响应包了一层 code/message/data）。 */
export function dataOf(res) {
  return res?.data?.data ?? {}
}

/** 响应码（目录 4 位、数据 5 位，都存在 code 里）。 */
export function codeOf(res) {
  return res?.data?.code ?? ''
}

/** 错误消息提取：axios 异常里可能是国标包，也可能是网络错误。 */
export function errorOf(e) {
  const d = e?.response?.data
  if (Array.isArray(d) && d[0]?.message) return d[0].message
  if (d?.message) return d.message
  if (typeof d === 'string') return d
  return e?.message || '未知错误'
}
