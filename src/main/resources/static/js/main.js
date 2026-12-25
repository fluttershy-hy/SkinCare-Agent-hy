import {initPreferences} from './preferences.js';
import {post, request} from './api.js';
import {initAuth} from './auth.js';
import {startThinking, stopThinking} from './animation.js';
import {initProfile, currentProfile, loadProfile} from './profile.js';
import {initTheme} from './theme.js';
import {initTools} from './tools.js';
import {appendRecommendations} from './recommendations.js';
const byId = id => document.getElementById(id);
const value = id => byId(id).value.trim();
// 对话 ID 只用于区分会话。getRandomValues 在普通 HTTP 页面也可用。
function newSessionId() {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), byte => byte.toString(16).padStart(2, '0')).join('');
}
let sessionId;
let pending = false;
let awaitingProductCorrection = false;
let viewVersion = 0;
const sessionHeading = document.createElement('div'); sessionHeading.className = 'nav-title'; sessionHeading.textContent = '历史会话';
const sessionList = document.createElement('nav'); sessionList.className = 'history'; sessionList.setAttribute('aria-label', '历史会话');
byId('history').after(sessionHeading, sessionList);
const shortcuts = [
  ['查成分', '读一份产品成分表', '帮我看看这款产品的成分表'],
  ['看适配', '结合我的肤质档案', '这款产品适合我的肤质吗？'],
  ['梳理步骤', '整理早晚护肤流程', '帮我整理早晚护肤步骤']
];
function updateSession() { byId('session-status').textContent = `本次会话：${sessionId.slice(0, 8)}`; }
function reset() {
  if (pending) return;
  viewVersion++;
  awaitingProductCorrection = false;
  sessionId = newSessionId(); updateSession();
  sessionStorage.setItem('skincare-session', sessionId);
  byId('messages').replaceChildren(); byId('messages').hidden = true;
  byId('welcome').hidden = false; byId('prompt').value = '';
  loadSessions();
}
function scroll() { byId('feed').scrollTop = byId('feed').scrollHeight; }
function message(label, text, isUser = false, isError = false) {
  byId('welcome').hidden = true; byId('messages').hidden = false;
  const row = document.createElement('div');
  row.className = `message${isUser ? ' user' : ''}${isError ? ' error' : ''}`;
  const name = document.createElement('strong'); name.textContent = label;
  const body = document.createElement('span'); body.textContent = text || '服务没有返回内容。';
  row.append(name, body); byId('messages').append(row); scroll();
  return row;
}
function appendQuickReplies(options = []) {
  if (!Array.isArray(options) || !options.length) return;
  const group = document.createElement("div"); group.className = "quick-replies";
  for (const option of options.slice(0, 3)) {
    if (typeof option !== "string" || !option.trim()) continue;
    const button = document.createElement("button"); button.type = "button"; button.textContent = option;
    button.addEventListener("click", () => { if (!pending) { group.remove(); send(option); } });
    group.append(button);
  }
  byId("messages").append(group); scroll();
}
function appendSources(sources = []) {
  if (!sources.length) return;
  const panel = document.createElement('details'); panel.className = 'sources'; panel.open = true;
  const heading = document.createElement('summary'); heading.textContent = `查看依据（${sources.length}）`;
  panel.append(heading);
  const list = document.createElement('ul');
  for (const source of sources) {
    const item = document.createElement('li');
    const title = [source.publisher, source.title, source.section].filter(Boolean).join(' · ') || '来源';
    let url;
    try { url = new URL(source.url); } catch { /* 只显示标题。 */ }
    if (url?.protocol === 'https:') {
      const link = document.createElement('a'); link.href = url.href;
      link.target = '_blank'; link.rel = 'noopener noreferrer'; link.textContent = title;
      item.append(link);
    } else item.textContent = title;
    if (source.verifiedOn) item.append(document.createTextNode(`（查阅于 ${source.verifiedOn}）`));
    list.append(item);
  }
  panel.append(list); byId('messages').append(panel); scroll();
}
function confirmProduct(candidate) {
  if (!candidate?.ingredients?.length) return;
  const userId = value('user-id');
  const dialog = document.createElement('dialog');
  const title = document.createElement('h2'); title.textContent = '这是你要找的产品吗？';
  const description = document.createElement('p'); description.textContent = `${candidate.name} · ${candidate.market || '市场未注明'} · ${candidate.version || '版本未注明'}`;
  const link = document.createElement('a');
  try { const url = new URL(candidate.sourceUrl); if (url.protocol === 'https:') { link.href = url.href; link.target = '_blank'; link.rel = 'noopener noreferrer'; } } catch { /* 不生成来源链接 */ }
  link.textContent = '查看成分来源';
  const ingredients = document.createElement('p'); ingredients.textContent = candidate.ingredients.join('、');
  const note = document.createElement('p'); note.textContent = '确认产品后将保存这份网页成分表，建议与包装核对。';
  const status = document.createElement('p'); status.setAttribute('role', 'status');
  const yes = document.createElement('button'); yes.type = 'button'; yes.textContent = '是，保存';
  const no = document.createElement('button'); no.type = 'button'; no.textContent = '不是，重新查找';
  yes.addEventListener('click', async () => {
    yes.disabled = true;
    try {
      await post(`/api/products/saved/${encodeURIComponent(userId)}`, {name:candidate.name, ingredients:candidate.ingredients.join('、'), sourceUrl:candidate.sourceUrl, confirmed:true});
      dialog.close(); message('提示', '已保存这份网页候选成分表。');
    } catch (error) { status.textContent = error.message; yes.disabled = false; }
  });
  no.addEventListener('click', () => {
    dialog.close(); awaitingProductCorrection = true;
    message('提示', '请直接输入包装上的完整产品名；也可以在下方“产品成分与提问背景”中补充市场和版本，我会重新查找。');
    byId('prompt').focus();
  });
  dialog.addEventListener('close', () => dialog.remove());
  dialog.append(title, description, link, ingredients, note, status, yes, no); document.body.append(dialog); dialog.showModal();
}
function context() {
  const allergies = value('ingredient-allergies').split(/[,，、]/).map(s => s.trim()).filter(Boolean);
  const sensitive = value('sensitive') === 'yes' ? true : value('sensitive') === 'no' ? false : null;
  return {userId: value('user-id'), concern: value('concern'), bodyArea: value('body-area'),
    currentState: value('current-state'), sensitive, confirmedIngredientAllergies: allergies,
    allergiesConfirmed: byId('allergies-confirmed').checked};
}
async function send(input) {
  const text = input.trim(); if (!text || pending) return;
  if (!value('user-id')) { message('提示', '请先填写左侧用户 ID。', false, true); return; }
  const productA = value('product-a'), productB = value('product-b');
  const retryProduct = awaitingProductCorrection;
  // 用户明确要查网页时，折叠表单中上次粘贴的配方不能截走本次请求。
  const searchRequested = /(?:查|搜).{0,120}(?:成分|配方|INCI)|(?:再|重新)(?:查|搜)/i.test(text);
  const useForm = !retryProduct && !searchRequested;
  if (useForm && productB && !productA) { message('提示', '请先填写产品 A 的成分表。', false, true); return; }
  document.querySelectorAll('.quick-replies').forEach(group => group.remove());
  message('你', text, true);
  pending = true; byId('composer').querySelector('.send').disabled = true;
  byId('new').disabled = true; startThinking();
  try {
    const common = context();
    let data;
    if (productA && useForm) {
      // 成分表存在时沿用项目的 Java 确定性过敏匹配和成分分析接口。
      data = await post(`/api/ingredients/analyze?sessionId=${encodeURIComponent(sessionId)}`, {...common,
        first: {name: value('product-a-name') || '产品 A', ingredients: productA},
        second: productB ? {name: value('product-b-name') || '产品 B', ingredients: productB} : null,
        skinType: currentProfile()?.skinType || '', question: text,
        productIngredientsConfirmed: byId('ingredients-confirmed').checked});
    } else {
      data = await post('/api/chat', {...common, sessionId, message: text,
        productName: retryProduct ? text : value('product-a-name') || null,
        productMarket: value('product-market'), productVersion: value('product-version')});
    }
    if (byId('prompt').value.trim() === text) byId('prompt').value = '';
    awaitingProductCorrection = false;
    stopThinking();
    message('SkinCare Agent', data.answer);
    appendSources(data.sources);
    appendRecommendations(data.recommendation, byId("messages"));
    appendQuickReplies(data.quickReplies);
    confirmProduct(data.productCandidate);
    loadSessions();
    if (data.assessment?.decision === 'AVOID_CONFIRMED_MATCH' && !data.answer?.includes('过敏')) {
      message('已确认过敏成分提示', data.assessment.reason);
    }
  } catch (error) { stopThinking(); message('请求未完成', error.message, false, true); }
  finally {
    pending = false; byId('composer').querySelector('.send').disabled = false;
    byId('new').disabled = false; byId('prompt').focus();
  }
}
function initShortcuts() {
  for (const [label, hint, prompt] of shortcuts) {
    const button = document.createElement('button');
    const small = document.createElement('small'); small.textContent = hint;
    button.append(label, small); button.addEventListener('click', () => { byId('prompt').value = prompt; byId('prompt').focus(); });
    byId('prompts').append(button);
    const nav = document.createElement('button'); nav.textContent = hint;
    nav.addEventListener('click', () => { byId('prompt').value = prompt; byId('prompt').focus(); });
    byId('history').append(nav);
  }
}
async function loadSessions() {
  const userId = value('user-id');
  if (!userId) { sessionList.replaceChildren(); return; }
  try {
    const sessions = await request(`/api/chat/sessions?${new URLSearchParams({userId})}`);
    if (value('user-id') !== userId) return;
    sessionList.replaceChildren();
    for (const item of sessions) {
      const button = document.createElement('button'); button.type = 'button';
      button.textContent = item.title || '新对话'; button.title = item.title;
      button.setAttribute('aria-current', String(item.sessionId === sessionId));
      button.addEventListener('click', () => {
        if (pending || item.sessionId === sessionId) return;
        viewVersion++; sessionId = item.sessionId; sessionStorage.setItem('skincare-session', sessionId);
        updateSession(); byId('messages').replaceChildren(); byId('messages').hidden = true;
        byId('welcome').hidden = false; loadHistory(); loadSessions();
      });
      sessionList.append(button);
    }
  } catch (error) { sessionList.textContent = `加载历史失败：${error.message}`; }
}
async function loadHistory() {
  const version = viewVersion;
  try {
    const params = new URLSearchParams({userId: value('user-id'), sessionId});
    const turns = await request(`/api/chat/history?${params}`);
    if (version !== viewVersion) return;
    for (const turn of turns) {
      message('你', turn.question, true);
      if (turn.hasPhoto) {
        const img = document.createElement('img');
        img.alt = '本次上传的皮肤照片'; img.className = 'history-photo';
        img.src = `/api/acne/photo/${turn.id}?${new URLSearchParams({userId: value('user-id'), sessionId})}`;
        byId('messages').append(img);
      }
      message('SkinCare Agent', turn.response.answer);
      appendSources(turn.response.sources);
      appendRecommendations(turn.response.recommendation, byId("messages"));
    }
    if (turns.length) appendQuickReplies(turns.at(-1).response.quickReplies);
  } catch (error) { if (version === viewVersion) message('提示', `读取历史记录失败：${error.message}`, false, true); }
}
initTheme(); initShortcuts();
byId('user-id').readOnly = true;
const logout = document.createElement('button'); logout.type = 'button'; logout.textContent = '退出登录'; logout.className = 'new';
byId('session-status').after(logout);
logout.addEventListener('click', async () => { try { await post('/api/auth/logout', {}); sessionStorage.removeItem('skincare-user'); sessionStorage.removeItem('skincare-session'); location.reload(); } catch (error) { alert(error.message); } });
initAuth(async userId => {
  sessionId = sessionStorage.getItem('skincare-user') === userId && sessionStorage.getItem('skincare-session') || newSessionId();
  byId('user-id').value = userId; sessionStorage.setItem('skincare-user', userId); sessionStorage.setItem('skincare-session', sessionId);
  updateSession(); initProfile(); initPreferences(); initTools(); await Promise.all([loadHistory(), loadSessions()]);
}).catch(error => { message('登录不可用', error.message, false, true); });
byId('new').addEventListener('click', () => { reset(); byId('prompt').focus(); });
byId('composer').addEventListener('submit', event => { event.preventDefault(); send(value('prompt')); });

