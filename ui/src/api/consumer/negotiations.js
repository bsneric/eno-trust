import client from '../client'
import { useConnectorStore } from '../../stores/connector'

function base() {
  return useConnectorStore().baseUrl
}

export function startNegotiation(body) {
  return client.post(`${base()}/v4/contractnegotiations`, body)
}

export function queryNegotiations(query = {}) {
  return client.post(`${base()}/v4/contractnegotiations/request`, {
    '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
    '@type': 'QuerySpec',
    limit: 100,
    offset: 0,
    ...query
  })
}

export function getNegotiation(id) {
  return client.get(`${base()}/v4/contractnegotiations/${id}`)
}

export function getNegotiationState(id) {
  return client.get(`${base()}/v4/contractnegotiations/${id}/state`)
}
