export async function api(path, body) {
  const options = {credentials: 'same-origin', cache: 'no-store', headers: {Accept: 'application/json'}}
  if (body !== undefined) {
    options.method = 'POST'
    options.headers['Content-Type'] = 'application/json'
    options.headers['X-App-Request'] = '1'
    options.body = JSON.stringify(body)
  }
  const response = await fetch('/api' + path, options)
  const data = await response.json().catch(() => null)
  if (!response.ok) {
    const error = new Error(data?.message || '服务暂时不可用，请稍后重试')
    error.status = response.status
    if (error.status === 401) window.dispatchEvent(new Event('session-expired'))
    throw error
  }
  return data
}
