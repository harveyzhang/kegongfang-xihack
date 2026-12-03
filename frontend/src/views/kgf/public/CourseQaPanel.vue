<template>
  <section class="qa-panel" aria-label="课程实时问答">
    <h2>课程实时问答</h2>
    <p>仅根据本课程回答；每分钟最多 6 问，每次最多 500 字。语音识别与朗读会使用供应商服务。</p>
    <el-alert v-if="notice" :title="notice" type="info" :closable="false" />
    <div class="qa-history" aria-live="polite" aria-relevant="additions text">
      <article v-for="(entry, index) in history" :key="index">
        <strong>问：{{ entry.question }}</strong>
        <p class="qa-answer">{{ entry.answer || (entry.busy ? '正在等待回答…' : '尚未收到回答') }}</p>
        <small v-if="entry.error" role="alert">{{ entry.error }}</small>
      </article>
    </div>
    <el-input
      v-model="question"
      type="textarea"
      :rows="3"
      :maxlength="500"
      show-word-limit
      placeholder="输入与本课程有关的问题"
      aria-label="课程问题"
      :disabled="!availability.enabled"
    />
    <div class="qa-actions">
      <el-checkbox v-model="speak" :disabled="!availability.speech">同时朗读回答</el-checkbox>
      <el-button type="primary" :disabled="!availability.enabled || !question.trim()" @click="ask">{{
        busy ? '停止当前回答并提新问题' : '发送问题'
      }}</el-button>
      <el-button v-if="busy || speaking" @click="stopWork">停止回答 / 播放</el-button>
      <el-button :disabled="!availability.microphone || !['idle', 'ready'].includes(captureState.phase) || recognizing" @click="startRecording"
        >录制语音问题</el-button
      >
    </div>
    <div v-if="captureState.phase !== 'idle' || captureState.error" class="qa-recording">
      <p v-if="captureState.phase === 'requesting'">请在浏览器中允许麦克风权限。</p>
      <p v-if="captureState.phase === 'recording'">录音 {{ captureState.durationSeconds }} / 30 秒，最长 5 MB</p>
      <p v-if="captureState.phase === 'finalizing' || captureState.phase === 'validating'">正在保存并检查录音，请稍候…</p>
      <el-button v-if="captureState.phase === 'recording'" @click="capture.stop">结束录音</el-button>
      <audio
        v-if="captureState.url"
        :src="captureState.url"
        controls
        preload="auto"
        @loadeddata="capturePreviewReady"
        @error="capturePreviewFailed"
      />
      <p v-if="captureState.error" role="alert">{{ captureState.error }}</p>
      <p v-if="captureState.phase === 'ready'">录音总时长 {{ captureState.durationSeconds.toFixed(2) }} 秒，请先试听确认。</p>
      <el-button
        v-if="captureState.phase === 'ready' && captureState.file"
        type="primary"
        :disabled="!capturePreviewPlayable"
        :loading="recognizing"
        @click="recognize"
        >发送此录音进行识别</el-button
      >
      <el-button @click="cancelRecording">取消录音</el-button>
      <p>录音先保留在本页；点击识别后才发送。识别文字可修改，再点击发送问题。</p>
    </div>
    <p v-if="transcript">
      识别结果：{{ transcript }}
      <el-button
        link
        @click="
          question = transcript;
          transcript = '';
        "
        >填入问题</el-button
      >
    </p>
    <p v-if="audioError" role="alert">{{ audioError }} <el-button v-if="failedSegment" link @click="retrySpeech">仅重试朗读</el-button></p>
  </section>
</template>

<script setup lang="ts">
import { onBeforeUnmount, reactive, ref, watch } from 'vue';
import { createQaSession, qaAvailability, speechQa, streamQa, transcribeQa, type QaAvailability, type QaSession } from '@/api/kgf/qa';
import { browserCaptureDependencies, createMediaCapture, initialCaptureState } from '@/kgf/mediaCapture';
import { mediaErrorMessage } from '@/kgf/mediaAssets';

