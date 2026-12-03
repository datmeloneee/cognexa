import { api, ApiError } from './api.js';
import { escape as e, icon, avatar, roleName, date, bytes, toast, empty, loading, modal, confirmAction } from './ui.js';

const app = document.querySelector('#app');
const state = { user: null, communities: [], community: null, channels: [], channel: null, permissions: null,
  tab: 'messages', messages: [], cursor: null, olderLoaded: false, documents: [], documentPage: 0, moreDocuments: false,
  reply: null, assistant: false, aiResult: null, aiQuestion: '', aiBusy: false, aiHistory: [], aiScope: 'CHANNEL', aiDraft: '', uploadBusy: false,
  sequence: 0, loading: false, pollBusy: false, authMode: 'login', members: [], drafts: new Map() };
let authVisible = false;
let aiSequence = 0;
const $ = selector => document.querySelector(selector);
const actionButton = (action, symbol, label, extra = '') => `<button class="icon-button" type="button" data-action="${action}" aria-label="${e(label)}" title="${e(label)}" ${extra}>${icon(symbol)}</button>`;
const submit = label => `<div class="dialog-actions"><button type="submit" class="button">${e(label)}</button></div>`;
const memberName = id => state.members.find(m => m.userId === id)?.username || (id === state.user?.id ? state.user.username : 'Участник');

function showAuth(message = '') {
  state.sequence++; aiSequence++; state.user = null; state.drafts.clear(); state.communities = [];
  state.community = null; state.channel = null; state.aiHistory = []; state.aiResult = null; state.aiBusy = false; state.aiQuestion = ''; state.aiDraft = '';
  state.permissions = null; state.channels = []; state.members = []; state.messages = []; state.documents = [];
  state.assistant = false; state.reply = null;
  authVisible = true; $('#dialog').close();
  app.innerHTML = `<main id="main" class="auth-layout">
    <section class="auth-story"><div class="brand"><span class="brand-mark">v</span><span>Verimenta<span class="brand-dot">.</span></span></div>
      <div class="story-content"><div class="eyebrow">Думайте вместе. Находите быстрее.</div><h1>Хорошие идеи<br>не должны теряться<br>в переписке.</h1>
      <p>Обсуждения, документы и знания команды — в одном спокойном пространстве.</p>
      <div class="story-card"><span>${icon('book')} Знания, к которым легко вернуться</span><p>Сохраняйте контекст обсуждений, делитесь материалами и находите нужное по смыслу.</p><small>Сообщества · Документы · Интеллектуальный поиск</small></div></div>
      <div class="story-footer">Меньше информационного шума. Больше ясности.</div></section>
    <section class="auth-panel"><div class="auth-card"><div class="auth-switch"><button type="button" data-action="auth-login" class="${state.authMode === 'login' ? 'active' : ''}">Вход</button><button type="button" data-action="auth-register" class="${state.authMode === 'register' ? 'active' : ''}">Регистрация</button></div>
    <h2>${state.authMode === 'login' ? 'С возвращением' : 'Ваше новое пространство'}</h2><p>${state.authMode === 'login' ? 'Продолжим с того места, где остановились.' : 'Начните с аккаунта. Соберите своё сообщество.'}</p>
    <form id="auth-form">${state.authMode === 'register' ? '<label class="field"><span>Имя пользователя</span><input name="username" autocomplete="username" minlength="3" maxlength="50" pattern="[A-Za-z0-9_]{3,50}" placeholder="Например, alex" required><small>Латинские буквы, цифры и подчёркивание. От 3 символов.</small></label>' : ''}
      <label class="field"><span>Email</span><input name="email" type="email" autocomplete="email" placeholder="you@example.com" maxlength="255" required></label>
      <label class="field"><span>Пароль</span><input name="password" type="password" autocomplete="${state.authMode === 'login' ? 'current-password' : 'new-password'}" ${state.authMode === 'register' ? 'minlength="12"' : ''} maxlength="72" placeholder="${state.authMode === 'register' ? 'Не менее 12 символов' : 'Ваш пароль'}" required>${state.authMode === 'register' ? '<small>До 72 байт: для кириллицы и эмодзи предел может быть меньше 72 символов.</small>' : ''}</label>
      <p class="form-error" id="auth-error" role="alert" ${message ? '' : 'hidden'}>${e(message)}</p><button class="button full" type="submit">${state.authMode === 'login' ? 'Войти в Verimenta' : 'Создать аккаунт'}</button>
    </form><p class="auth-note">Закрытые сообщества видны только их участникам.</p></div></section></main>`;
  $('#auth-form').onsubmit = async event => {
    event.preventDefault(); const button = event.submitter; const errorNode = $('#auth-error');
    button.disabled = true; errorNode.hidden = true;
    try {
      const body = Object.fromEntries(new FormData(event.target));
      state.user = await api(`/api/auth/${state.authMode}`, { method: 'POST', body, silent401: true });
      authVisible = false; renderShell();
      try { await loadCommunities(); }
      catch (error) { if (!authVisible) $('#main').innerHTML = empty('Не удалось загрузить пространство', error.message, '<button class="button secondary" data-action="reload">Повторить</button>', 'refresh'); }
    } catch (error) {
      if ($('#auth-error')) { $('#auth-error').textContent = error.status === 401 ? 'Email или пароль не подошли. Попробуйте ещё раз.' : error.message; $('#auth-error').hidden = false; }
    } finally { button.disabled = false; }
  };
}

function renderShell() {
  app.innerHTML = `<div class="workspace"><button class="sidebar-backdrop" data-action="close-nav" aria-label="Закрыть навигацию"></button><aside class="sidebar" aria-label="Сообщества и каналы" id="sidebar"></aside>
    <div class="shell"><header class="topbar"><button class="icon-button mobile-menu" data-action="toggle-nav" aria-label="Открыть навигацию" aria-expanded="false">${icon('menu')}</button><div class="topbar-caption">Пространство для общих знаний</div><div class="topbar-actions">${actionButton('members', 'people', 'Участники сообщества')}<button class="button secondary" data-action="toggle-ai" aria-label="Спросить Verimenta" aria-controls="assistant" aria-expanded="false">${icon('sparkle')}<span class="assistant-label">Поиск по знаниям</span></button><button class="topbar-user" data-action="profile" aria-label="Ваш аккаунт"><span>${e(state.user.username)}</span>${avatar(state.user.username)}</button></div></header>
    <div class="workspace-content"><main id="main" class="main" tabindex="-1"></main><aside id="assistant" class="assistant" aria-label="ИИ-поиск по материалам" hidden></aside></div></div></div>`;
  renderSidebar(); renderHeader(); renderMain(); renderAssistant();
}

