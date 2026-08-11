import axios from 'axios'

const client = axios.create({
  timeout: 30000,
  headers: { 'Content-Type': 'application/json' }
})

client.interceptors.response.use(
  (response) => response,
  (error) => {
    const msg = error.response?.data?.[0]?.message || error.message
    console.error('API Error:', msg)
    return Promise.reject(error)
  }
)

export default client
