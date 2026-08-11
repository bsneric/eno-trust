import client from '../client'
import { useConnectorStore } from '../../stores/connector'

function base() {
  return useConnectorStore().baseUrl
}

export function createPolicy(body) {
  return client.post(`${base()}/v4/policydefinitions`, body)
}

export function queryPolicies(query = {}) {
  return client.post(`${base()}/v4/policydefinitions/request`, {
    '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
    '@type': 'QuerySpec',
    limit: 100,
    offset: 0,
    ...query
  })
}

export function getPolicy(id) {
  return client.get(`${base()}/v4/policydefinitions/${id}`)
}

export function updatePolicy(id, body) {
  return client.put(`${base()}/v4/policydefinitions/${id}`, body)
}

export function deletePolicy(id) {
  return client.delete(`${base()}/v4/policydefinitions/${id}`)
}
