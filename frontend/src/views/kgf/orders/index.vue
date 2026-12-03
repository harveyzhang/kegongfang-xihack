<template>
  <div class="kgf-page">
    <div class="kgf-page__head"><div><p class="kgf-page__eyebrow">商业化闭环</p><h1>订单与结算</h1><p class="kgf-page__muted">查看订单归因、四方结算和当前分润规则。</p></div><el-button :loading="exporting" @click="exportCsv">导出结算 CSV</el-button></div>
    <el-card shadow="never" class="kgf-page__card"><el-form inline @submit.prevent><el-form-item label="订单类型"><el-select v-model="query.orderType" clearable placeholder="全部"><el-option label="课程订单" value="course" /><el-option label="机构授权" value="org_license" /><el-option label="商用授权" value="commercial_license" /></el-select></el-form-item><el-form-item label="课程 ID"><el-input v-model="query.courseId" clearable /></el-form-item><el-button type="primary" @click="reload">查询</el-button></el-form></el-card>
    <el-card shadow="never" class="kgf-page__card"><el-table v-loading="loading" :data="orders" empty-text="暂无订单"><el-table-column prop="orderNo" label="订单号" min-width="190" /><el-table-column prop="courseTitle" label="课程" min-width="180" /><el-table-column prop="buyerName" label="买家/被授权方" min-width="140" /><el-table-column label="类型" width="110"><template #default="{ row }">{{ orderTypeLabel(row.orderType) }}</template></el-table-column><el-table-column label="金额（元）" width="120"><template #default="{ row }">{{ moneyYuan(row.amountFen) }}</template></el-table-column><el-table-column prop="promoterName" label="达人" width="130" /><el-table-column prop="outletName" label="网点" width="130" /><el-table-column prop="createTime" label="下单时间" width="170" /><el-table-column label="结算" width="100"><template #default="{ row }"><el-button text size="small" @click="showSettlements(row)">查看</el-button></template></el-table-column></el-table><el-pagination v-if="total" v-model:current-page="query.pageNum" :page-size="query.pageSize" :total="total" layout="prev, pager, next" @current-change="load" /></el-card>
    <el-card shadow="never" class="kgf-page__card"><template #header><div class="kgf-page__card-title"><span>分润规则 v{{ rule.version }}</span><el-button type="primary" size="small" :loading="ruleSaving" @click="saveRule">保存规则</el-button></div></template><el-form inline><el-form-item label="创作者"><el-input-number v-model="ruleForm.creatorPct" :min="0" :max="100" /></el-form-item><el-form-item label="平台"><el-input-number v-model="ruleForm.platformPct" :min="0" :max="100" /></el-form-item><el-form-item label="网点"><el-input-number v-model="ruleForm.outletPct" :min="0" :max="100" /></el-form-item><el-form-item label="达人"><el-input-number v-model="ruleForm.promoterPct" :min="0" :max="100" /></el-form-item><el-tag :type="splitRuleTotal(ruleForm) === 100 ? 'success' : 'danger'">合计 {{ splitRuleTotal(ruleForm) }}%</el-tag></el-form></el-card>
    <el-dialog v-model="settlementDialog" title="结算明细" width="620px"><el-table :data="settlements" empty-text="暂无结算明细"><el-table-column prop="partyName" label="分润方" /><el-table-column label="金额（元）"><template #default="{ row }">{{ moneyYuan(row.amountFen) }}</template></el-table-column><el-table-column prop="ruleVersion" label="规则版本" width="100" /></el-table></el-dialog>
  </div>
</template>

<script setup lang="ts">
import { saveAs } from 'file-saver';
import { downloadSettlementCsv, getSettlements, getSplitRule, listOrders, moneyYuan, orderTypeLabel, splitRuleTotal, updateSplitRule, validateSplitRule, type OrderRow, type OrderType, type SettlementRow, type SplitRule, type SplitRulePayload } from '@/api/kgf/orders';

const orders = ref<OrderRow[]>([]); const total = ref(0); const loading = ref(false); const exporting = ref(false); const ruleSaving = ref(false);
const query = reactive<{ orderType: OrderType; courseId: string; pageNum: number; pageSize: number }>({ orderType: '', courseId: '', pageNum: 1, pageSize: 10 });
const rule = reactive<SplitRule>({ version: 0, creatorPct: 0, platformPct: 0, outletPct: 0, promoterPct: 0 });
const ruleForm = reactive<SplitRulePayload>({ creatorPct: 0, platformPct: 0, outletPct: 0, promoterPct: 0 });
const settlementDialog = ref(false); const settlements = ref<SettlementRow[]>([]);
const load = async () => { loading.value = true; try { const page = await listOrders(query); orders.value = page.rows; total.value = page.total; } finally { loading.value = false; } };
const reload = () => { query.pageNum = 1; load(); };
const showSettlements = async (row: OrderRow) => { settlements.value = await getSettlements(row.id); settlementDialog.value = true; };
const saveRule = async () => { const error = validateSplitRule(ruleForm); if (error) return ElMessage.warning(error); ruleSaving.value = true; try { const result = await updateSplitRule(ruleForm); rule.version = result.version; Object.assign(rule, ruleForm); ElMessage.success('分润规则已更新'); } finally { ruleSaving.value = false; } };
const exportCsv = async () => { exporting.value = true; try { const blob = await downloadSettlementCsv(query.orderType); saveAs(blob, `kgf-settlements-${new Date().toISOString().slice(0, 10).replaceAll('-', '')}.csv`); } finally { exporting.value = false; } };
onMounted(async () => { await load(); try { const current = await getSplitRule(); Object.assign(rule, current); Object.assign(ruleForm, current); } catch { /* 权限提示由请求层处理 */ } });
</script>

<style scoped>
.kgf-page { padding: 24px; max-width: 1500px; margin: 0 auto; }
.kgf-page__head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 20px; }
.kgf-page__eyebrow { margin: 0 0 6px; color: var(--kgf-cyan, #67e8f9); font-size: 13px; }
.kgf-page h1 { margin: 0; font-size: 28px; }
.kgf-page__muted { color: var(--el-text-color-secondary); margin: 8px 0 0; }
.kgf-page__card { margin-bottom: 18px; background: var(--el-bg-color-overlay); }
.kgf-page__card-title { display: flex; align-items: center; justify-content: space-between; }
</style>