const props = defineProps<{ courseId: string; lang: string }>();
const emit = defineEmits<{ interacting: [] }>();
const availability = ref<QaAvailability>({ enabled: false, microphone: false, speech: false, message: '' });
const notice = ref('正在检查问答服务…');
const question = ref('');
const busy = ref(false);
const speak = ref(false);
const speaking = ref(false);
const recognizing = ref(false);
const transcript = ref('');
const history = ref<Array<{ question: string; answer: string; busy: boolean; error: string }>>([]);
const audioError = ref('');
const failedSegment = ref<{ id: string; sessionId: string } | null>(null);
const captureState = reactive(initialCaptureState());
const capture = createMediaCapture(captureState, browserCaptureDependencies(), { maxSeconds: 30, maxAudioMB: 5 });
const capturePreviewPlayable = ref(false);
watch(
  () => captureState.url,
  () => {
    capturePreviewPlayable.value = false;
  },
  { flush: 'sync' }
);
function capturePreviewReady(event: Event) {
  const media = event.currentTarget as HTMLMediaElement;
  if (media.currentSrc === captureState.url && media.readyState >= 2) capturePreviewPlayable.value = true;
}
function capturePreviewFailed(event: Event) {
  if ((event.currentTarget as HTMLMediaElement).getAttribute('src') !== captureState.url) return;
  capturePreviewPlayable.value = false;
  captureState.error = '当前浏览器无法播放此录音，请重新录制后再识别。';
}
const sessions = new Map<string, QaSession>();
const requests = new Set<AbortController>();
const speechRequests = new Set<AbortController>();
let generation = 0;
let audioGeneration = 0;
let audio: HTMLAudioElement | null = null;
let audioUrl = '';
let finishAudio: (() => void) | undefined;
let queue: Array<{ id: string; sessionId: string }> = [];

