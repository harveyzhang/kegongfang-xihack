<template>
  <main class="kgf-kit" data-testid="training-kit-page">
    <header class="kgf-kit__head"><div><p class="kgf-kit__eyebrow">课程配套落地资料</p><h1>实训包</h1></div><div class="kgf-kit__actions"><el-button @click="print">打印</el-button><el-button type="primary" :loading="generating" @click="generate">{{ kit ? '重新生成' : '生成实训包' }}</el-button></div></header>
    <section v-if="error" class="kgf-kit__state" role="alert"><strong>{{ error }}</strong><el-button @click="load">重新加载</el-button></section>
    <section v-else-if="loading" class="kgf-kit__state" aria-busy="true">正在读取实训包…</section>
    <section v-else-if="!kit" class="kgf-kit__state"><strong>还没有实训包</strong><span>只有已发布课程可以生成实训包。</span><el-button type="primary" @click="generate">生成实训包</el-button></section>
    <template v-else>
      <p class="kgf-kit__notice">{{ kit.content.aiLabel }}</p>
      <section class="kgf-kit__card"><h2>教案</h2><article v-for="plan in kit.content.lessonPlans" :key="plan.seq" class="kgf-kit__lesson"><h3>第 {{ plan.seq }} 课 · {{ plan.title }} <small>{{ plan.durationMin }} 分钟</small></h3><p v-if="plan.objectives.length"><b>教学目标：</b>{{ plan.objectives.join('；') }}</p><p v-if="plan.keyPoints.length"><b>关键点：</b>{{ plan.keyPoints.join('；') }}</p><ol><li v-for="(step, index) in plan.steps" :key="`${plan.seq}-${index}`">{{ step.phase }}（{{ step.minutes }} 分钟）：{{ step.activity }}</li></ol></article></section>
      <section class="kgf-kit__card"><h2>练习</h2><article v-for="exercise in kit.content.exercises" :key="`${exercise.lessonSeq}-${exercise.no}`" class="kgf-kit__exercise"><b>{{ exercise.lessonSeq }}-{{ exercise.no }} · {{ exercise.type }}</b><p>{{ exercise.question || exercise.task || '—' }}</p><p v-if="exercise.options?.length">{{ exercise.options.join(' / ') }}</p><small v-if="exercise.answer">参考答案：{{ exercise.answer }}</small></article><p v-if="!kit.content.exercises.length" class="kgf-kit__muted">暂无练习</p></section>
      <section class="kgf-kit__card"><h2>教师指南</h2><p>{{ kit.content.teacherGuide.overview || '暂无概览' }}</p><p v-if="kit.content.teacherGuide.teachingTips.length"><b>教学建议：</b>{{ kit.content.teacherGuide.teachingTips.join('；') }}</p><p v-if="kit.content.teacherGuide.commonMistakes.length"><b>常见错误：</b>{{ kit.content.teacherGuide.commonMistakes.join('；') }}</p><p><b>课堂检查：</b>{{ kit.content.teacherGuide.assessment || '—' }}</p></section>
      <section class="kgf-kit__card kgf-kit__claim"><h2>网点领取</h2><div class="kgf-kit__claim-form"><el-input v-model="outletChannelId" placeholder="输入网点渠道 ID"/><el-button type="primary" :loading="claiming" :disabled="!outletChannelId" @click="claim">领取</el-button></div><p v-if="claimError" class="kgf-kit__error">{{ claimError }}</p><ul v-if="claims.length" class="kgf-kit__claims"><li v-for="item in claims" :key="item.id"><span>{{ item.outletName || `网点 ${item.outletChannelId}` }}</span><time>{{ item.createTime || '—' }}</time></li></ul><p v-else class="kgf-kit__muted">暂无领取记录</p></section>
    </template>
  </main>
</template>

