import client from '../client'
import { useConnectorStore } from '../../stores/connector'

function base() {
  return useConnectorStore().baseUrl
}

export function startTransfer(body) {
  return client.post(`${base()}/v4/transferprocesses`, body)
}

export function queryTransfers(query = {}) {
  return client.post(`${base()}/v4/transferprocesses/request`, {
    '@context': { '@vocab': 'https://w3id.org/edc/v0.0.1/ns/' },
    '@type': 'QuerySpec',
    limit: 100,
    offset: 0,
    ...query
  })
}

export function getTransfer(id) {
  return client.get(`${base()}/v4/transferprocesses/${id}`)
}

export function getTransferState(id) {
  return client.get(`${base()}/v4/transferprocesses/${id}/state`)
}
