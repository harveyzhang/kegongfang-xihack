<template>
  <el-dialog :model-value="Boolean(asset)" :title="asset?.displayName || '素材预览'" width="min(680px, 94vw)" @update:model-value="close">
    <div v-loading="state.loading" class="asset-preview">
      <el-alert v-if="state.error" :title="state.error" type="warning" :closable="false" />
      <template v-if="state.url">
        <img v-if="asset?.contentType.startsWith('image/')" :src="state.url" :alt="asset.displayName" @error="failed" />
        <audio v-else-if="asset?.contentType.startsWith('audio/')" :src="state.url" controls preload="metadata" @error="failed" />
        <video v-else :src="state.url" controls playsinline preload="metadata" @error="failed" />
      </template>
      <p>仅本人可预览，地址最长有效 120 秒；关闭窗口或到期后会停止播放。</p>
    </div>
    <template #footer
      ><el-button :loading="state.loading" @click="refresh">重新获取预览</el-button><el-button @click="emit('close')">关闭</el-button></template
    >
  </el-dialog>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue';
import { previewMediaAsset, type MediaAsset } from '@/api/kgf/assets';
import { createAssetPreview, type AssetPreviewState } from '@/kgf/mediaAssets';

const props = defineProps<{ asset: MediaAsset | null }>();
const emit = defineEmits<{ close: [] }>();
const state = ref<AssetPreviewState>({ url: '', loading: false, error: '' });
const preview = createAssetPreview((next) => {
  state.value = next;
});
function refresh() {
  const asset = props.asset;
  if (asset) void preview.open(() => previewMediaAsset(asset.id));
}
function close(open: boolean) {
  if (!open) emit('close');
}
function failed() {
  preview.close();
  state.value.error = '素材加载失败或地址已失效，请重新获取预览。';
}
watch(
  () => props.asset,
  (asset) => {
    if (asset) refresh();
    else preview.close();
  },
  { immediate: true }
);
onBeforeUnmount(preview.close);
</script>

<style scoped>
.asset-preview {
  min-height: 120px;
}
.asset-preview img,
.asset-preview video {
  display: block;
  max-width: 100%;
  max-height: 55vh;
  margin: 12px auto;
}
.asset-preview audio {
  width: 100%;
  margin-top: 16px;
}
.asset-preview p {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
