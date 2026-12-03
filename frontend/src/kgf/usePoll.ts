/**
 * 轮询：上一次任务结束后再排下一次，不会重叠；组件卸载自动停止。
 * task 返回 false 表示不再继续；连续失败 maxErrors 次后停止并回调 onGiveUp。
 */
export function usePoll(task: () => Promise<boolean | void>, intervalMs: number, options: { maxErrors?: number; onGiveUp?: () => void } = {}) {
  const maxErrors = options.maxErrors ?? 5;
  let timer: ReturnType<typeof setTimeout> | undefined;
  let alive = false;
  let errors = 0;
  const running = ref(false);

  const schedule = (delay: number) => {
    if (!alive) return;
    timer = setTimeout(tick, delay);
  };

  async function tick() {
    if (!alive) return;
    let again = true;
    try {
      again = (await task()) !== false;
      errors = 0;
    } catch {
      errors += 1;
      if (errors >= maxErrors) {
        stop();
        options.onGiveUp?.();
        return;
      }
    }
    if (again) schedule(errors ? Math.min(intervalMs * 2 ** errors, 10000) : intervalMs);
    else stop();
  }

  function start(immediate = false) {
    if (alive) return;
    alive = true;
    running.value = true;
    errors = 0;
    schedule(immediate ? 0 : intervalMs);
  }

  function stop() {
    alive = false;
    running.value = false;
    if (timer) clearTimeout(timer);
    timer = undefined;
  }

  onBeforeUnmount(stop);
  return { start, stop, running };
}
