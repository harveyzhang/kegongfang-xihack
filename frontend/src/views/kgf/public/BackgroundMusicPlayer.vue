<template>
  <div v-if="src" class="background-music-player">
    <audio ref="player" :src="src" loop preload="none" @error="error = true" />
    <button type="button" :aria-pressed="enabled" @click="toggle">{{ label }}：{{ enabled ? onLabel : offLabel }}</button>
    <small v-if="error">{{
      lang === 'zh' ? '配乐未能播放，讲解不受影响' : lang === 'ja' ? 'BGMを再生できません' : 'Background music unavailable'
    }}</small>
  </div>
</template>
<script setup lang="ts">
const props = defineProps<{ src: string; volume: number; playing: boolean; lang: string }>();
const player = ref<HTMLAudioElement>();
const enabled = ref(true);
const error = ref(false);
const label = computed(() => (props.lang === 'zh' ? '背景音乐' : props.lang === 'ja' ? 'BGM' : 'Background music'));
const onLabel = computed(() => (props.lang === 'zh' ? '开' : props.lang === 'ja' ? 'オン' : 'On'));
const offLabel = computed(() => (props.lang === 'zh' ? '关' : props.lang === 'ja' ? 'オフ' : 'Off'));
let version = 0;
async function sync() {
  const current = ++version,
    audio = player.value;
  if (!audio) return;
  audio.volume = Number.isFinite(props.volume) ? Math.max(0, Math.min(0.5, props.volume)) : 0.2;
  if (!enabled.value || !props.playing) {
    audio.pause();
    return;
  }
  try {
    await audio.play();
    if (current === version) error.value = false;
  } catch {
    if (current === version) error.value = true;
  }
}
function toggle() {
  enabled.value = !enabled.value;
  void sync();
}
watch(
  () => [props.src, props.volume, props.playing],
  () => {
    void sync();
  },
  { flush: 'post' }
);
onBeforeUnmount(() => {
  version++;
  player.value?.pause();
  if (player.value) {
    player.value.removeAttribute('src');
    player.value.load();
  }
});
</script>
<style scoped>
.background-music-player {
  margin: 12px 0;
}
button {
  color: inherit;
  background: transparent;
  border: 1px solid currentColor;
  border-radius: 8px;
  padding: 6px 12px;
  cursor: pointer;
}
small {
  margin-left: 8px;
}
</style>
