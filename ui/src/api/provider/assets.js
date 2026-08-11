import client from '../client'
import { useConnectorStore } from '../../stores/connector'

function base() {
  return useConnectorStore().baseUrl
}

export function createAsset(body) {
  return client.post(`${base()}/v4/assets`, body)
}

export function queryAssets(query = {}) {
  return client.post(`${base()}/v4/assets/request`, {
    '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
    '@type': 'QuerySpec',
    limit: 100,
    offset: 0,
    ...query
  })
}

export function getAsset(id) {
  return client.get(`${base()}/v4/assets/${id}`)
}

export function updateAsset(body) {
  return client.put(`${base()}/v4/assets`, body)
}

export function deleteAsset(id) {
  return client.delete(`${base()}/v4/assets/${id}`)
}
