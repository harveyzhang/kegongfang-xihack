<template>
  <main class="kgf-ledger" data-testid="ledger-page">
    <header class="kgf-ledger__head">
      <div><p class="kgf-ledger__eyebrow">不可篡改的发布记录</p><h1>存证</h1></div>
      <el-button @click="load" :loading="loading">刷新</el-button>
    </header>
    <section v-if="error" class="kgf-ledger__state" role="alert"><strong>存证列表加载失败</strong><el-button @click="load">重新加载</el-button></section>
    <section v-else-if="loading && !rows.length" class="kgf-ledger__state" aria-busy="true">正在读取存证链…</section>
    <section v-else-if="!rows.length" class="kgf-ledger__state"><strong>暂时没有存证</strong><span>课程发布或授权后，记录会出现在这里。</span></section>
    <div v-else class="kgf-ledger__table-wrap">
      <table class="kgf-ledger__table">
        <thead><tr><th>序号</th><th>对象</th><th>类型</th><th>内容哈希</th><th>时间</th><th>操作</th></tr></thead>
        <tbody><tr v-for="entry in rows" :key="entry.id">
          <td>#{{ entry.seq }}</td><td>{{ entry.objectTitle || '未命名对象' }}</td><td>{{ entry.objectType === 'license' ? '授权' : '课程' }}</td>
          <td><code :title="entry.contentHash">{{ shortHash(entry.contentHash) }}</code></td><td>{{ entry.createdAt || '—' }}</td>
          <td><a :href="verifyHref(entry.verifyUrl, entry.id)" target="_blank" rel="noopener">核验</a></td>
        </tr></tbody>
      </table>
      <el-pagination v-if="total > query.pageSize" v-model:current-page="query.pageNum" layout="prev, pager, next" :page-size="query.pageSize" :total="total" @current-change="load" />
    </div>
  </main>
</template>

<script setup lang="ts">
import { listLedger, type LedgerItem } from '@/api/kgf/ledger';

const rows = ref<LedgerItem[]>([]);
const total = ref(0);
const loading = ref(false);
const error = ref(false);
const query = reactive({ pageNum: 1, pageSize: 15 });
const shortHash = (value: string) => value ? `${value.slice(0, 10)}…${value.slice(-8)}` : '—';
const verifyHref = (value: string, id: string) => value || `/p/verify/${id}`;
async function load() {
  loading.value = true; error.value = false;
  try { const page = await listLedger(query); rows.value = page.rows; total.value = page.total; }
  catch { error.value = true; }
  finally { loading.value = false; }
}
onMounted(load);
</script>

<style scoped>
.kgf-ledger { padding: 24px; max-width: 1500px; color: var(--kgf-text, #e5e7eb); }
.kgf-ledger__head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 20px; }
.kgf-ledger__eyebrow { margin: 0 0 6px; color: var(--kgf-text-muted, #94a3b8); font-size: 13px; }
h1 { margin: 0; font-size: 28px; }
.kgf-ledger__state { min-height: 180px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 10px; border: 1px solid var(--kgf-border, #29334a); border-radius: 14px; color: var(--kgf-text-secondary, #b9c2d6); }
.kgf-ledger__table-wrap { overflow: auto; border: 1px solid var(--kgf-border, #29334a); border-radius: 14px; }
.kgf-ledger__table { width: 100%; border-collapse: collapse; min-width: 860px; }
th, td { padding: 13px 16px; text-align: left; border-bottom: 1px solid var(--kgf-border, #29334a); white-space: nowrap; }
th { color: var(--kgf-text-muted, #94a3b8); font-size: 12px; font-weight: 500; }
tr:last-child td { border-bottom: 0; }
a { color: var(--kgf-cyan-soft, #67e8f9); }
code { color: #c4b5fd; }
.el-pagination { padding: 14px; justify-content: flex-end; }
</style>
