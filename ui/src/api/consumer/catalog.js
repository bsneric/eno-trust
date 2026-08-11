import client from '../client'
import { useConnectorStore } from '../../stores/connector'

function base() {
  return useConnectorStore().baseUrl
}

export function requestCatalog(counterPartyAddress) {
  return client.post(`${base()}/v4/catalog/request`, {
    '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
    counterPartyId: 'provider',
    counterPartyAddress: counterPartyAddress || 'http://localhost:19194/protocol/2025-1',
    protocol: 'dataspace-protocol-http:2025-1'
  })
}
