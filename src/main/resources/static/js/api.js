let csrfHeader = '', csrfToken = '';
export async function loadCsrf() {
  const response = await fetch('/api/auth/csrf');
  if (!response.ok) throw new Error('无法初始化登录，请确认后端已启动。');
  const csrf = await response.json(); csrfHeader = csrf.header; csrfToken = csrf.token;
}
export async function request(path, options = {}) {
  let response;
  const method = (options.method || 'GET').toUpperCase();
  const headers = new Headers(options.headers || {});
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method) && csrfHeader) headers.set(csrfHeader, csrfToken);
  try { response = await fetch(path, {...options, headers}); }
  catch { throw new Error('无法连接服务，请确认后端已启动。'); }
  let data = null;
  try { data = await response.json(); } catch { /* 404 画像可能没有响应体。 */ }
  if (!response.ok) {
    const error = new Error(data?.message || data?.error || data?.answer || `请求失败（${response.status}）`);
    error.status = response.status;
    throw error;
  }
  return data;
}
export const post = (path, body) => request(path, {
  method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(body)
});
export const put = (path, body) => request(path, {
  method: 'PUT', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(body)
});
export function profileUrl(userId) { return `/api/profiles/${encodeURIComponent(userId)}`; }
