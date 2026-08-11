import client from '../client'
import { useConnectorStore } from '../../stores/connector'

function base() {
  return useConnectorStore().baseUrl
}

export function createContractDef(body) {
  return client.post(`${base()}/v4/contractdefinitions`, body)
}

export function queryContractDefs(query = {}) {
  return client.post(`${base()}/v4/contractdefinitions/request`, {
    '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
    '@type': 'QuerySpec',
    limit: 100,
    offset: 0,
    ...query
  })
}

export function getContractDef(id) {
  return client.get(`${base()}/v4/contractdefinitions/${id}`)
}

export function updateContractDef(body) {
  return client.put(`${base()}/v4/contractdefinitions`, body)
}

export function deleteContractDef(id) {
  return client.delete(`${base()}/v4/contractdefinitions/${id}`)
}
