<template>
  <el-dialog :model-value="open" title="课程分享二维码" width="440px" @update:model-value="$emit('update:open', $event)">
    <el-input v-model="origin" aria-label="分享访问地址" placeholder="例如 https://courses.example.com" />
    <p>请使用手机能访问的域名或局域网地址；127.0.0.1 只能在本机打开。</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <div v-else class="qr-card">
      <img v-if="image" :src="image" alt="课程及渠道追踪二维码" width="300" height="300" />
      <p>{{ label }}</p>
      <p class="qr-link">{{ url }}</p>
    </div>
    <template #footer>
      <el-button :disabled="!image" @click="download">下载 PNG</el-button>
      <el-button :disabled="!image" @click="printCard">打印</el-button>
      <el-button @click="$emit('update:open', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>
<script setup lang="ts">
import { courseQrPng, courseShareUrl } from '@/kgf/courseQr';
const props = defineProps<{ open: boolean; link: string; label: string }>();
defineEmits<{ 'update:open': [value: boolean] }>();
const origin = ref(window.location.origin);
const image = ref('');
const error = ref('');
const url = ref('');
let generation = 0;
watch(
  () => [props.open, props.link, origin.value],
  async () => {
    const current = ++generation;
    image.value = '';
    error.value = '';
    url.value = '';
    if (!props.open) return;
    try {
      const target = courseShareUrl(props.link, origin.value);
      const png = await courseQrPng(props.link, origin.value);
      if (current === generation) {
        image.value = png;
        url.value = target;
      }
    } catch (e: any) {
      if (current === generation) error.value = e?.message || '二维码生成失败';
    }
  },
  { immediate: true }
);
function download() {
  const a = document.createElement('a');
  a.href = image.value;
  a.download = 'course-qr.png';
  a.click();
}
function printCard() {
  const win = window.open('', '_blank', 'width=600,height=720');
  if (!win) {
    ElMessage.warning('请允许打印窗口，或下载二维码后打印');
    return;
  }
  // 以文本节点生成打印内容，防止把渠道名称或链接当成 HTML 执行。
  const title = win.document.createElement('h2');
  title.textContent = props.label;
  const img = win.document.createElement('img');
  img.width = 384;
  img.height = 384;
  const link = win.document.createElement('p');
  link.textContent = url.value;
  link.style.overflowWrap = 'anywhere';
  win.document.body.append(title, img, link);
  win.document.title = '课程二维码';
  img.onload = () => {
    win.focus();
    win.print();
  };
  img.src = image.value;
}
onBeforeUnmount(() => {
  generation++;
});
</script>
<style scoped>
.qr-card {
  text-align: center;
  padding-top: 16px;
}
.qr-card img {
  background: white;
  max-width: 100%;
  height: auto;
}
.qr-link {
  overflow-wrap: anywhere;
  font-size: 12px;
}
</style>