<script setup lang="ts">
import { claimTrainingKit, generateTrainingKit, getTrainingKit, listTrainingKitClaims, type TrainingKit, type TrainingKitClaim } from '@/api/kgf/trainingKit';
const route = useRoute();
const courseId = computed(() => String(route.params.courseId || route.params.id || ''));
const kit = ref<TrainingKit | null>(null); const claims = ref<TrainingKitClaim[]>([]); const loading = ref(false); const generating = ref(false); const claiming = ref(false); const error = ref(''); const claimError = ref(''); const outletChannelId = ref('');
async function load() { if (!courseId.value) { error.value = '缺少课程编号'; return; } loading.value = true; error.value = ''; try { kit.value = await getTrainingKit(courseId.value); if (kit.value) claims.value = await listTrainingKitClaims(kit.value.id); } catch (e: any) { error.value = e?.message || '实训包加载失败'; } finally { loading.value = false; } }
async function generate() { generating.value = true; error.value = ''; try { kit.value = await generateTrainingKit(courseId.value, !!kit.value); claims.value = await listTrainingKitClaims(kit.value.id); ElMessage.success('实训包已生成'); } catch (e: any) { error.value = e?.message || '实训包生成失败'; } finally { generating.value = false; } }
async function claim() { if (!kit.value || !outletChannelId.value) return; claiming.value = true; claimError.value = ''; try { const item = await claimTrainingKit(kit.value.id, outletChannelId.value); claims.value = [item, ...claims.value]; outletChannelId.value = ''; ElMessage.success('网点领取成功'); } catch (e: any) { claimError.value = e?.message || '领取失败'; } finally { claiming.value = false; } }
function print() { window.print(); }
onMounted(load);
</script>

<style scoped>
.kgf-kit { padding: 24px; max-width: 1100px; color: var(--kgf-text, #e5e7eb); }
.kgf-kit__head { display: flex; justify-content: space-between; gap: 20px; align-items: center; margin-bottom: 20px; }
.kgf-kit__eyebrow { margin: 0 0 6px; color: var(--kgf-text-muted, #94a3b8); font-size: 13px; }
h1 { margin: 0; font-size: 28px; } h2 { margin: 0 0 14px; font-size: 20px; } h3 { margin: 0 0 10px; font-size: 16px; } h3 small { color: var(--kgf-text-muted, #94a3b8); font-weight: 400; }
.kgf-kit__state { min-height: 180px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 10px; border: 1px solid var(--kgf-border, #29334a); border-radius: 14px; color: var(--kgf-text-secondary, #b9c2d6); }
.kgf-kit__notice { padding: 10px 14px; border-left: 3px solid #a78bfa; background: rgba(139, 92, 246, .12); color: #ddd6fe; }
.kgf-kit__card { margin: 16px 0; padding: 20px; border: 1px solid var(--kgf-border, #29334a); border-radius: 14px; background: var(--kgf-surface, rgba(20, 28, 49, .8)); }
.kgf-kit__lesson, .kgf-kit__exercise { padding: 12px 0; border-top: 1px solid var(--kgf-border, #29334a); } .kgf-kit__lesson:first-of-type, .kgf-kit__exercise:first-of-type { border-top: 0; }
p { line-height: 1.7; } li { margin: 6px 0; line-height: 1.6; }
.kgf-kit__muted { color: var(--kgf-text-muted, #94a3b8); } .kgf-kit__error { color: #fda4af; }
.kgf-kit__claim-form { display: flex; gap: 10px; max-width: 480px; } .kgf-kit__claims { list-style: none; margin: 16px 0 0; padding: 0; } .kgf-kit__claims li { display: flex; justify-content: space-between; gap: 20px; border-top: 1px solid var(--kgf-border, #29334a); padding: 10px 0; }
@media print { .kgf-kit { max-width: none; color: #111; padding: 0; } .kgf-kit__actions, .kgf-kit__claim { display: none; } .kgf-kit__card { break-inside: avoid; border: 1px solid #bbb; background: #fff; } .kgf-kit__notice { color: #111; background: #f3f3f3; } }
</style>
