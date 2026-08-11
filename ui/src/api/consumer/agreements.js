import client from '../client'
import { useConnectorStore } from '../../stores/connector'

function base() {
  return useConnectorStore().baseUrl
}

export function queryAgreements(query = {}) {
  return client.post(`${base()}/v4/contractagreements/request`, {
    '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
    '@type': 'QuerySpec',
    limit: 100,
    offset: 0,
    ...query
  })
}

export function getAgreement(id) {
  return client.get(`${base()}/v4/contractagreements/${id}`)
}
