import client from '../client'
import { useConnectorStore } from '../../stores/connector'

function base() {
  return useConnectorStore().baseUrl
}

export function fetchPolicyCatalog() {
  return client.get(`${base()}/policycatalog`)
}
