<template>
  <div class="kgf-page">
    <div class="kgf-page__head">
      <div>
        <p class="kgf-page__eyebrow">发布后分发</p>
        <h1>分发链接</h1>
        <p class="kgf-page__muted">为已发布课程创建达人追踪链接，查看点击、订单和佣金。</p>
      </div>
      <el-button type="primary" @click="channelDialog = true">新增渠道</el-button>
    </div>

    <el-card shadow="never" class="kgf-page__card">
      <el-form inline @submit.prevent>
        <el-form-item label="课程 ID">
          <el-input v-model="courseId" placeholder="输入已发布课程 ID" clearable @keyup.enter="loadLinks" />
        </el-form-item>
        <el-button type="primary" :loading="linksLoading" @click="loadLinks">加载分发链接</el-button>
        <el-button :disabled="!courseId.trim()" @click="copyCourseId(courseId.trim())">复制课程 ID</el-button>
      </el-form>
    </el-card>

    <el-card shadow="never" class="kgf-page__card">
      <template #header>
        <div class="kgf-page__card-title">
          <span>我的课程 ID</span>
          <el-button text :loading="coursesLoading" @click="loadCourses">刷新</el-button>
        </div>
      </template>
      <el-alert v-if="coursesError" type="error" :closable="false" title="课程列表加载失败，请稍后重试" />
      <el-table v-loading="coursesLoading" :data="courses" empty-text="暂无课程">
        <el-table-column prop="title" label="课程" min-width="220" show-overflow-tooltip />
        <el-table-column label="状态" width="110">
          <template #default="{ row }"><el-tag :type="row.status === 'published' ? 'success' : row.status === 'offline' ? 'info' : 'warning'">{{ courseStatusLabel(row.status) }}</el-tag></template>
        </el-table-column>
        <el-table-column label="课程 ID" min-width="240">
          <template #default="{ row }"><span class="course-id">{{ row.id }}</span><el-button text size="small" @click="copyCourseId(row.id)">复制</el-button></template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }"><el-button size="small" :disabled="row.status !== 'published'" @click="selectCourse(row)">用于分发</el-button></template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" class="kgf-page__card">
      <template #header>
        <div class="kgf-page__card-title"><span>渠道</span><el-tag size="small">{{ channels.length }} 个</el-tag></div>
      </template>
      <el-table v-loading="channelsLoading" :data="channels" empty-text="暂无渠道，请先新增达人或网点">
        <el-table-column prop="name" label="名称" min-width="180" />
        <el-table-column label="类型" width="100"><template #default="{ row }"><el-tag>{{ channelTypeLabel(row.channelType) }}</el-tag></template></el-table-column>
        <el-table-column label="平台" width="120"><template #default="{ row }">{{ row.platform ? platformLabel(row.platform) : '—' }}</template></el-table-column>
        <el-table-column prop="code" label="渠道码" width="130" />
        <el-table-column label="操作" width="150"><template #default="{ row }"><el-button size="small" :disabled="row.channelType !== 'promoter' || !courseId" @click="makeLink(row)">生成链接</el-button></template></el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" class="kgf-page__card">
      <template #header><div class="kgf-page__card-title"><span>分发链接</span><el-button text :disabled="!courseId" @click="loadLinks">刷新</el-button></div></template>
      <el-alert v-if="linksError" type="error" :closable="false" title="链接加载失败，请检查课程 ID 和权限后重试" />
      <el-table v-loading="linksLoading" :data="links" empty-text="输入课程 ID 后加载链接">
        <el-table-column prop="channelName" label="渠道" min-width="160" />
        <el-table-column prop="trackCode" label="追踪码" width="130" />
        <el-table-column label="链接" min-width="260"><template #default="{ row }"><el-link :href="absoluteUrl(row.url)" target="_blank">{{ absoluteUrl(row.url) }}</el-link><el-button text size="small" @click="copyUrl(row.url)">复制</el-button><el-button text size="small" @click="showQr(row)">二维码</el-button></template></el-table-column>
        <el-table-column prop="clickCount" label="点击" width="80" />
        <el-table-column prop="orderCount" label="订单" width="80" />
        <el-table-column label="佣金（元）" width="120"><template #default="{ row }">{{ moneyYuan(row.commissionFen) }}</template></el-table-column>
        <el-table-column label="合规" width="100"><template #default="{ row }"><el-tag :type="row.compliance.blocked ? 'danger' : row.compliance.available ? 'success' : 'info'">{{ row.compliance.blocked ? '阻断' : row.compliance.available ? '通过' : '待检查' }}</el-tag></template></el-table-column>
      </el-table>
    </el-card>

    <CoursePromotion v-if="courseId.trim()" :course-id="courseId.trim()" />
    <CourseQrDialog v-model:open="qrOpen" :link="qrLink" :label="qrLabel" />

    <el-dialog v-model="channelDialog" title="新增渠道" width="460px">
      <el-form ref="channelFormRef" :model="channelForm" label-width="90px">
        <el-form-item label="渠道类型"><el-radio-group v-model="channelForm.channelType"><el-radio value="promoter">达人</el-radio><el-radio value="outlet">网点</el-radio></el-radio-group></el-form-item>
        <el-form-item label="名称" required><el-input v-model="channelForm.name" maxlength="100" show-word-limit /></el-form-item>
        <el-form-item v-if="channelForm.channelType === 'promoter'" label="平台" required><el-select v-model="channelForm.platform" placeholder="请选择"><el-option v-for="(label, value) in PLATFORM_LABELS" :key="value" :label="label" :value="value" /></el-select></el-form-item>
        <el-form-item v-if="channelForm.channelType === 'promoter'" label="绑定账号"><el-input v-model="channelForm.bindUserId" placeholder="可选用户 ID" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="channelDialog = false">取消</el-button><el-button type="primary" :loading="channelSaving" @click="saveChannel">创建</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import CourseQrDialog from './CourseQrDialog.vue';
