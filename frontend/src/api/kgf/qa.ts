export interface QaAvailability {
  enabled: boolean;
  microphone: boolean;
  speech: boolean;
  message: string;
}
export interface QaSession {
  sessionId: string;
  expiresAt: number;
}
export interface QaEvent {
  event: string;
  data: { text?: string; id?: string; message?: string; truncated?: boolean };
}

const base = (courseId: string) => `${import.meta.env.VITE_APP_BASE_API}/kgf/public/course/${encodeURIComponent(courseId)}/qa`;
async function fetchQa<T>(
  courseId: string,
  path: string,
  signal: AbortSignal,
  body: object | FormData | undefined,
  consume: (response: Response, boundedSignal: AbortSignal) => Promise<T>
): Promise<T> {
  const controller = new AbortController();
  const cancel = () => controller.abort();
  signal.addEventListener('abort', cancel, { once: true });
  if (signal.aborted) cancel();
  let expired = false;
  const timeout = path === '/stream' ? 70000 : ['/speech', '/transcribe'].includes(path) ? 90000 : 15000;
  const timer = setTimeout(() => {
    expired = true;
    controller.abort();
  }, timeout);
  try {
    const multipart = body instanceof FormData;
    const response = await fetch(base(courseId) + path, {
      method: body ? 'POST' : 'GET',
      signal: controller.signal,
      credentials: 'same-origin',
      headers: { clientid: import.meta.env.VITE_APP_CLIENT_ID, ...(body && !multipart ? { 'Content-Type': 'application/json' } : {}) },
      body: body ? (multipart ? body : JSON.stringify(body)) : undefined
    });
    if (!response.ok) {
      const failure = await response.json().catch(() => ({}));
      throw new Error(failure.msg || '问答请求失败，请稍后重试');
    }
    return await consume(response, controller.signal);
  } catch (error) {
    if (expired) throw new Error('问答请求超时，已接收的文字保留');
    throw error;
  } finally {
    clearTimeout(timer);
    signal.removeEventListener('abort', cancel);
  }
}
async function jsonResult<T>(response: Response): Promise<T> {
  const json = await response.json();
  if (json.code !== 200) throw new Error(json.msg || '问答功能暂不可用');
  return json.data as T;
}
export async function qaAvailability(id: string, signal: AbortSignal) {
  return fetchQa(id, '/status', signal, undefined, (response) => jsonResult<QaAvailability>(response));
}
export async function createQaSession(id: string, lang: string, signal: AbortSignal) {
  return fetchQa(id, '/session', signal, { lang }, (response) => jsonResult<QaSession>(response));
}

/** 按真实 SSE 事件增量交付，网络分片与 UTF-8 字符分片可以跨任意边界。 */
export async function readQaEvents(response: Response, onEvent: (event: QaEvent) => void, signal: AbortSignal) {
  if (!response.headers.get('Content-Type')?.startsWith('text/event-stream')) {
    await jsonResult(response);
    throw new Error('服务器没有返回流式回答');
  }
  const reader = response.body?.getReader();
  if (!reader) throw new Error('浏览器不支持流式回答');
  const decoder = new TextDecoder();
  let buffer = '';
  let total = 0;
  const cancelRead = () => {
    void reader.cancel().catch(() => undefined);
  };
  signal.addEventListener('abort', cancelRead, { once: true });
  try {
    while (true) {
      if (signal.aborted) throw new DOMException('已停止', 'AbortError');
      const result = await reader.read();
      if (signal.aborted) throw new DOMException('已停止', 'AbortError');
      if (result.done) break;
      total += result.value.byteLength;
      if (total > 512 * 1024) throw new Error('回答超过大小限制，已接收的文字保留');
      buffer = (buffer + decoder.decode(result.value, { stream: true })).replace(/\r\n/g, '\n');
      let separator = buffer.indexOf('\n\n');
      while (separator >= 0) {
        const block = buffer.slice(0, separator);
        buffer = buffer.slice(separator + 2);
        let event = 'message';
        const data: string[] = [];
        for (const line of block.split('\n')) {
          if (line.startsWith('event:')) event = line.slice(6).trim();
          if (line.startsWith('data:')) data.push(line.slice(5).trimStart());
        }
        if (data.length) {
          const payload = JSON.parse(data.join('\n'));
          onEvent({ event, data: payload });
          if (event === 'error') throw new Error(payload.message || '回答中断，已接收的文字保留');
          if (event === 'done') return;
        }
        separator = buffer.indexOf('\n\n');
      }
      if (buffer.length > 64 * 1024) throw new Error('回答事件过大，已停止读取');
    }
    throw new Error('连接中断，已接收的文字保留');
  } finally {
    signal.removeEventListener('abort', cancelRead);
    await reader.cancel().catch(() => undefined);
    reader.releaseLock();
  }
}

export async function streamQa(id: string, sessionId: string, question: string, signal: AbortSignal, onEvent: (event: QaEvent) => void) {
  return fetchQa(id, '/stream', signal, { sessionId, question }, (response, boundedSignal) => readQaEvents(response, onEvent, boundedSignal));
}
export async function transcribeQa(id: string, sessionId: string, file: File, signal: AbortSignal) {
  const form = new FormData();
  form.append('sessionId', sessionId);
  form.append('file', file);
  return fetchQa(id, '/transcribe', signal, form, (response) => jsonResult<{ text: string }>(response));
}
export async function speechQa(id: string, sessionId: string, segmentId: string, signal: AbortSignal): Promise<Blob> {
  return fetchQa(id, '/speech', signal, { sessionId, segmentId }, async (response) => {
    if (!response.headers.get('Content-Type')?.startsWith('audio/')) {
      await jsonResult(response);
      throw new Error('语音生成失败，文字仍保留');
    }
    const blob = await response.blob();
    if (!blob.size || blob.size > 10 * 1024 * 1024) throw new Error('语音响应无效');
    return blob;
  });
}
