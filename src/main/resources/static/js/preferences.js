import {request, post} from './api.js';
let initialized = false;

export function initPreferences() {
  if (initialized) return;
  initialized = true;
  const dialog = document.getElementById('preferences-dialog');
  const form = document.getElementById('preferences-form');
  const status = document.getElementById('preferences-status');
  const list = document.getElementById('preferences-list');
  let target = null;
  const label = kind => kind === 'TEXTURE' ? '选品倾向' : '希望避开的成分（非过敏史）';
  const button = (text, action) => {
    const node = document.createElement('button'); node.type = 'button'; node.textContent = text;
    node.addEventListener('click', async () => {
      node.disabled = true;
      try { await action(); } catch (error) { status.textContent = error.message; }
      finally { node.disabled = false; }
    }); return node;
  };
  async function refresh() {
    const [current, proposals] = await Promise.all([request('/api/preferences'), request('/api/preferences/proposals')]);
    list.replaceChildren();
    const heading = document.createElement('p'); heading.textContent = `当前已确认普通偏好：${current.facts.length} 项`;
    list.append(heading);
    for (const fact of current.facts) {
      const row = document.createElement('p'); const text = document.createElement('span');
      text.textContent = `${label(fact.kind)}：${fact.value} `;
      row.append(text, button('修改', () => {
        target = fact; form.elements.kind.value = fact.kind; form.elements.value.value = fact.value;
        status.textContent = '修改后先生成提案，再明确确认；当前记录暂不改变。';
      }), button('删除', async () => {
        await request(`/api/preferences/${encodeURIComponent(fact.id)}?expectedVersion=${fact.version}`, {method: 'DELETE'});
        target = null; await refresh(); status.textContent = '已删除当前偏好。历史对话可能仍有旧文字，但不会恢复为当前偏好。';
      })); list.append(row);
    }
    for (const proposal of proposals) {
      const row = document.createElement('div'); const text = document.createElement('p');
      text.textContent = `待确认${proposal.targetId ? '修改' : '新增'}：${label(proposal.kind)}＝${proposal.value}（${new Date(proposal.expiresAt).toLocaleTimeString()}前有效）`;
      const check = document.createElement('input'); check.type = 'checkbox';
      const consent = document.createElement('label'); consent.append(check, document.createTextNode('我确认保存以上内容为跨会话普通偏好'));
      row.append(text, consent, button('确认保存', async () => {
        if (!check.checked) throw new Error('请先勾选并确认所展示的内容。');
        await post(`/api/preferences/proposals/${encodeURIComponent(proposal.id)}/confirm`, {expectedVersion: proposal.version, confirmed: true});
        await refresh(); status.textContent = '已保存。后续聊天与选品将读取当前版本。';
      }), button('取消提案', async () => {
        await request(`/api/preferences/proposals/${encodeURIComponent(proposal.id)}?expectedVersion=${proposal.version}`, {method: 'DELETE'});
        await refresh();
      })); list.append(row);
    }
  }
  document.getElementById('preferences-open').addEventListener('click', async () => {
    target = null; form.reset(); status.textContent = ''; dialog.showModal();
    try { await refresh(); } catch (error) { status.textContent = error.message; }
  });
  document.getElementById('preferences-close').addEventListener('click', () => dialog.close());
  document.getElementById('preferences-new').addEventListener('click', () => { target = null; form.reset(); status.textContent = '将新增普通偏好。'; });
  form.addEventListener('submit', async event => {
    event.preventDefault(); const submit = form.querySelector('[type=submit]'); submit.disabled = true;
    try {
      await post('/api/preferences/proposals', {kind: form.elements.kind.value, value: form.elements.value.value.trim(),
        targetId: target?.id || null, expectedTargetVersion: target?.version ?? null});
      target = null; form.reset(); await refresh(); status.textContent = '提案已生成，尚未生效。请核对下方内容后确认。';
    } catch (error) { status.textContent = error.message; }
    finally { submit.disabled = false; }
  });
}