import CoursePromotion from './CoursePromotion.vue';
import { createChannel, createDistLink, copyTextToClipboard, listChannels, listDistLinks, PLATFORM_LABELS, channelTypeLabel, moneyYuan, platformLabel, type Channel, type ChannelPlatform, type ChannelType, type DistLink } from '@/api/kgf/distribution';
import { listCourses } from '@/api/kgf/course';
import type { CourseListItem, CourseStatus } from '@/api/kgf/types';

const qrOpen = ref(false);
const qrLink = ref('');
const qrLabel = ref('');
function showQr(link: DistLink) { qrLink.value = link.url; qrLabel.value = link.channelName || '课工坊课程'; qrOpen.value = true; }
const route = useRoute();
const courseId = ref(String(route.query.courseId || ''));
const courses = ref<CourseListItem[]>([]);
const channels = ref<Channel[]>([]);
const links = ref<DistLink[]>([]);
const coursesLoading = ref(false);
const channelsLoading = ref(false);
const linksLoading = ref(false);
const coursesError = ref(false);
const linksError = ref(false);
const channelDialog = ref(false);
const channelSaving = ref(false);
const channelForm = reactive<{ channelType: ChannelType; name: string; platform: ChannelPlatform; bindUserId: string }>({ channelType: 'promoter', name: '', platform: 'douyin', bindUserId: '' });

const loadChannels = async () => {
  channelsLoading.value = true;
  try { channels.value = await listChannels(); } finally { channelsLoading.value = false; }
};
const loadCourses = async () => {
  coursesLoading.value = true;
  coursesError.value = false;
  try {
    const page = await listCourses({ pageNum: 1, pageSize: 50 });
    courses.value = page.rows;
  } catch {
    coursesError.value = true;
  } finally {
    coursesLoading.value = false;
  }
};
const loadLinks = async () => {
  if (!courseId.value.trim()) { links.value = []; return; }
  linksLoading.value = true; linksError.value = false;
  try { links.value = await listDistLinks(courseId.value.trim()); } catch { linksError.value = true; } finally { linksLoading.value = false; }
};
const saveChannel = async () => {
  if (!channelForm.name.trim()) return ElMessage.warning('请填写渠道名称');
  channelSaving.value = true;
  try {
    await createChannel({ channelType: channelForm.channelType, name: channelForm.name.trim(), platform: channelForm.channelType === 'promoter' ? channelForm.platform : undefined, bindUserId: channelForm.bindUserId || undefined });
    ElMessage.success('渠道已创建'); channelDialog.value = false; Object.assign(channelForm, { channelType: 'promoter', name: '', platform: 'douyin', bindUserId: '' }); await loadChannels();
  } finally { channelSaving.value = false; }
};
const makeLink = async (channel: Channel) => {
  if (!courseId.value) return;
  try { const link = await createDistLink(courseId.value.trim(), channel.id); links.value = [link, ...links.value.filter((item) => item.id !== link.id)]; ElMessage.success('分发链接已生成'); } catch { /* request 层提示服务端原因 */ }
};
const absoluteUrl = (url: string) => url.startsWith('http') ? url : `${window.location.origin}${url}`;
const courseStatusLabel = (status: CourseStatus) => ({ generating: '生成中', review: '待审核', publishing: '发布中', published: '已发布', offline: '已下架', failed: '失败' })[status] || status;
const selectCourse = async (course: CourseListItem) => {
  courseId.value = course.id;
  await loadLinks();
};
const copyCourseId = async (id: string) => {
  if (await copyTextToClipboard(id)) ElMessage.success('课程 ID 已复制');
  else ElMessage.warning('复制失败，请手动选择课程 ID 复制');
};
const copyUrl = async (url: string) => {
  if (await copyTextToClipboard(absoluteUrl(url))) ElMessage.success('链接已复制');
  else ElMessage.warning('复制失败，请手动复制链接');
};
onMounted(async () => { await Promise.all([loadCourses(), loadChannels()]); if (courseId.value) await loadLinks(); });
</script>

<style scoped>
.kgf-page { padding: 24px; max-width: 1500px; margin: 0 auto; }
.kgf-page__head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 20px; }
.kgf-page__eyebrow { margin: 0 0 6px; color: var(--kgf-cyan, #67e8f9); font-size: 13px; }
.kgf-page h1 { margin: 0; font-size: 28px; }
.kgf-page__muted { color: var(--el-text-color-secondary); margin: 8px 0 0; }
.kgf-page__card { margin-bottom: 18px; background: var(--el-bg-color-overlay); }
.kgf-page__card-title { display: flex; align-items: center; justify-content: space-between; }
.course-id { font-family: var(--el-font-family-monospace, monospace); margin-right: 8px; }
</style>
