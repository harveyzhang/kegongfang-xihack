<template>
  <section class="course-assets kgf-glass" aria-label="本人素材引用">
    <h3>本人素材引用</h3>
    <p>
      把已授权素材关联到本课程。个人音色需先在真人资产页完成复刻，再在“合成前试听”中确认；仅绑定原始素材不会改变讲解声音。真人视频与口型同步尚未接入。
    </p>
    <el-alert v-if="error" :title="error" type="warning" :closable="false" />
    <el-button :loading="loading" :disabled="busy" @click="load">刷新素材</el-button>
    <router-link to="/kgf/assets">管理、上传或授权素材</router-link>
    <div v-if="!error" v-loading="loading">
      <div v-for="role in roles" :key="role" class="course-assets__row">
        <strong>{{ role === 'avatar' ? '形象素材' : '声音素材' }}</strong>
        <p v-if="currentRef(role)">
          {{ assetName(currentRef(role)!.assetId) }} · v{{ currentRef(role)!.assetVersion }}
          <el-tag :type="currentRef(role)!.status === 'active' ? 'success' : 'danger'">{{
            currentRef(role)!.status === 'active' ? '已绑定' : '引用已失效，请替换或解绑'
          }}</el-tag>
        </p>
        <p v-else>未绑定本人素材</p>
        <div class="course-assets__actions">
          <el-select
            v-model="selection[role]"
            :aria-label="`选择${role === 'avatar' ? '形象' : '声音'}素材`"
            clearable
            filterable
            placeholder="选择已授权素材"
            :disabled="!editable || busy || loading"
          >
            <el-option v-for="asset in available(role)" :key="asset.id" :label="`${asset.displayName} · v${asset.version}`" :value="asset.id" />
          </el-select>
          <el-button :disabled="!editable || busy || loading || !selection[role]" @click="bind(role)">{{
            currentRef(role) ? '替换绑定' : '绑定'
          }}</el-button>
          <el-button v-if="currentRef(role)" :disabled="!editable || busy || loading" type="warning" plain @click="unbind(role)">解绑</el-button>
          <el-button v-if="selectedReady(role)" :disabled="busy" @click="previewAsset = selectedReady(role)">预览</el-button>
        </div>
      </div>
    </div>
    <p v-if="!editable">仅待审核或失败的课程可以修改素材引用。</p>
    <MediaAssetPreview :asset="previewAsset" @close="previewAsset = null" />
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import {
  bindCourseAsset,
  listCourseAssetRefs,
  listMediaAssets,
  unbindCourseAsset,
  type CourseAssetRef,
  type MediaAsset,
  type MediaAssetKind
} from '@/api/kgf/assets';
import { canEditAssetRefs, mediaErrorMessage } from '@/kgf/mediaAssets';
import MediaAssetPreview from '../../assets/MediaAssetPreview.vue';

const props = defineProps<{ courseId: string; status: string }>();
const roles: MediaAssetKind[] = ['avatar', 'voice'];
const editable = computed(() => canEditAssetRefs(props.status));
const assets = ref<MediaAsset[]>([]);
const refs = ref<CourseAssetRef[]>([]);
const error = ref('');
const loading = ref(false);
const busy = ref(false);
const selection = reactive({ avatar: '', voice: '' });
const previewAsset = ref<MediaAsset | null>(null);
let generation = 0;
const available = (role: MediaAssetKind) => assets.value.filter((asset) => asset.kind === role && asset.status === 'ready');
const currentRef = (role: MediaAssetKind) =>
  refs.value.find((ref) => ref.role === role && ref.status === 'active') ||
  refs.value.filter((ref) => ref.role === role && ref.status === 'invalidated').at(-1);
const assetName = (id: string) => assets.value.find((asset) => asset.id === id)?.displayName || `素材 ${id}`;
const selectedReady = (role: MediaAssetKind) => available(role).find((asset) => asset.id === (selection[role] || currentRef(role)?.assetId)) || null;

async function load() {
  const current = ++generation;
  loading.value = true;
  error.value = '';
  try {
    const [page, rows] = await Promise.all([listMediaAssets({ pageSize: 1000 }), listCourseAssetRefs(props.courseId)]);
    if (current !== generation) return;
    assets.value = page.rows;
    refs.value = rows;
    for (const role of roles) selection[role] = currentRef(role)?.status === 'active' ? currentRef(role)!.assetId : '';
  } catch (cause) {
    if (current === generation) error.value = mediaErrorMessage(cause, '本人素材功能暂不可用，请联系管理员。');
  } finally {
    if (current === generation) loading.value = false;
  }
}
async function change(action: () => Promise<unknown>) {
  if (!editable.value || busy.value) return;
  busy.value = true;
  previewAsset.value = null;
  try {
    await action();
    await load();
  } catch (cause) {
    ElMessage.error(mediaErrorMessage(cause));
  } finally {
    busy.value = false;
  }
}
function bind(role: MediaAssetKind) {
  if (!available(role).some((asset) => asset.id === selection[role])) return;
  void change(() => bindCourseAsset(props.courseId, selection[role], role));
}
function unbind(role: MediaAssetKind) {
  void change(() => unbindCourseAsset(props.courseId, role));
}
watch(
  () => [props.courseId, props.status],
  () => {
    previewAsset.value = null;
    void load();
  },
  { immediate: true }
);
onBeforeUnmount(() => {
  generation++;
});
</script>

<style scoped>
.course-assets {
  padding: 20px;
  border-radius: 16px;
}
h3 {
  margin: 0 0 10px;
}
p {
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
a {
  margin-left: 12px;
  color: var(--el-color-primary);
  font-size: 13px;
}
.course-assets__row {
  margin-top: 18px;
}
.course-assets__actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.course-assets__actions .el-select {
  flex: 1 1 180px;
}
.course-assets__actions .el-button {
  margin-left: 0;
}
</style>