function renderSidebar() {
  if (!state.user || !$('#sidebar')) return;
  $('#sidebar').innerHTML = `<div class="brand"><span class="brand-mark">v</span><span>Verimenta<span class="brand-dot">.</span></span></div>
    <div class="workspace-identity"><span class="workspace-monogram">V</span><div><strong>Ваше пространство</strong><p>Думать. Обсуждать.<br>Создавать.</p></div></div>
    <button class="workspace-search" data-action="search">${icon('search')}<span>Поиск по знаниям</span><kbd>⌘ K</kbd></button>
    <div class="sidebar-label"><span class="eyebrow">Рабочее пространство</span>${actionButton('new-community', 'plus', 'Создать сообщество')}</div>
    <div class="sidebar-scroll"><nav class="community-list" aria-label="Ваши сообщества">${state.communities.map(c => `<div><button class="community-link ${c.id === state.community?.id ? 'active' : ''}" data-action="select-community" data-id="${e(c.id)}" ${c.id === state.community?.id ? 'aria-current="true"' : ''}><span class="community-icon">${e(c.name.slice(0, 1).toUpperCase())}</span><span class="truncate">${e(c.name)}</span>${c.visibility === 'PRIVATE' ? icon('lock') : ''}</button>
      ${c.id === state.community?.id ? `<div class="channels">${state.channels.map(ch => `<button class="channel-link ${ch.id === state.channel?.id ? 'active' : ''}" data-action="select-channel" data-id="${e(ch.id)}" ${ch.id === state.channel?.id ? 'aria-current="true"' : ''}>${icon('hash')}<span class="truncate">${e(ch.name)}</span></button>`).join('')}
      ${state.permissions?.canUpdateCommunity ? '<button class="channel-link" data-action="new-channel">' + icon('plus') + 'Создать канал</button>' : ''}${state.channels.length ? '' : '<p class="sidebar-hint">Каналов пока нет</p>'}</div>` : ''}</div>`).join('') || '<p class="sidebar-hint">Создайте сообщество, чтобы начать обсуждение.</p>'}</nav></div>
    <button class="channel-link" data-action="new-community">${icon('plus')}Новое сообщество</button>
    <div class="sidebar-promo"><span class="promo-star">✦</span><h3>У каждой идеи<br>есть продолжение.</h3><p>Создайте сообщество и дайте знаниям вашей команды общий дом.</p><button data-action="new-community">Найти своё пространство ${icon("grid")}</button></div>
    <div class="sidebar-bottom"><div class="user-info">${avatar(state.user.username)}<div><strong>${e(state.user.username)}</strong><small>${e(state.user.email)}</small></div>${actionButton('profile', 'more', 'Ваш аккаунт')}</div></div>
    <button class="sidebar-logout" data-action="logout">${icon("logout")}Выйти из аккаунта</button>`;
}

function renderHeader() {
  const memberButton = $('[data-action="members"]');
  if (memberButton) memberButton.hidden = !state.permissions?.role;
  const aiButton = $('[data-action="toggle-ai"]');
  if (aiButton) { aiButton.disabled = !state.community; aiButton.setAttribute('aria-expanded', state.assistant ? 'true' : 'false'); }
}

async function loadCommunities(selectId) {
  if (!state.user) return;
  const sequence = state.sequence;
  const all = [];
  for (let page = 0; ; page++) {
    const result = await api(`/api/communities?page=${page}&size=100`);
    if (sequence !== state.sequence || !state.user) return;
    all.push(...result.items); if (!result.hasMore) break;
  }
  state.communities = all; renderSidebar();
  const target = all.find(c => c.id === (selectId || state.community?.id)) || all[0];
  if (target) await selectCommunity(target.id);
  else { state.community = null; state.channel = null; state.permissions = null; renderHeader(); renderMain(); }
}

async function selectCommunity(id) {
  saveDraft(); const sequence = ++state.sequence;
  state.community = state.communities.find(c => c.id === id); state.channel = null; state.channels = [];
  state.permissions = null; state.members = []; state.messages = []; state.documents = []; state.reply = null;
  state.aiScope = 'COMMUNITY'; state.threadId = null;
  state.aiResult = null; state.aiQuestion = ''; state.aiDraft = ''; aiSequence++; state.aiBusy = false; state.loading = true;
  renderSidebar(); renderHeader(); renderMain(); renderAssistant();
  try {
    const [permissions, first] = await Promise.all([api(`/api/communities/${id}/permissions`), api(`/api/communities/${id}/channels?size=100`)]);
    if (sequence !== state.sequence) return;
    const channels = [...first.items];
    for (let page = 1, more = first.hasMore; more; page++) { const next = await api(`/api/communities/${id}/channels?page=${page}&size=100`); if (sequence !== state.sequence) return; channels.push(...next.items); more = next.hasMore; }
    state.permissions = permissions; state.channels = channels; state.loading = false;
    renderSidebar(); renderHeader();
    if (channels.length) await selectChannel(channels[0].id);
    else { renderMain(); renderAssistant(); }
  } catch (error) {
    if (sequence !== state.sequence || !state.user) return;
    state.loading = false;
    $('#main').innerHTML = empty('Не удалось открыть сообщество', error.message, '<button class="button secondary" data-action="reload">Повторить</button>', 'lock');
  }
}

async function selectChannel(id) {
  saveDraft(); const sequence = ++state.sequence;
  state.channel = state.channels.find(ch => ch.id === id); state.messages = []; state.cursor = null; state.olderLoaded = false;
  state.documents = []; state.documentPage = 0; state.reply = null; state.loading = true;
  state.aiResult = null; state.aiQuestion = ''; state.aiDraft = ''; state.aiScope = 'CHANNEL'; state.aiBusy = false; aiSequence++;
  closeNav(); renderSidebar(); renderHeader(); renderMain(); renderAssistant();
  try {
    const [messages, documents] = await Promise.all([api(`/api/channels/${id}/messages`), api(`/api/channels/${id}/documents?size=50`)]);
    if (sequence !== state.sequence) return;
    state.messages = messages.items; state.cursor = messages.nextCursor; state.documents = documents; state.moreDocuments = documents.length === 50;
    state.loading = false; renderMain();
    if (state.tab === 'messages') scrollBottom();
  } catch (error) {
    if (sequence !== state.sequence || !state.user) return;
    state.loading = false; $('#view').innerHTML = empty('Не удалось загрузить материалы', error.message, '<button class="button secondary" data-action="reload-channel">Повторить</button>', 'refresh');
  }
}

