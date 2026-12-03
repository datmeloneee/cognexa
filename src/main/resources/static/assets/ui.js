export const escape = (value = '') => String(value ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
const paths = {
  grid: '<rect x="3" y="3" width="7" height="7"/><rect x="14" y="3" width="7" height="7"/><rect x="3" y="14" width="7" height="7"/><rect x="14" y="14" width="7" height="7"/>',
  search: '<circle cx="10.8" cy="10.8" r="6.6"/><path d="m16 16 4.3 4.3"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  close: '<path d="m6 6 12 12M18 6 6 18"/>',
  hash: '<path d="m10 3-4 18M18 3l-4 18M4 9h17M3 15h17"/>',
  chat: '<path d="M20 11.5a8 8 0 0 1-8 8H5l-3 2v-10a9 9 0 1 1 18 0Z"/><path d="M7 9h8M7 13h5"/>',
  file: '<path d="M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9Z"/><path d="M14 3v6h6M8 14h8M8 17h5"/>',
  sparkle: '<path d="m12 3 2.5 6.5L21 12l-6.5 2.5L12 21l-2.5-6.5L3 12l6.5-2.5Z"/>',
  people: '<circle cx="9" cy="8" r="3"/><path d="M3 21v-3a6 6 0 0 1 12 0v3M16 5a3 3 0 0 1 0 6M21 21v-3a6 6 0 0 0-3-5"/>',
  settings: '<path d="M4 7h16M4 17h16"/><circle cx="9" cy="7" r="3"/><circle cx="16" cy="17" r="3"/>',
  lock: '<rect x="5" y="10" width="14" height="11" rx="2"/><path d="M8 10V7a4 4 0 0 1 8 0v3"/>',
  globe: '<circle cx="12" cy="12" r="9"/><ellipse cx="12" cy="12" rx="4" ry="9"/><path d="M3 12h18"/>',
  more: '<circle cx="5" cy="12" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="19" cy="12" r="1"/>',
  send: '<path d="m21 3-6 18-4-8-8-4 18-6ZM11 13 21 3"/>',
  reply: '<path d="m9 5-6 6 6 6M3 11h10a7 7 0 0 1 7 7"/>',
  trash: '<path d="M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7M14 10v7"/>',
  upload: '<path d="M12 16V3m-5 5 5-5 5 5M4 16v5h16v-5"/>',
  down: '<path d="m6 9 6 6 6-6"/>',
  download: '<path d="M12 3v12m-5-5 5 5 5-5M4 17v4h16v-4"/>',
  logout: '<path d="M9 3H4v18h5M13 7l5 5-5 5M8 12h10"/>',
  menu: '<path d="M4 6h16M4 12h16M4 18h16"/>',
  check: '<path d="m5 12 4 4L19 6"/>',
  refresh: '<path d="M20 6v5h-5M4 18v-5h5M19 9a7.5 7.5 0 0 0-13-4M5 15a7.5 7.5 0 0 0 13 4"/>',
  book: '<path d="M12 5C8 2 4 3 3 4v15c3-2 6-1 9 1 3-2 6-3 9-1V4c-3-1-6-2-9 1Zm0 0v15"/>',
  link: '<path d="m10 14 4-4M8 16l-1 1a4 4 0 0 1-6-6l5-5a4 4 0 0 1 6 0M16 8l1-1a4 4 0 0 1 6 6l-5 5a4 4 0 0 1-6 0"/>',
};
export const icon = name => `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${paths[name] || paths.file}</svg>`;
export const avatar = (name, large = false) => `<span class="avatar ${large ? 'large' : ''}" aria-hidden="true">${escape(String(name || '?').slice(0, 2).toUpperCase())}</span>`;
export const roleName = role => ({ OWNER: 'Владелец', ADMIN: 'Администратор', MODERATOR: 'Модератор', MEMBER: 'Участник' })[role] || 'Гость';
export const date = value => new Intl.DateTimeFormat('ru', { day: 'numeric', month: 'long' }).format(new Date(value));
export const time = value => new Intl.DateTimeFormat('ru', { hour: '2-digit', minute: '2-digit' }).format(new Date(value));
export const bytes = n => n < 1024 ? `${n} Б` : n < 1048576 ? `${Math.round(n / 1024)} КБ` : `${(n / 1048576).toFixed(1)} МБ`;
export function toast(message) {
  const element = document.querySelector('#toast');
  element.textContent = message; element.hidden = false;
  clearTimeout(toast.timer); toast.timer = setTimeout(() => { element.hidden = true; }, 5000);
}
export function empty(title, text, action = '', symbol = 'chat') {
  return `<div class="empty-state"><span class="empty-icon">${icon(symbol)}</span><h2>${escape(title)}</h2><p>${escape(text)}</p>${action}</div>`;
}
export function loading() { return '<div class="loading" role="status"><span class="spinner"></span>Загружаем…</div>'; }
export function modal(title, body, onSubmit) {
  const dialog = document.querySelector('#dialog');
  if (dialog.open) dialog.close();
  dialog.innerHTML = `<div class="dialog-head"><h2 id="dialog-title">${escape(title)}</h2><button class="icon-button" type="button" data-close-dialog aria-label="Закрыть">${icon('close')}</button></div><form id="dialog-form">${body}<p class="form-error" id="dialog-error" role="alert" hidden></p></form>`;
  dialog.querySelector('[data-close-dialog]').onclick = () => dialog.close();
  dialog.onclick = event => { if (event.target === dialog) { const rect = dialog.getBoundingClientRect(); if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) dialog.close(); } };
  if (onSubmit) dialog.querySelector('form').onsubmit = async event => {
    event.preventDefault();
    const submit = event.submitter;
    const errorElement = dialog.querySelector('#dialog-error'); errorElement.hidden = true;
    if (submit) submit.disabled = true;
    try { await onSubmit(new FormData(event.target)); }
    catch (error) { errorElement.textContent = error.message; errorElement.hidden = false; }
    finally { if (submit) submit.disabled = false; }
  };
  dialog.showModal();
  return dialog;
}
export function confirmAction(title, text, callback, label = 'Удалить') {
  modal(title, `<p class="dialog-description">${escape(text)}</p><div class="dialog-actions"><button type="button" class="button secondary" data-cancel>Отмена</button><button type="submit" class="button danger">${escape(label)}</button></div>`, async () => { await callback(); document.querySelector('#dialog').close(); });
  document.querySelector('[data-cancel]').onclick = () => document.querySelector('#dialog').close();
}
