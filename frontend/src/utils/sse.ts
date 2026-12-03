import { getToken } from '@/utils/auth';
import { ElNotification } from 'element-plus';
import { useNoticeStore } from '@/store/modules/notice';
import { useDocumentVisibility, useEventSource } from '@vueuse/core';
import { watch } from 'vue';

// 初始化
export const initSSE = (url: any) => {
  if (import.meta.env.VITE_APP_SSE === 'false') {
    return;
  }

  url = url + '?Authorization=Bearer ' + getToken() + '&clientid=' + import.meta.env.VITE_APP_CLIENT_ID;
  const visibility = useDocumentVisibility();
  const { data, error, open, close } = useEventSource(url, [], {
    immediate: false,
    autoConnect: false
  });
  // 隐藏标签不占用HTTP长连接；可见时重新连接。网络中断使用原生EventSource重连，
  // 不额外挂不可取消的重试定时器，避免快速切换标签后旧定时器又开启隐藏连接。
  watch(visibility, (state) => (state === 'visible' ? open() : close()), { immediate: true });

  watch(error, () => {
    if (!error.value) return;
    console.warn('系统通知连接中断，可切回页面或刷新后重试。');
    error.value = null;
  });

  watch(data, () => {
    if (!data.value) return;
    useNoticeStore().addNotice({
      message: data.value,
      read: false,
      time: new Date().toLocaleString()
    });
    ElNotification({
      title: '消息',
      message: data.value,
      type: 'success',
      duration: 3000
    });
    data.value = null;
  });
};