const acneDialog = byId('acne-dialog');
byId('acne-open').addEventListener('click', async () => {
  if (pending) return;
  byId('acne-status').textContent = '正在检查图片分析服务…'; acneDialog.showModal();
  try { const status = await request('/api/acne/status'); byId('acne-status').textContent = status.configured ? '' : '图片分析尚未配置视觉模型，请先按 README 设置视觉接口地址、模型名和密钥。'; }
  catch (error) { byId('acne-status').textContent = error.message; }
});
byId('acne-close').addEventListener('click', () => acneDialog.close());
byId('acne-form').addEventListener('submit', async event => {
  event.preventDefault();
  if (pending) return;
  const file = byId('acne-image').files[0];
  if (!value('user-id')) { byId('acne-status').textContent = '请先填写左侧用户 ID。'; return; }
  if (!file || file.size > 5 * 1024 * 1024 || !['image/jpeg', 'image/png'].includes(file.type)) {
    byId('acne-status').textContent = '请选择不超过 5 MiB 的 JPEG 或 PNG 图片。'; return;
  }
  const form = new FormData(); form.append('image', file); form.append('userId', value('user-id')); form.append('sessionId', sessionId);
  form.append('question', value('acne-question'));
  acneDialog.close(); message('你', value('acne-question') || '请帮我看看照片中的痘痘表现。', true);
  const preview = document.createElement('img'); preview.className = 'history-photo'; preview.alt = '上传的皮肤照片';
  const previewUrl = URL.createObjectURL(file); preview.onload = () => URL.revokeObjectURL(previewUrl); preview.src = previewUrl;
  byId('messages').append(preview);
  pending = true; byId('composer').querySelector('.send').disabled = true; byId('new').disabled = true; startThinking();
  try {
    const data = await request('/api/acne/analyze', {method:'POST', body:form});
    stopThinking(); message('SkinCare Agent', data.answer); appendSources(data.sources);
    loadSessions();
    byId('acne-form').reset();
  } catch (error) { stopThinking(); message('请求未完成', error.message, false, true); }
  finally { pending = false; byId('composer').querySelector('.send').disabled = false; byId('new').disabled = false; loadSessions(); }
});
