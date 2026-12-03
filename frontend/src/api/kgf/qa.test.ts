import { afterEach, describe, expect, it, vi } from 'vitest';
import { qaAvailability, readQaEvents, type QaEvent } from './qa';

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

function response(text: string, chunks = 3) {
  const bytes = new TextEncoder().encode(text);
  return new Response(
    new ReadableStream({
      start(controller) {
        for (let offset = 0; offset < bytes.length; offset += chunks) controller.enqueue(bytes.slice(offset, offset + chunks));
        controller.close();
      }
    }),
    { headers: { 'Content-Type': 'text/event-stream' } }
  );
}
describe('问答真实 SSE 读取', () => {
  it('收到 done 就取消读取，不等待服务端关闭长连接', async () => {
    const cancel = vi.fn();
    const response = new Response(
      new ReadableStream({
        start(controller) {
          controller.enqueue(new TextEncoder().encode('event: delta\ndata: {"text":"完成"}\n\nevent: done\nda'));
          controller.enqueue(new TextEncoder().encode('ta: {"truncated":false}\n\n'));
        },
        cancel
      }),
      { headers: { 'Content-Type': 'text/event-stream' } }
    );
    const events: QaEvent[] = [];
    await readQaEvents(response, (event) => events.push(event), new AbortController().signal);
    expect(events.map((event) => event.event)).toEqual(['delta', 'done']);
    expect(cancel).toHaveBeenCalledOnce();
  });

  it('接口时限与调用者取消共同约束请求，结束后清理计时器', async () => {
    vi.useFakeTimers();
    vi.stubGlobal(
      'fetch',
      vi.fn(
        (_url: string, init: RequestInit) =>
          new Promise((_resolve, reject) => {
            init.signal!.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')), { once: true });
          })
      )
    );
    const controller = new AbortController();
    const pending = qaAvailability('1', controller.signal);
    const assertion = expect(pending).rejects.toThrow('超时');
    await vi.advanceTimersByTimeAsync(15000);
    await assertion;
    expect(vi.getTimerCount()).toBe(0);
    const cancelled = qaAvailability('1', controller.signal);
    const aborted = expect(cancelled).rejects.toMatchObject({ name: 'AbortError' });
    controller.abort();
    await aborted;
    expect(vi.getTimerCount()).toBe(0);
  });
  it('逐片交付中文，支持跨字符与CRLF边界并忽略心跳', async () => {
    const events: QaEvent[] = [];
    const body =
      ': heartbeat\r\n\r\nevent: delta\r\ndata: {"text":"第一段"}\r\n\r\nevent: delta\r\ndata: {"text":"第二段"}\r\n\r\nevent: done\r\ndata: {"truncated":false}\r\n\r\n';
    await readQaEvents(response(body, 1), (event) => events.push(event), new AbortController().signal);
    expect(events.map((event) => event.event)).toEqual(['delta', 'delta', 'done']);
    expect(
      events
        .slice(0, 2)
        .map((event) => event.data.text)
        .join('')
    ).toBe('第一段第二段');
  });
  it('服务失败或中途断开时不撤销已交付文字，也不重问', async () => {
    const events: QaEvent[] = [];
    await expect(
      readQaEvents(
        response('event: delta\ndata: {"text":"已回答"}\n\nevent: error\ndata: {"message":"供应商中断"}\n\n'),
        (event) => events.push(event),
        new AbortController().signal
      )
    ).rejects.toThrow('供应商中断');
    expect(events[0].data.text).toBe('已回答');
    await expect(readQaEvents(response('event: delta\ndata: {"text":"部分"}\n\n'), () => undefined, new AbortController().signal)).rejects.toThrow(
      '连接中断'
    );
  });
  it('取消阻止后续内容，业务JSON错误不会被当作空回答', async () => {
    const controller = new AbortController();
    controller.abort();
    await expect(readQaEvents(response('event: done\ndata: {}\n\n'), () => undefined, controller.signal)).rejects.toMatchObject({
      name: 'AbortError'
    });
    await expect(
      readQaEvents(
        new Response(JSON.stringify({ code: 500, msg: '实时问答尚未启用' }), { headers: { 'Content-Type': 'application/json' } }),
        () => undefined,
        new AbortController().signal
      )
    ).rejects.toThrow('尚未启用');
  });
});