function requestController() {
  const controller = new AbortController();
  requests.add(controller);
  return controller;
}
function stopAudio() {
  audioGeneration++;
  for (const controller of speechRequests) {
    controller.abort();
    requests.delete(controller);
  }
  speechRequests.clear();
  queue = [];
  if (audio) {
    audio.pause();
    audio.removeAttribute('src');
    audio.load();
    audio = null;
  }
  if (audioUrl) URL.revokeObjectURL(audioUrl);
  audioUrl = '';
  finishAudio?.();
  finishAudio = undefined;
  speaking.value = false;
}
function stopWork() {
  generation++;
  for (const controller of requests) controller.abort();
  requests.clear();
  stopAudio();
  capture.cancel();
  recognizing.value = false;
  busy.value = false;
  for (const entry of history.value) {
    if (entry.busy) {
      entry.busy = false;
      entry.error = '已停止，已接收的文字保留';
    }
  }
}
async function session(signal: AbortSignal) {
  const key = `${props.courseId}:${props.lang}`;
  const existing = sessions.get(key);
  if (existing && existing.expiresAt > Date.now()) return existing;
  const fresh = await createQaSession(props.courseId, props.lang, signal);
  sessions.set(key, fresh);
  return fresh;
}
async function ask() {
  const text = question.value.trim();
  if (!text || text.length > 500 || !availability.value.enabled) return;
  stopWork();
  emit('interacting');
  audioError.value = '';
  failedSegment.value = null;
  const current = generation;
  const controller = requestController();
  const entry = reactive({ question: text, answer: '', busy: true, error: '' });
  history.value.push(entry);
  if (history.value.length > 12) history.value.shift();
  question.value = '';
  busy.value = true;
  try {
    const active = await session(controller.signal);
    if (current !== generation) return;
    await streamQa(props.courseId, active.sessionId, text, controller.signal, (event) => {
      if (current !== generation) return;
      if (event.event === 'delta' && typeof event.data.text === 'string') entry.answer += event.data.text;
      if (event.event === 'segment' && event.data.id && speak.value && !failedSegment.value) {
        queue.push({ id: event.data.id, sessionId: active.sessionId });
        void playQueue(current);
      }
      if (event.event === 'done' && event.data.truncated) entry.error = '回答已达到长度上限，可以继续追问';
    });
  } catch (cause) {
    if (current === generation) entry.error = mediaErrorMessage(cause, '回答中断，已有文字保留');
  } finally {
    requests.delete(controller);
    if (current === generation) {
      entry.busy = false;
      busy.value = false;
    }
  }
}
async function playQueue(current: number) {
  const playback = audioGeneration;
  if (speaking.value || current !== generation || !speak.value) return;
  speaking.value = true;
  try {
    while (queue.length && current === generation && playback === audioGeneration && speak.value) {
      const segment = queue.shift()!;
      const controller = requestController();
      speechRequests.add(controller);
      let segmentAudio: HTMLAudioElement | null = null;
      let segmentUrl = '';
      try {
        const blob = await speechQa(props.courseId, segment.sessionId, segment.id, controller.signal);
        if (current !== generation || playback !== audioGeneration || !speak.value) return;
        segmentUrl = URL.createObjectURL(blob);
        segmentAudio = new Audio(segmentUrl);
        audioUrl = segmentUrl;
        audio = segmentAudio;
        await new Promise<void>((resolve, reject) => {
          finishAudio = resolve;
          audio!.onended = () => resolve();
          audio!.onerror = () => reject(new Error('音频播放失败，回答文字仍可阅读'));
          audio!.play().catch(reject);
        });
      } catch (cause) {
        if (current === generation && playback === audioGeneration) {
          audioError.value = mediaErrorMessage(cause, '语音失败，回答文字仍保留');
          failedSegment.value = segment;
          queue = [];
        }
        break;
      } finally {
        requests.delete(controller);
        speechRequests.delete(controller);
        if (segmentAudio) {
          segmentAudio.pause();
          segmentAudio.removeAttribute('src');
          segmentAudio.load();
        }
        if (segmentUrl) URL.revokeObjectURL(segmentUrl);
        if (audio === segmentAudio && playback === audioGeneration) {
          audio = null;
          audioUrl = '';
          finishAudio = undefined;
        }
      }
    }
  } finally {
    if (current === generation && playback === audioGeneration) speaking.value = false;
  }
}
function retrySpeech() {
  if (!failedSegment.value || !speak.value) return;
  queue.push(failedSegment.value);
  failedSegment.value = null;
  audioError.value = '';
  void playQueue(generation);
}
function startRecording() {
  if (!availability.value.microphone) return;
  stopWork();
  emit('interacting');
  void capture.start('audio');
}
function cancelRecording() {
  stopWork();
}
async function recognize() {
  const file = captureState.file;
  if (captureState.phase !== 'ready' || !capturePreviewPlayable.value || !file || recognizing.value) return;
  const current = generation;
  const controller = requestController();
  const previous = question.value;
  recognizing.value = true;
  try {
    const active = await session(controller.signal);
    const result = await transcribeQa(props.courseId, active.sessionId, file, controller.signal);
    if (current !== generation) return;
    if (question.value === previous) question.value = result.text;
    else transcript.value = result.text;
    capture.cancel();
  } catch (cause) {
    if (current === generation) captureState.error = mediaErrorMessage(cause, '识别失败，录音保留，可重试');
  } finally {
    requests.delete(controller);
    if (current === generation) recognizing.value = false;
  }
}
watch(speak, (enabled) => {
  if (!enabled) stopAudio();
});
watch(
  () => [props.courseId, props.lang],
  async () => {
    stopWork();
    history.value = [];
    transcript.value = '';
    audioError.value = '';
    failedSegment.value = null;
    const current = generation;
    const controller = requestController();
    availability.value = { enabled: false, microphone: false, speech: false, message: '' };
    try {
      const result = await qaAvailability(props.courseId, controller.signal);
      if (current === generation) {
        availability.value = result;
        notice.value = result.message;
      }
    } catch (cause) {
      if (current === generation) notice.value = mediaErrorMessage(cause, '问答服务暂不可用');
    } finally {
      requests.delete(controller);
    }
  },
  { immediate: true }
);
onBeforeUnmount(stopWork);
</script>

<style scoped>
.qa-panel {
  padding: 24px;
  margin-top: 28px;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color);
  border-radius: 18px;
}
h2 {
  margin-top: 0;
  font-size: 20px;
}
p {
  line-height: 1.6;
  font-size: 14px;
}
.qa-answer {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.qa-history {
  max-height: 420px;
  overflow-y: auto;
}
article {
  padding: 12px 0;
  border-bottom: 1px solid var(--el-border-color);
}
small {
  color: var(--el-color-warning);
}
.qa-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
}
.qa-actions .el-button {
  margin-left: 0;
}
.qa-recording {
  border-top: 1px solid var(--el-border-color);
  padding-top: 12px;
  margin-top: 12px;
}
audio {
  display: block;
  width: 100%;
  margin: 10px 0;
}
</style>
