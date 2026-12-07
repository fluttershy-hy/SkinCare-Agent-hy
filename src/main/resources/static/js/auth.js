import {loadCsrf, post, request} from './api.js';

export async function initAuth(onLogin) {
  const dialog = document.getElementById('auth-dialog');
  const form = dialog.querySelector('form');
  const fields = form.querySelector('fieldset');
  const status = form.querySelector('[role=status]');
  const retry = form.querySelector('[data-retry]');
  const app = document.querySelector('.app');
  dialog.close();
  dialog.showModal();
  dialog.addEventListener('cancel', event => event.preventDefault());

  async function enter(userId) {
    if (!userId) throw new Error('登录服务返回异常，请从 Spring Boot 服务地址打开页面。');
    await onLogin(userId);
    dialog.close();
    app.hidden = false;
    app.inert = false;
  }

  async function connect() {
    retry.hidden = true;
    fields.disabled = true;
    status.textContent = '正在检查登录状态…';
    try {
      await loadCsrf();
      const session = await request('/api/auth/session');
      await enter(session?.userId);
    } catch (error) {
      if (error.status === 401) {
        fields.disabled = false;
        status.textContent = '首次使用请先注册账号。';
        form.elements.username.focus();
      } else {
        status.textContent = '连接登录服务失败。请确认后端已启动，再重新连接。';
        retry.hidden = false;
      }
    }
  }

  async function execute(action) {
    fields.disabled = true;
    try {
      const result = await post('/api/auth/' + action, {username: form.elements.username.value.trim(), password: form.elements.password.value});
      form.elements.password.value = '';
      await enter(result.userId);
    } catch (error) {
      status.textContent = error.message;
    } finally {
      fields.disabled = false;
    }
  }

  form.addEventListener('submit', event => { event.preventDefault(); execute('login'); });
  form.querySelector('[data-register]').addEventListener('click', () => { if (form.reportValidity()) execute('register'); });
  retry.addEventListener('click', connect);
  await connect();
}
