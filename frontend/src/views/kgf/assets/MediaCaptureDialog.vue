<template>
  <el-dialog :model-value="true" title="拍摄或录制本人素材" width="min(680px, 94vw)" :close-on-click-modal="false" @update:model-value="close">
    <el-radio-group v-model="mode" :disabled="state.phase !== 'idle'"
      ><el-radio-button value="photo">拍照</el-radio-button><el-radio-button value="audio">录音</el-radio-button
      ><el-radio-button value="video">录像</el-radio-button></el-radio-group
    >
    <p>点击开始后浏览器才会请求设备权限。素材先保留在本页，预览确认后再选择上传；最长 10 分钟，录音上限 25 MB，照片或录像上限 100 MB。</p>
    <el-alert v-if="state.error" :title="state.error" type="error" :closable="false" />
    <video v-if="state.stream && mode !== 'audio'" ref="liveVideo" class="capture-media" autoplay muted playsinline />
    <template v-if="state.url">
      <img v-if="mode === 'photo'" class="capture-media" :src="state.url" alt="本人照片预览" />
      <audio v-else-if="mode === 'audio'" :src="state.url" controls preload="auto" @loadeddata="previewReady" @error="previewFailed" />
      <video v-else class="capture-media" :src="state.url" controls playsinline preload="auto" @loadeddata="previewReady" @error="previewFailed" />
    </template>
    <p v-if="state.phase === 'recording'" role="status">正在录制 {{ state.durationSeconds }} / 600 秒</p>
    <p v-if="state.phase === 'finalizing'" role="status">正在保存录制的最后一段，请稍候…</p>
    <p v-if="state.phase === 'validating'" role="status">正在检查声音、画面和实际时长…</p>
    <p v-if="state.phase === 'ready'">
      {{ state.file?.name }} · {{ formatCaptureSize(state.file?.size || 0) }}
      <template v-if="mode !== 'photo'"> · 总时长 {{ state.durationSeconds.toFixed(2) }} 秒</template>。 请播放确认内容，再选择上传。
    </p>
    <template #footer>
      <el-button @click="emit('close')">取消</el-button>
      <el-button
        v-if="state.phase === 'idle' || state.phase === 'requesting'"
        type="primary"
        :loading="state.phase === 'requesting'"
        @click="capture.start(mode)"
        >{{ mode === 'photo' ? '开启摄像头' : '开始录制' }}</el-button
      >
      <el-button v-if="state.phase === 'live'" type="primary" @click="takePhoto">拍照</el-button>
      <el-button v-if="state.phase === 'recording'" type="warning" @click="capture.stop">停止录制</el-button>
      <el-button v-if="state.phase === 'ready'" @click="capture.cancel">{{ mode === 'photo' ? '重新拍摄' : '重新录制' }}</el-button>
      <el-button v-if="state.phase === 'ready'" type="primary" :disabled="!canUseDraft" @click="useDraft">使用此素材，前往上传</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
import { browserCaptureDependencies, createMediaCapture, formatCaptureSize, initialCaptureState, type CaptureMode } from '@/kgf/mediaCapture';

const emit = defineEmits<{ close: []; captured: [file: File, kind: 'avatar' | 'voice', duration?: number] }>();
const mode = ref<CaptureMode>('photo');
const state = reactive(initialCaptureState());
const capture = createMediaCapture(state, browserCaptureDependencies());
watch(mode, capture.cancel, { flush: 'sync' });
const previewPlayable = ref(false);
const canUseDraft = computed(
  () => state.phase === 'ready' && Boolean(state.file) && !state.error && (mode.value === 'photo' || previewPlayable.value)
);
watch(
  () => state.url,
  () => {
    previewPlayable.value = false;
  },
  { flush: 'sync' }
);
function previewReady(event: Event) {
  const media = event.currentTarget as HTMLMediaElement;
  if (media.currentSrc === state.url && media.readyState >= 2) previewPlayable.value = true;
}
function previewFailed(event: Event) {
  if ((event.currentTarget as HTMLMediaElement).getAttribute('src') !== state.url) return;
  previewPlayable.value = false;
  state.error = '当前浏览器无法播放这段录制，请重新录制或改用本地文件。';
}
const liveVideo = ref<HTMLVideoElement>();
watch(
  [() => state.stream, liveVideo],
  ([stream, video]) => {
    if (video) video.srcObject = stream;
  },
  { flush: 'post' }
);
function close(open: boolean) {
  if (!open) emit('close');
}
function takePhoto() {
  const video = liveVideo.value;
  if (!video?.videoWidth || !video.videoHeight) {
    state.error = '摄像头画面尚未就绪，请稍后拍照。';
    return;
  }
  const stream = state.stream;
  const canvas = document.createElement('canvas');
  canvas.width = video.videoWidth;
  canvas.height = video.videoHeight;
  const context = canvas.getContext('2d');
  if (!context) {
    state.error = '浏览器不支持拍照，请使用本地文件。';
    return;
  }
  context.drawImage(video, 0, 0);
  canvas.toBlob((blob) => {
    if (state.stream === stream) capture.snapshot(blob);
  }, 'image/png');
}
function useDraft() {
  if (!canUseDraft.value || !state.file) return;
  emit('captured', state.file, mode.value === 'audio' ? 'voice' : 'avatar', mode.value === 'photo' ? undefined : state.durationSeconds);
  emit('close');
}
onBeforeUnmount(capture.cancel);
</script>

<style scoped>
.capture-media {
  display: block;
  max-width: 100%;
  max-height: 50vh;
  margin: 12px auto;
}
audio {
  width: 100%;
  margin: 12px 0;
}
p {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
}
</style>
