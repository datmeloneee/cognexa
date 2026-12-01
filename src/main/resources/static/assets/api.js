export class ApiError extends Error {
  constructor(status, message, data) { super(message); this.status = status; this.data = data; }
}

const details = {
  'Username or email is already registered': 'Это имя или email уже заняты.',
  'Channel name is already in use': 'Канал с таким названием уже существует.',
  'User is already a member': 'Пользователь уже в сообществе.',
  'Transfer ownership before leaving the community': 'Перед выходом передайте владение другому участнику.',
  'Document processing is disabled': 'Обработка документов сейчас отключена. Попробуйте позже.',
  'Only failed documents can be retried': 'Повторная обработка доступна только после ошибки.',
  'Supported formats: TXT, MD, PDF, DOCX': 'Поддерживаются TXT, Markdown, PDF и DOCX.',
  'Password must not exceed 72 UTF-8 bytes': 'Пароль слишком длинный: допустимо до 72 байт в UTF-8.',
};

export async function api(path, { method = 'GET', body, signal, silent401 = false } = {}) {
  const headers = { Accept: 'application/json' };
  try {
    if (!['GET', 'HEAD'].includes(method)) {
      const csrfResponse = await fetch('/api/auth/csrf', { credentials: 'same-origin', cache: 'no-store', signal });
      if (!csrfResponse.ok) throw new ApiError(csrfResponse.status, 'Не удалось подготовить запрос. Обновите страницу.');
      const csrf = await csrfResponse.json();
      headers[csrf.headerName] = csrf.token;
    }
    let payload = body;
    if (body !== undefined && !(body instanceof FormData)) { headers['Content-Type'] = 'application/json'; payload = JSON.stringify(body); }
    const response = await fetch(path, { method, headers, body: payload, signal, credentials: 'same-origin', cache: 'no-store' });
    const data = response.status === 204 ? null : await response.json().catch(() => null);
    if (!response.ok) {
      if (response.status === 401 && !silent401) window.dispatchEvent(new Event('auth-required'));
      const fallback = {
        400: 'Проверьте заполненные поля.', 401: 'Войдите, чтобы продолжить.',
        403: 'Для этого действия не хватает прав. Если доступ изменился, обновите страницу.',
        404: 'Материал не найден или больше недоступен.', 409: 'Данные изменились. Обновите страницу и попробуйте снова.',
        413: 'Файл слишком большой. Максимальный размер — 10 МиБ.', 429: 'Слишком много запросов. Попробуйте немного позже.',
        502: 'Сервис ИИ вернул некорректный ответ. Попробуйте позже.', 503: 'Сервис временно недоступен. Попробуйте позже.',
      };
      throw new ApiError(response.status, details[data?.detail] || fallback[response.status] || 'Не удалось выполнить действие. Попробуйте ещё раз.', data);
    }
    return data;
  } catch (error) {
    if (error instanceof ApiError || error.name === 'AbortError') throw error;
    throw new ApiError(0, 'Нет связи с сервером. Проверьте подключение и повторите попытку.');
  }
}
