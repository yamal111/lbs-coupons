const TIMEOUT_MS = 15000

export async function api(path, body) {
  const options = {
    credentials: 'same-origin',
    cache: 'no-store',
    headers: {Accept: 'application/json'},
    // A hung connection would otherwise leave the UI spinning forever.
    signal: typeof AbortSignal.timeout === 'function' ? AbortSignal.timeout(TIMEOUT_MS) : undefined,
  }
  if (body !== undefined) {
    options.method = 'POST'
    options.headers['Content-Type'] = 'application/json'
    options.headers['X-App-Request'] = '1'
    options.body = JSON.stringify(body)
  }
  let response
  try {
    response = await fetch('/api' + path, options)
  } catch (error) {
    if (error?.name === 'TimeoutError') throw new Error('请求超时，请检查网络后重试')
    throw new Error('无法连接服务，请稍后重试')
  }
  const data = await response.json().catch(() => null)
  if (!response.ok) {
    const error = new Error(data?.message || '服务暂时不可用，请稍后重试')
    error.status = response.status
    if (error.status === 401) window.dispatchEvent(new Event('session-expired'))
    throw error
  }
  return data
}