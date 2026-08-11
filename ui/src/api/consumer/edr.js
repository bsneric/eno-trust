import client from '../client'
import { useConnectorStore } from '../../stores/connector'

function base() {
  return useConnectorStore().baseUrl
}

// EDR 缓存只有 V3 控制器（无 v4 路径），Consumer Pull 传输成功后可用
export function getEdr(transferProcessId) {
  return client.get(`${base()}/v3/edrs/${transferProcessId}/dataaddress`)
}

export function queryEdrs(query = {}) {
  return client.post(`${base()}/v3/edrs/request`, {
    '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
    '@type': 'QuerySpec',
    limit: 100,
    offset: 0,
    ...query
  })
}
