import {loadCsrf, post, request} from './api.js';

export async function initAuth(onLogin) {
  const dialog = document.createElement('dialog');
  const form = document.createElement('form');
  form.innerHTML = '<h2>登录 SkinCare Agent</h2><p>首次使用请先注册账号。</p><label>用户名<input name="username" autocomplete="username" required minlength="3" maxlength="40" placeholder="3～40 位字母、数字或下划线"></label><label>密码<input name="password" type="password" autocomplete="current-password" required minlength="10" placeholder="至少 10 个字符"></label><p role="status"></p><footer><button type="submit">登录</button><button type="button" data-register>注册并登录</button></footer>';
  dialog.append(form); document.body.append(dialog);
  dialog.addEventListener('cancel', event => event.preventDefault());
  const status = form.querySelector('[role=status]');
  const execute = async action => {
    const buttons = form.querySelectorAll('button'); buttons.forEach(b => b.disabled = true);
    try {
      const result = await post(`/api/auth/${action}`, {username: form.elements.username.value.trim(), password: form.elements.password.value});
      form.elements.password.value = ''; dialog.close(); await onLogin(result.userId);
    } catch (error) { status.textContent = error.message; }
    finally { buttons.forEach(b => b.disabled = false); }
  };
  form.addEventListener('submit', event => { event.preventDefault(); execute('login'); });
  form.querySelector('[data-register]').addEventListener('click', () => { if (form.reportValidity()) execute('register'); });
  await loadCsrf();
  try { const session = await request('/api/auth/session'); await onLogin(session.userId); }
  catch { dialog.showModal(); }
}