function renderMain() {
  if (!$('#main')) return;
  if (!state.community) {
    $('#main').innerHTML = `<div class="welcome"><div class="eyebrow">Ваше пространство знаний</div><h1>Обсуждайте важное.<br>Сохраняйте полезное.</h1><p>Соберите команду или сообщество вокруг темы. Всё, что вы обсуждаете и изучаете, останется под рукой.</p><button class="button" data-action="new-community">${icon('plus')}Создать сообщество</button><div class="welcome-features"><div class="welcome-feature">${icon('chat')}<h3>Живые обсуждения</h3><p>Отдельные каналы для разных тем, ответы на сообщения и общий контекст.</p></div><div class="welcome-feature">${icon('file')}<h3>Материалы рядом</h3><p>Документы и полезные файлы — там же, где вы их обсуждаете.</p></div><div class="welcome-feature">${icon('sparkle')}<h3>Поиск по смыслу</h3><p>Находите нужные фрагменты в сообщениях и документах.</p></div></div></div>`;
    return;
  }
  const channel = state.channel;
  $('#main').innerHTML = `<div class="main-top"><nav class="breadcrumbs" aria-label="Путь к каналу"><span>Сообщества</span><span class="divider">›</span><span>${e(state.community.name)}</span>${channel ? `<span class="divider">›</span><span>${e(channel.name)}</span>` : ''}</nav><div class="eyebrow">Есть что обсудить</div><div class="section-heading"><div><h1>${e(channel?.name || state.community.name)}</h1><p>${e(channel?.description || state.community.description || 'Место для обсуждений, идей и полезных материалов.')}</p></div><div class="heading-actions">${channel ? `<button class="button secondary" data-action="reload-channel">${icon('refresh')}<span>Обновить</span></button>` : ''}${state.permissions?.canUpdateCommunity ? actionButton('settings', 'settings', 'Настройки сообщества') : ''}${channel && state.permissions?.canUpdateCommunity ? actionButton('channel-settings', 'more', 'Настройки канала') : ''}</div></div></div>
    <div class="discussion-layout"><section class="discussion-card" aria-label="Материалы сообщества">${channel ? `<nav class="tabs" aria-label="Материалы канала"><button class="tab ${state.tab === 'messages' ? 'active' : ''}" data-action="tab-messages" aria-pressed="${state.tab === 'messages'}">${icon('chat')}Сообщения <span class="count" id="message-count">${state.messages.length}${state.cursor ? '+' : ''}</span></button><button class="tab ${state.tab === 'documents' ? 'active' : ''}" data-action="tab-documents" aria-pressed="${state.tab === 'documents'}">${icon('file')}Документы${state.documents.length ? `<span class="count">${state.documents.length}${state.moreDocuments ? '+' : ''}</span>` : ''}</button><span class="publication-order">В порядке публикации</span></nav>` : ''}
    <div class="view" id="view">${state.loading ? loading() : ''}</div>${channel && state.tab === 'messages' ? '<div class="composer-wrap" id="composer-wrap"></div>' : ''}</section><aside class="conversation-guide"><span class="guide-symbol">${icon('chat')}</span><h2>Разговор со смыслом</h2><p>Добавьте контекст к вопросу, поделитесь опытом и помогите другим увидеть вашу точку зрения.</p><div class="guide-section"><h3>Одна мысль — одно сообщение</h3><p>Так проще читать историю и продолжать обсуждение.</p></div><div class="guide-permission">${icon('people')}<p>Публиковать сообщения могут участники сообщества.</p></div></aside></div>`;
  if (!state.loading) {
    if (!channel) $('#view').innerHTML = empty('Начните с первого канала', state.permissions?.canUpdateCommunity ? 'Создайте канал под тему, проект или общий разговор.' : 'В этом сообществе ещё нет каналов. Их может создать владелец или администратор.', state.permissions?.canUpdateCommunity ? '<button class="button" data-action="new-channel">' + icon('plus') + 'Создать канал</button>' : '', 'hash');
    else if (state.tab === 'messages') renderFeed();
    else renderDocuments();
  }
  if (channel && state.tab === 'messages') renderComposer();
}

function renderFeed() {
  const view = $('#view'); if (!view || state.tab !== 'messages') return;
  const ordered = [...state.messages].sort((a, b) => a.createdAt.localeCompare(b.createdAt) || (a.id < b.id ? -1 : 1));
  if ($('#message-count')) $('#message-count').textContent = `${state.messages.length}${state.cursor ? '+' : ''}`;
  view.innerHTML = `<div class="feed">${state.cursor ? '<div class="load-more"><button class="button ghost" data-action="older">Показать предыдущие сообщения</button></div>' : ''}
    ${ordered.map(m => {
      const name = m.authorUsername || memberName(m.authorId); const parent = state.messages.find(p => p.id === m.replyToId);
      const canDelete = state.permissions?.role && (m.authorId === state.user.id || state.permissions.canModerateMessages);
      return `<article class="message" id="message-${e(m.id)}">${avatar(name)}<div class="message-body"><div class="message-meta"><strong>${e(name)}</strong>${m.authorId === state.user.id ? '<span class="muted small">вы</span>' : ''}<time datetime="${e(m.createdAt)}">${e(new Intl.DateTimeFormat('ru', { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' }).format(new Date(m.createdAt)))}</time></div>
        ${m.replyToId ? `<div class="reply-preview">${icon('reply')}<button data-action="open-message" data-id="${e(m.replyToId)}">${e(parent?.content.slice(0, 100) || 'Ответ на сообщение')}</button></div>` : ''}
        <p class="message-content">${e(m.content)}</p></div><div class="message-actions">${state.permissions?.canPostMessages ? actionButton('reply', 'reply', 'Ответить', `data-id="${e(m.id)}"`) : ''}${actionButton('search-thread', 'sparkle', 'Найти в этой ветке', `data-id="${e(m.id)}"`)}${canDelete ? actionButton('delete-message', 'trash', 'Удалить сообщение', `data-id="${e(m.id)}"`) : ''}</div></article>`;
    }).join('') || empty('Пока здесь тихо', state.permissions?.canPostMessages ? 'Напишите первое сообщение, задайте вопрос или поделитесь идеей.' : 'Сообщения появятся здесь. Чтобы участвовать, вступите в сообщество.', '', 'chat')}</div>`;
}

function renderComposer() {
  const wrap = $('#composer-wrap'); if (!wrap) return;
  if (state.loading) { wrap.innerHTML = ''; return; }
  if (!state.permissions?.canPostMessages) {
    wrap.innerHTML = `<div class="join-banner"><div><strong>Присоединяйтесь к обсуждению</strong><p>Вступите в сообщество, чтобы писать сообщения и загружать файлы.</p></div><button class="button" data-action="join">Вступить</button></div>`; return;
  }
  wrap.innerHTML = `<form class="composer" id="message-form"><p class="composer-prompt">Ваша мысль может стать началом чего-то большего</p>${state.reply ? `<div class="reply-banner">${icon('reply')}<span>Ответ ${e(state.reply.authorUsername || memberName(state.reply.authorId))}: ${e(state.reply.content.slice(0, 60))}</span>${actionButton('cancel-reply', 'close', 'Отменить ответ')}</div>` : ''}
    <label class="sr-only" for="message-input">Сообщение в канале</label><textarea id="message-input" name="content" maxlength="10000" rows="4" placeholder="Напишите сообщение…" required>${e(state.drafts.get(state.channel.id) || '')}</textarea>
    <div class="composer-bottom"><span class="composer-shortcut"><kbd>⌘ / Ctrl</kbd> + <kbd>Enter</kbd><span id="message-length">${(state.drafts.get(state.channel.id) || '').length} / 10 000</span></span><button type="submit" class="button" ${state.drafts.get(state.channel.id)?.trim() ? '' : 'disabled'}>${icon('send')}Отправить</button></div></form>`;
  const input = $('#message-input');
  input.oninput = () => { state.drafts.set(state.channel.id, input.value); $('#message-length').textContent = `${input.value.length} / 10 000`; $('#message-form button[type="submit"]').disabled = !input.value.trim(); };
  input.onkeydown = event => { if (event.key === 'Enter' && (event.metaKey || event.ctrlKey) && !event.isComposing) { event.preventDefault(); $('#message-form').requestSubmit(); } };
  $('#message-form').onsubmit = sendMessage;
}

async function sendMessage(event) {
  event.preventDefault(); const input = $('#message-input'); const content = input.value.trim();
  if (!content) { input.focus(); return; }
  const sequence = state.sequence; const channel = state.channel.id; const replyToId = state.reply?.id || null;
  const button = event.submitter || $('#message-form button[type="submit"]'); button.disabled = true; input.disabled = true;
  try {
    const message = await api(`/api/channels/${channel}/messages`, { method: 'POST', body: { content, replyToId } });
    state.drafts.delete(channel);
    if (sequence !== state.sequence) return;
    state.messages.push(message); state.reply = null; renderFeed(); renderComposer(); scrollBottom(); $('#message-input')?.focus();
  } catch (error) { toast(error.message); }
  finally { button.disabled = false; input.disabled = false; }
}

function saveDraft() { if ($('#message-input') && state.channel) state.drafts.set(state.channel.id, $('#message-input').value); }
function scrollBottom() { const view = $('#view'); if (view) view.scrollTop = view.scrollHeight; }
function closeNav() { $('.workspace')?.classList.remove('nav-open'); $('[data-action="toggle-nav"]')?.setAttribute('aria-expanded', 'false'); }

async function olderMessages(button) {
  if (!state.cursor) return;
  const sequence = state.sequence; button.disabled = true;
  try {
    const view = $('#view'); const height = view.scrollHeight; const top = view.scrollTop;
    const result = await api(`/api/channels/${state.channel.id}/messages?before=${state.cursor}&limit=50`);
    if (sequence !== state.sequence) return;
    const ids = new Set(state.messages.map(m => m.id)); state.messages.push(...result.items.filter(m => !ids.has(m.id)));
    state.cursor = result.nextCursor; state.olderLoaded = true; renderFeed(); view.scrollTop = view.scrollHeight - height + top;
  } finally { button.disabled = false; }
}

const statusInfo = status => ({ UPLOADED: ['В очереди', 'amber'], PROCESSING: ['Обрабатывается', 'amber'], READY: ['В поиске', 'green'], FAILED: ['Ошибка обработки', 'red'] })[status] || ['Неизвестный статус', ''];
const docError = code => ({ DOCUMENT_HAS_NO_TEXT: 'В файле не найден текст. Для скана нужен OCR.', DOCUMENT_EXTRACTION_FAILED: 'Не удалось прочитать файл. Проверьте формат и защиту паролем.', DOCUMENT_TEXT_TOO_LARGE: 'Слишком много текста: допустимо до 200 000 символов.', PDF_TOO_MANY_PAGES: 'В PDF больше 200 страниц.', PDF_PROTECTED: 'Текст PDF защищён от извлечения.', DOCX_TOO_LARGE: 'Содержимое DOCX превышает допустимый объём.', INVALID_DOCUMENT_TEXT: 'Файл не содержит корректного текста.', CLOUDFLARE_HTTP_401: 'Сервис обработки пока не смог принять запрос.' })[code] || 'Не удалось обработать файл. Можно повторить попытку.';

function renderDocuments() {
  if (!$('#view') || state.tab !== 'documents') return;
  $('#view').innerHTML = `<div class="feed"><div class="docs-toolbar"><p>Материалы, которые помогают разобраться в теме</p>${state.permissions?.canPostMessages ? '<button class="button secondary" data-action="upload">' + icon('upload') + 'Загрузить файл</button>' : ''}</div>
    ${state.permissions?.canPostMessages ? `<div class="upload-zone" id="upload-zone">${icon('upload')}<p>Перетащите документ сюда</p><small>TXT, Markdown, PDF с текстом и DOCX · до 10 МиБ</small><button class="button secondary" data-action="upload">Выбрать файл</button></div><input id="file-input" type="file" accept=".txt,.md,.pdf,.docx" hidden>` : ''}
    ${state.documents.map(d => { const [status, color] = statusInfo(d.status); const manage = state.permissions?.role && (d.uploadedBy === state.user.id || state.permissions.canModerateMessages); return `<article class="document-row"><div class="document-symbol">${icon('file')}</div><div class="document-info"><strong title="${e(d.filename)}">${e(d.filename)}</strong><p>${bytes(d.sizeBytes)} · ${e(date(d.createdAt))}</p>${d.errorMessage ? `<p class="doc-error">${e(docError(d.errorMessage))}</p>` : ''}</div><span class="tag ${color}">${status}</span><div class="document-actions"><a class="icon-button" href="/api/documents/${e(d.id)}/download" aria-label="Скачать ${e(d.filename)}" title="Скачать">${icon('download')}</a>${manage && d.status === 'FAILED' ? actionButton('retry-document', 'refresh', 'Повторить обработку', `data-id="${e(d.id)}"`) : ''}${manage ? actionButton('delete-document', 'trash', 'Удалить документ', `data-id="${e(d.id)}"`) : ''}</div></article>`; }).join('') || empty('Документы будут здесь', 'Загрузите полезные материалы. После обработки их можно будет находить через поиск по знаниям.', '', 'file')}
    ${state.moreDocuments ? '<div class="load-more"><button class="button ghost" data-action="more-documents">Показать ещё</button></div>' : ''}</div>`;
  const input = $('#file-input'); if (input) input.onchange = () => uploadFile(input.files[0]);
  const zone = $('#upload-zone');
  if (zone) {
    zone.ondragover = event => { event.preventDefault(); zone.classList.add('dragging'); };
    zone.ondragleave = () => zone.classList.remove('dragging');
    zone.ondrop = event => { event.preventDefault(); zone.classList.remove('dragging'); if (event.dataTransfer.files.length > 1) toast('Загружайте по одному документу.'); else uploadFile(event.dataTransfer.files[0]); };
  }
}

async function uploadFile(file) {
  if (!file || state.uploadBusy) return;
  if (!/\.(txt|md|pdf|docx)$/i.test(file.name)) { toast('Выберите TXT, Markdown, PDF или DOCX.'); return; }
  if (file.size > 10 * 1024 * 1024 || !file.size) { toast('Размер файла должен быть от 1 байта до 10 МиБ.'); return; }
  state.uploadBusy = true;
  const sequence = state.sequence; const body = new FormData(); body.append('file', file);
  const zone = $('#upload-zone'); if (zone) zone.innerHTML = loading();
  try {
    const document = await api(`/api/channels/${state.channel.id}/documents`, { method: 'POST', body });
    if (sequence !== state.sequence) return;
    state.documents.unshift(document); toast('Документ загружен. Обработка продолжится в фоне.'); renderDocuments();
  } catch (error) { toast(error.message); if (sequence === state.sequence && state.user) renderDocuments(); }
  finally { state.uploadBusy = false; }
}

function renderAssistant() {
  const panel = $('#assistant'); if (!panel) return;
  panel.hidden = !state.assistant; renderHeader(); if (!state.assistant) return;
  const question = state.aiDraft;
  panel.innerHTML = `<div class="assistant-head"><div><div class="assistant-title">${icon('sparkle')}Verimenta</div><p>Поиск по материалам вашего пространства</p></div>${actionButton('close-ai', 'close', 'Закрыть ИИ-поиск')}</div>
    <div class="assistant-scope"><label for="ai-scope">Где искать</label><select id="ai-scope">${state.channel ? `<option value="CHANNEL" ${state.aiScope === 'CHANNEL' ? 'selected' : ''}>В канале #${e(state.channel.name)}</option>` : ''}<option value="COMMUNITY" ${state.aiScope === 'COMMUNITY' ? 'selected' : ''}>Во всём сообществе</option>${state.aiScope === 'THREAD' && state.threadId ? '<option value="THREAD" selected>В выбранной ветке</option>' : ''}</select></div>
    <div class="assistant-body" id="ai-body">${renderAiResult()}</div>
    <div class="assistant-composer"><form id="ai-form"><label class="sr-only" for="ai-input">Вопрос по материалам</label><textarea id="ai-input" maxlength="2000" placeholder="Что хотите найти?" required ${state.aiBusy ? 'disabled' : ''}>${e(question)}</textarea><div class="composer-bottom"><span>Только доступные вам материалы</span><button class="icon-button" aria-label="Найти ответ" type="submit" ${state.aiBusy || !state.community ? 'disabled' : ''}>${state.aiBusy ? '<span class="spinner"></span>' : icon('send')}</button></div></form><p class="assistant-note">Ответы стоит сверять с источниками.</p></div>`;
  $('#ai-scope').onchange = event => { state.aiScope = event.target.value; state.aiResult = null; renderAssistant(); };
  $('#ai-input').oninput = event => { state.aiDraft = event.target.value; };
  $('#ai-form').onsubmit = askAi;
  $('#ai-input').onkeydown = event => { if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) { event.preventDefault(); if (!state.aiBusy) $('#ai-form').requestSubmit(); } };
}

function renderAiResult() {
  if (state.aiBusy) return `<div class="ai-question">${e(state.aiQuestion)}</div>${loading()}`;
  const result = state.aiResult;
  if (!result) return `<div class="assistant-greeting"><h3>Меньше искать.<br>Больше понимать.</h3><p>Задайте вопрос — найдём подходящие фрагменты в обсуждениях и документах.</p></div><button class="suggestion" data-action="suggestion" data-question="Какие решения обсуждались в этом канале?">Какие решения здесь обсуждались?</button><button class="suggestion" data-action="suggestion" data-question="Какие материалы помогут разобраться в теме?">Что почитать по этой теме?</button><button class="suggestion" data-action="suggestion" data-question="Какие вопросы пока остались открытыми?">Какие вопросы остались открытыми?</button><p class="assistant-note">Результаты связаны с исходными сообщениями<br>и документами.</p>`;
  const note = result.outcome === 'MODEL_NOT_CONFIGURED' ? 'Генерация ответов пока не подключена. Ниже — найденные источники, а не готовый ответ ИИ.' : result.outcome === 'NO_CONTEXT' ? 'Попробуйте уточнить вопрос, выбрать сообщество целиком или дождаться обработки документов.' : result.outcome === 'SOURCES_UNAVAILABLE' ? 'Материалы изменились или стали недоступны. Выполните поиск заново.' : '';
  return `<div class="assistant-history"><span>По вашим материалам</span><button data-action="reset-ai">Новый вопрос</button></div><div class="ai-question">${e(result.question || state.aiQuestion)}</div>${note ? `<div class="ai-status">${e(note)}</div>` : ''}${result.outcome !== 'MODEL_NOT_CONFIGURED' && result.answer ? `<p class="ai-answer">${e(result.answer)}</p>` : ''}${result.status === 'FAILED' ? '<div class="form-error">Не удалось завершить поиск. Попробуйте ещё раз немного позже.</div>' : ''}
    ${result.sources?.length ? `<span class="ai-sources-title">${result.sources.length} ${({ one: 'источник', few: 'источника', many: 'источников', other: 'источника' })[new Intl.PluralRules('ru').select(result.sources.length)]} по вашему запросу</span>${result.sources.map(s => `<details class="source-card"><summary><span class="source-label">${e(s.label)}</span>${e(s.title || 'Сообщение')} ${s.cited ? '· использован в ответе' : ''}</summary><p>${e(s.text)}</p><button class="text-button" data-action="open-source" data-id="${e(s.messageId || s.documentId)}" data-type="${s.messageId ? 'message' : 'document'}">Открыть источник</button></details>`).join('')}` : ''}`;
}

async function askAi(event) {
  event.preventDefault(); if (state.aiBusy || !state.community) return;
  const question = $('#ai-input').value.trim(); if (!question) return;
  const scopeType = $('#ai-scope').value;
  const scopeId = scopeType === 'COMMUNITY' ? state.community.id : scopeType === 'THREAD' ? state.threadId : state.channel?.id;
  if (!scopeId) { toast('Сначала выберите канал или сообщество.'); return; }
  const sequence = ++aiSequence;
  state.aiQuestion = question; state.aiDraft = ''; state.aiBusy = true; state.aiResult = null; renderAssistant();
  try {
    const result = await api('/api/ai/ask', { method: 'POST', body: { question, scopeType, scopeId } });
    if (sequence !== aiSequence || !state.user) return;
    state.aiResult = result; state.aiHistory.unshift(result.id);
  } catch (error) {
    if (sequence !== aiSequence || !state.user) return;
    if (error.data?.id) state.aiResult = error.data;
    toast(error.message);
  } finally {
    if (sequence === aiSequence && state.user) { state.aiBusy = false; renderAssistant(); }
  }
}

function openAssistant() { if (!state.community) return; state.assistant = true; if (!state.channel) state.aiScope = 'COMMUNITY'; renderAssistant(); $('#ai-input')?.focus(); }

function communityForm(edit = false) {
  const community = state.community; const id = community?.id;
  modal(edit ? 'Настройки сообщества' : 'Новое сообщество', `<label class="field"><span>Название</span><input name="name" maxlength="100" value="${e(edit ? community.name : '')}" placeholder="Например, продуктовая команда" required></label><label class="field"><span>О чём ваше сообщество</span><textarea name="description" maxlength="5000" placeholder="Коротко о темах и целях">${e(edit ? community.description : '')}</textarea></label><label class="field"><span>Кто может видеть материалы</span><select name="visibility"><option value="PUBLIC" ${!edit || community.visibility === 'PUBLIC' ? 'selected' : ''}>Открытое — любой пользователь Verimenta</option><option value="PRIVATE" ${edit && community.visibility === 'PRIVATE' ? 'selected' : ''}>Закрытое — только участники</option></select><small>В открытое сообщество можно вступить самостоятельно. В закрытое участников добавляет администратор.</small></label>${submit(edit ? 'Сохранить изменения' : 'Создать сообщество')}${edit ? `<div class="settings-section"><h3>Участие и управление</h3>${state.permissions?.canTransferOwnership ? '<button type="button" class="button secondary" data-action="transfer">Передать владение</button>' : ''}${state.permissions?.canLeave ? '<button type="button" class="button secondary" data-action="leave">Выйти из сообщества</button>' : ''}${state.permissions?.canDeleteCommunity ? '<p class="form-hint">Удаление сообщества затронет все каналы, сообщения и документы.</p><button type="button" class="button danger" data-action="delete-community">Удалить сообщество</button>' : ''}</div>` : ''}`, async data => {
    const result = await api(edit ? `/api/communities/${id}` : '/api/communities', { method: edit ? 'PUT' : 'POST', body: Object.fromEntries(data) });
    $('#dialog').close(); await loadCommunities(result.id); toast(edit ? 'Изменения сохранены' : 'Сообщество создано. Добавьте первый канал.');
  });
}

function channelForm(edit = false) {
  const channel = state.channel; const communityId = state.community.id;
  modal(edit ? 'Настройки канала' : 'Новый канал', `<label class="field"><span>Название канала</span><input name="name" maxlength="100" value="${e(edit ? channel.name : '')}" placeholder="Например, общение" required></label><label class="field"><span>Описание</span><textarea name="description" maxlength="5000" placeholder="Что обсуждаем в этом канале">${e(edit ? channel.description : '')}</textarea></label>${submit(edit ? 'Сохранить' : 'Создать канал')}${edit ? '<div class="settings-section"><p>Сообщения и документы канала тоже будут удалены.</p><button type="button" class="button danger" data-action="delete-channel">Удалить канал</button></div>' : ''}`, async data => {
    const result = await api(edit ? `/api/channels/${channel.id}` : `/api/communities/${communityId}/channels`, { method: edit ? 'PUT' : 'POST', body: Object.fromEntries(data) });
    $('#dialog').close();
    if (state.community?.id === communityId) { const index = state.channels.findIndex(c => c.id === result.id); if (index >= 0) state.channels[index] = result; else state.channels.push(result); await selectChannel(result.id); }
    toast(edit ? 'Канал обновлён' : 'Канал создан');
  });
}

async function loadMembers() {
  const id = state.community.id; const all = [];
  for (let page = 0; ; page++) { const result = await api(`/api/communities/${id}/members?page=${page}&size=100`); all.push(...result.items); if (!result.hasMore) break; }
  if (state.community?.id !== id) return false;
  state.members = all; return true;
}

async function membersDialog() {
  if (!state.permissions?.role) return;
  if (!await loadMembers()) return;
  const id = state.community.id; const actorRole = state.permissions.role;
  modal('Участники сообщества', `${state.permissions.canManageMembers ? `<div class="member-invite"><h3>Добавить участника</h3><label class="field"><span>Email зарегистрированного пользователя</span><input type="email" name="email" placeholder="colleague@example.com" required></label><label class="field"><span>Роль</span><select name="role"><option value="MEMBER">Участник</option><option value="MODERATOR">Модератор</option>${actorRole === 'OWNER' ? '<option value="ADMIN">Администратор</option>' : ''}</select></label><button type="submit" class="button secondary">${icon('plus')}Добавить</button></div>` : ''}
    <p class="form-hint">${state.members.length} участников · роли определяют доступ к управлению</p>
    ${state.members.map(m => { const manageable = m.role !== 'OWNER' && state.permissions.canManageMembers && (actorRole === 'OWNER' || m.role !== 'ADMIN'); return `<div class="member-row">${avatar(m.username || memberName(m.userId))}<div><strong>${e(m.username || memberName(m.userId))}${m.userId === state.user.id ? ' · вы' : ''}</strong><small>${roleName(m.role)}</small></div>${manageable ? `<select data-member-role="${e(m.userId)}" aria-label="Роль ${e(m.username || 'участника')}">${['MEMBER', 'MODERATOR', ...(actorRole === 'OWNER' ? ['ADMIN'] : [])].map(role => `<option value="${role}" ${m.role === role ? 'selected' : ''}>${roleName(role)}</option>`).join('')}</select>${actionButton('remove-member', 'close', 'Исключить участника', `data-id="${e(m.userId)}"`)}` : `<span class="tag">${roleName(m.role)}</span>`}</div>`; }).join('')}`, async data => {
    await api(`/api/communities/${id}/members/by-email`, { method: 'POST', body: Object.fromEntries(data) }); toast('Участник добавлен'); await membersDialog();
  });
  document.querySelectorAll('[data-member-role]').forEach(select => { select.onchange = async () => {
    select.disabled = true;
    try { await api(`/api/communities/${id}/members/${select.dataset.memberRole}`, { method: 'PATCH', body: { role: select.value } }); toast('Роль обновлена'); await membersDialog(); }
    catch (error) { toast(error.message); await membersDialog(); }
  }; });
}

async function transferDialog() {
  if (!await loadMembers()) return;
  const candidates = state.members.filter(m => m.userId !== state.user.id);
  if (!candidates.length) { toast('Сначала добавьте другого участника в сообщество.'); return; }
  const id = state.community.id;
  modal('Передать владение', `<p class="dialog-description">Новый владелец получит полный контроль. Ваша роль изменится на администратора.</p><label class="field"><span>Новый владелец</span><select name="userId">${candidates.map(m => `<option value="${e(m.userId)}">${e(m.username || memberName(m.userId))}</option>`).join('')}</select></label>${submit('Передать владение')}`, async data => {
    await api(`/api/communities/${id}/ownership`, { method: 'POST', body: Object.fromEntries(data) }); $('#dialog').close(); await selectCommunity(id); toast('Владение передано');
  });
}

async function openMessage(id) {
  const message = await api(`/api/messages/${id}`);
  modal('Сообщение', `<p class="form-hint">${e(message.authorUsername || memberName(message.authorId))} · ${e(date(message.createdAt))}, ${e(time(message.createdAt))}</p><div class="source-view">${e(message.content)}</div>`);
}

async function openDocument(id) {
  const document = await api(`/api/documents/${id}`); const [status, color] = statusInfo(document.status);
  modal(document.filename, `<span class="tag ${color}">${status}</span><p class="dialog-description" style="margin-top:16px">${bytes(document.sizeBytes)} · ${e(date(document.createdAt))}</p>${document.errorMessage ? `<p class="form-error">${e(docError(document.errorMessage))}</p>` : ''}<a class="button" href="/api/documents/${e(id)}/download">${icon('download')}Скачать оригинал</a>`);
}

async function handleAction(button) {
  const action = button.dataset.action; const id = button.dataset.id;
  switch (action) {
    case 'auth-login': state.authMode = 'login'; showAuth(); break;
    case 'auth-register': state.authMode = 'register'; showAuth(); break;
    case 'toggle-nav': { const open = $('.workspace').classList.toggle('nav-open'); button.setAttribute('aria-expanded', String(open)); break; }
    case 'close-nav': closeNav(); break;
    case 'select-community': await selectCommunity(id); break;
    case 'select-channel': await selectChannel(id); break;
    case 'new-community': communityForm(); break;
    case 'new-channel': channelForm(); break;
    case 'settings': communityForm(true); break;
    case 'channel-settings': channelForm(true); break;
    case 'reload': await loadCommunities(); break;
    case 'reload-channel': await selectChannel(state.channel.id); break;
    case 'tab-messages': saveDraft(); state.tab = 'messages'; renderMain(); scrollBottom(); break;
    case 'tab-documents': saveDraft(); state.tab = 'documents'; renderMain(); break;
    case 'older': await olderMessages(button); break;
    case 'reply': saveDraft(); state.reply = state.messages.find(m => m.id === id); renderComposer(); $('#message-input')?.focus(); break;
    case 'cancel-reply': saveDraft(); state.reply = null; renderComposer(); $('#message-input')?.focus(); break;
    case 'open-message': await openMessage(id); break;
    case 'delete-message': confirmAction('Удалить сообщение?', 'Сообщение исчезнет из обсуждения и поиска.', async () => { await api(`/api/messages/${id}`, { method: 'DELETE' }); state.messages = state.messages.filter(m => m.id !== id); if (state.reply?.id === id) { saveDraft(); state.reply = null; renderComposer(); } renderFeed(); }); break;
    case 'upload': $('#file-input')?.click(); break;
    case 'more-documents': { const sequence = state.sequence; const next = await api(`/api/channels/${state.channel.id}/documents?page=${state.documentPage + 1}&size=50`); if (sequence !== state.sequence) break; state.documentPage++; state.documents.push(...next); state.moreDocuments = next.length === 50; renderDocuments(); break; }
    case 'retry-document': { const sequence = state.sequence; const result = await api(`/api/documents/${id}/retry`, { method: 'POST' }); if (sequence !== state.sequence) break; state.documents = state.documents.map(d => d.id === id ? result : d); renderDocuments(); toast('Повторная обработка запущена'); break; }
    case 'delete-document': confirmAction('Удалить документ?', 'Оригинал и его данные в поиске будут удалены.', async () => { await api(`/api/documents/${id}`, { method: 'DELETE' }); state.documents = state.documents.filter(d => d.id !== id); renderDocuments(); }); break;
    case 'toggle-ai': if (state.assistant) { state.assistant = false; renderAssistant(); } else openAssistant(); break;
    case 'close-ai': state.assistant = false; renderAssistant(); break;
    case 'search': openAssistant(); break;
    case 'search-thread': state.threadId = id; state.aiScope = 'THREAD'; state.aiResult = null; openAssistant(); break;
    case 'suggestion': state.aiDraft = button.dataset.question; $('#ai-input').value = state.aiDraft; $('#ai-input').focus(); break;
    case 'reset-ai': state.aiResult = null; state.aiQuestion = ''; state.aiDraft = ''; renderAssistant(); $('#ai-input').value = ''; $('#ai-input').focus(); break;
    case 'open-source': if (button.dataset.type === 'message') await openMessage(id); else await openDocument(id); break;
    case 'join': { const communityId = state.community.id; await api(`/api/communities/${communityId}/join`, { method: 'POST' }); await selectCommunity(communityId); toast('Вы в сообществе. Добро пожаловать!'); break; }
    case 'members': await membersDialog(); break;
    case 'transfer': await transferDialog(); break;
    case 'remove-member': { const name = memberName(id); confirmAction('Исключить участника?', `${name} потеряет доступ к закрытым материалам сообщества.`, async () => { await api(`/api/communities/${state.community.id}/members/${id}`, { method: 'DELETE' }); toast('Участник исключён'); }); break; }
    case 'leave': confirmAction('Выйти из сообщества?', 'Вы потеряете возможность публиковать сообщения. Для возврата в закрытое сообщество потребуется администратор.', async () => { await api(`/api/communities/${state.community.id}/leave`, { method: 'POST' }); await loadCommunities(); }, 'Выйти'); break;
    case 'delete-community': { const communityId = state.community.id; confirmAction('Удалить сообщество?', 'Все каналы, сообщения и документы будут удалены. Это действие нельзя отменить.', async () => { await api(`/api/communities/${communityId}`, { method: 'DELETE' }); state.community = null; await loadCommunities(); }); break; }
    case 'delete-channel': { const channelId = state.channel.id; const communityId = state.community.id; confirmAction('Удалить канал?', 'Вместе с каналом будут удалены все его сообщения и документы.', async () => { await api(`/api/channels/${channelId}`, { method: 'DELETE' }); await selectCommunity(communityId); }); break; }
    case 'profile': modal('Ваш аккаунт', `<div class="user-info">${avatar(state.user.username, true)}<div><strong>${e(state.user.username)}</strong><p class="muted small">${e(state.user.email)}</p></div></div><p class="form-hint">Авторизация действует ограниченное время. Если сеанс завершится, просто войдите снова.</p><div class="dialog-actions spread">${state.permissions?.canLeave ? '<button type="button" class="button secondary" data-action="leave">Выйти из сообщества</button>' : ''}<button type="button" class="button secondary" data-action="logout">${icon('logout')}Выйти из аккаунта</button></div>`); break;
    case 'logout': await api('/api/auth/logout', { method: 'POST' }); showAuth(); toast('Вы вышли из аккаунта'); break;
  }
}

document.addEventListener('click', event => {
  const button = event.target.closest('[data-action]'); if (!button || button.disabled) return;
  handleAction(button).catch(error => toast(error.message));
});
document.addEventListener('keydown', event => {
  if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k' && state.user && state.community) { event.preventDefault(); openAssistant(); }
  if (event.key === 'Escape' && !$('#dialog').open) { if (state.assistant) { state.assistant = false; renderAssistant(); } closeNav(); }
});
window.addEventListener('auth-required', () => { if (!authVisible) showAuth('Сеанс завершён. Войдите снова, чтобы продолжить.'); });

async function poll() {
  if (!state.user || !state.channel || state.loading || state.pollBusy || state.uploadBusy || document.visibilityState !== 'visible' || $('#dialog').open) return;
  const sequence = state.sequence; const id = state.channel.id; state.pollBusy = true;
  try {
    const permissions = await api(`/api/communities/${state.community.id}/permissions`);
    if (sequence !== state.sequence) return;
    const permissionsChanged = JSON.stringify(permissions) !== JSON.stringify(state.permissions);
    state.permissions = permissions;
    if (state.tab === 'messages') {
      const result = await api(`/api/channels/${id}/messages`); if (sequence !== state.sequence) return;
      const previous = JSON.stringify(state.messages);
      const boundary = result.items.at(-1);
      const older = state.olderLoaded && boundary ? state.messages.filter(m => m.createdAt < boundary.createdAt || (m.createdAt === boundary.createdAt && m.id < boundary.id)) : [];
      state.messages = [...result.items, ...older]; if (!state.olderLoaded) state.cursor = result.nextCursor;
      if (JSON.stringify(state.messages) !== previous) { const view = $('#view'); const bottom = view.scrollHeight - view.scrollTop - view.clientHeight < 100; const top = view.scrollTop; renderFeed(); if (bottom) scrollBottom(); else view.scrollTop = top; }
      if (permissionsChanged) { saveDraft(); renderComposer(); }
    } else {
      const result = []; let lastPage = [];
      for (let page = 0; page <= state.documentPage; page++) {
        lastPage = await api(`/api/channels/${id}/documents?page=${page}&size=50`);
        if (sequence !== state.sequence || state.uploadBusy) return;
        result.push(...lastPage);
        if (lastPage.length < 50) break;
      }
      state.moreDocuments = lastPage.length === 50;
      if (JSON.stringify(result) !== JSON.stringify(state.documents)) { state.documents = result; renderDocuments(); }
    }
    if (permissionsChanged) { renderSidebar(); renderHeader(); }
  } catch (error) {
    if (sequence === state.sequence && error.status === 404) { toast('Доступ к сообществу изменился. Обновляем пространство.'); await loadCommunities(); }
  } finally { state.pollBusy = false; }
}
setInterval(poll, 8000);

try {
  state.user = await api('/api/auth/me', { silent401: true }); authVisible = false; renderShell();
  try { await loadCommunities(); } catch (error) { $('#main').innerHTML = empty('Не удалось загрузить пространство', error.message, '<button class="button secondary" data-action="reload">Повторить</button>', 'refresh'); }
} catch (error) { showAuth(error.status === 401 ? '' : error.message); }
