<template>
  <div class="kgf-cr">
    <!-- 语音自检未通过：红色提示 -->
    <section v-if="ttsFailed" class="kgf-cr__alert" role="alert" data-testid="tts-fail-note">
      <KgfIcon name="alert" :size="20" />
      <div>
        <strong>语音自检未通过</strong>
        <p>
          有
          {{ ttsFailedN }}
          段语音在自动重新合成后，仍未通过字节核对或识别回测，课程已标记为需人工确认。请在下方「语音自检」里查看识别文本，抽听对应语音，必要时重新发布。
        </p>
      </div>
    </section>

    <!-- 已发布：入口与篡改演示 -->
    <section v-if="status === 'published'" class="kgf-cr__pub kgf-glass kgf-glow-border" data-testid="published-panel">
      <div class="kgf-cr__pub-top">
        <div class="kgf-cr__pub-head">
          <span class="kgf-cr__pub-badge"><KgfIcon name="check" :size="20" /></span>
          <div>
            <h3 class="kgf-cr__pub-title">已发布 · v{{ detail.course.version }}</h3>
            <p class="kgf-cr__pub-meta">
              {{ fmtFullTime(detail.course.publishedAt)
              }}<template v-if="detail.course.ledgerEntryId"> · 存证编号 #{{ detail.course.ledgerEntryId }}</template>
            </p>
          </div>
        </div>
        <div class="kgf-cr__pub-actions">
          <a :href="publicHref" target="_blank" rel="noopener" class="kgf-cr__btn kgf-cr__btn--grad" data-testid="open-course-page">
            <KgfIcon name="presenter" :size="17" />打开数字人课程页<KgfIcon name="arrowUpRight" :size="15" />
          </a>
          <a v-if="verifyHref" :href="verifyHref" target="_blank" rel="noopener" class="kgf-cr__btn" data-testid="open-verify-page">
            <KgfIcon name="evidence" :size="17" />打开核验页<KgfIcon name="arrowUpRight" :size="15" />
          </a>
          <button type="button" class="kgf-cr__btn kgf-cr__btn--ghost" @click="copyLink"><KgfIcon name="copy" :size="16" />复制课程页链接</button>
        </div>
      </div>

      <ul v-if="hasMedia" class="kgf-cr__langs" aria-label="三语媒体">
        <li v-for="s in langStats" :key="s.lang" class="kgf-cr__lang">
          <span class="kgf-cr__lang-name">{{ LANG_LABEL[s.lang] }}</span>
          <span class="kgf-cr__lang-val"
            >{{ s.count }} 节语音<template v-if="s.ms"> · {{ fmtDuration(s.ms) }}</template></span
          >
        </li>
      </ul>

      <div class="kgf-cr__tamper" :class="{ 'is-on': tampered }">
        <div class="kgf-cr__tamper-text">
          <strong><KgfIcon :name="tampered ? 'shieldX' : 'evidence'" :size="16" />篡改演示</strong>
          <p v-if="tampered">已把第 1 课讲稿的第 1 个字替换为「＊」。打开核验页会看到「内容与存证不一致」；点击恢复后重新通过。</p>
          <p v-else>演示存证的防篡改：把第 1 课讲稿的第 1 个字替换为「＊」，核验页随即失败；恢复后再次通过。</p>
        </div>
        <button type="button" class="kgf-cr__btn kgf-cr__btn--danger" :disabled="tampering" data-testid="tamper-toggle" @click="toggleTamper">
          {{ tampering ? '处理中…' : tampered ? '恢复原文' : '模拟篡改' }}
        </button>
      </div>
    </section>

    <div class="kgf-cr__grid">
      <!-- 左：课节、知识卡片、原文 -->
      <div class="kgf-cr__main">
        <section class="kgf-cr__card kgf-glass" aria-label="课节内容">
          <header class="kgf-cr__bar">
            <div class="kgf-cr__tabs" role="tablist" aria-label="课节">
              <button
                v-for="(l, i) in draft"
                :key="l.seq"
                type="button"
                role="tab"
                class="kgf-cr__tab"
                :class="{ 'is-active': i === activeIdx }"
                :aria-selected="i === activeIdx"
                @click="activeIdx = i"
              >
                第 {{ l.seq }} 课
              </button>
            </div>
            <div v-if="canEdit" class="kgf-cr__edit">
              <template v-if="editing">
                <el-button size="small" @click="cancelEdit">取消</el-button>
                <el-button size="small" type="primary" :loading="saving" @click="save()">保存修改</el-button>
              </template>
              <el-button v-else size="small" data-testid="edit-lessons" @click="editing = true"><KgfIcon name="edit" :size="14" />编辑课节</el-button>
            </div>
          </header>

          <template v-if="lesson">
            <div class="kgf-cr__lesson" :key="lesson.seq">
              <el-input
                v-if="editing"
                v-model="lesson.title"
                size="large"
                maxlength="200"
                show-word-limit
                placeholder="课节标题"
                aria-label="课节标题"
              />
              <h3 v-else class="kgf-cr__lesson-title">{{ lesson.title }}</h3>

              <h4 class="kgf-cr__sec">
                讲稿<span class="kgf-cr__count" :class="{ 'is-over': lesson.script.length > 600 }"
                  >{{ lesson.script.length }} 字<template v-if="lesson.script.length > 600">，建议不超过 600 字</template></span
                >
              </h4>
              <el-input v-if="editing" v-model="lesson.script" type="textarea" :autosize="{ minRows: 6, maxRows: 20 }" aria-label="讲稿" />
              <p v-else class="kgf-cr__script">{{ lesson.script }}</p>

              <h4 class="kgf-cr__sec">
                知识点<span class="kgf-cr__count">{{ lesson.keyPoints.length }} 个 · 悬停出处查看资料原文</span>
              </h4>
              <ol class="kgf-cr__kps">
                <li v-for="(kp, i) in lesson.keyPoints" :key="i" class="kgf-cr__kp">
                  <span class="kgf-cr__kp-no">{{ i + 1 }}</span>
                  <div class="kgf-cr__kp-body">
                    <el-input
                      v-if="editing"
                      v-model="kp.text"
                      type="textarea"
                      :autosize="{ minRows: 1, maxRows: 6 }"
                      :aria-label="`知识点 ${i + 1}`"
                    />
                    <p v-else class="kgf-cr__kp-text">{{ kp.text }}</p>
                    <div v-if="kp.anchors.length" class="kgf-cr__anchors">
                      <AnchorChip v-for="a in kp.anchors" :key="a" :no="a" :text="paras[a]" @pick="locate" />
                    </div>
                  </div>
                </li>
              </ol>

              <h4 class="kgf-cr__sec">
                测验<span class="kgf-cr__count">{{ lesson.quiz.length }} 题</span>
              </h4>
              <div v-for="(q, qi) in lesson.quiz" :key="qi" class="kgf-cr__quiz">
                <div class="kgf-cr__q-head">
                  <span class="kgf-cr__q-no">Q{{ qi + 1 }}</span>
                  <el-input
                    v-if="editing"
                    v-model="q.question"
                    type="textarea"
                    :autosize="{ minRows: 1, maxRows: 5 }"
                    :aria-label="`第 ${qi + 1} 题题干`"
                  />
                  <p v-else class="kgf-cr__q-text">{{ q.question }}</p>
                </div>
                <ul class="kgf-cr__opts">
                  <li v-for="(o, oi) in q.options" :key="oi" class="kgf-cr__opt" :class="{ 'is-correct': LETTERS[oi] === q.answer }">
                    <span class="kgf-cr__opt-letter">{{ LETTERS[oi] }}</span>
                    <el-input v-if="editing" v-model="q.options[oi]" size="small" :aria-label="`第 ${qi + 1} 题选项 ${LETTERS[oi]}`" />
                    <span v-else class="kgf-cr__opt-text">{{ o }}</span>
                    <KgfIcon v-if="LETTERS[oi] === q.answer && !editing" name="check" :size="16" class="kgf-cr__opt-ok" />
                  </li>
                </ul>
                <div class="kgf-cr__q-foot">
                  <div v-if="editing" class="kgf-cr__ans">
                    <span>正确答案</span>
                    <el-radio-group v-model="q.answer" size="small">
                      <el-radio-button v-for="(_, oi) in q.options" :key="oi" :value="LETTERS[oi]">{{ LETTERS[oi] }}</el-radio-button>
                    </el-radio-group>
                  </div>
                  <div v-if="q.anchors.length" class="kgf-cr__anchors">
                    <AnchorChip v-for="a in q.anchors" :key="a" :no="a" :text="paras[a]" @pick="locate" />
                  </div>
                </div>
              </div>
            </div>
          </template>
        </section>

        <SpeechCheckPanel v-if="hasAudio" :detail="detail" :status="status" :reload="reload" />

        <section v-if="detail.cards.length" class="kgf-cr__card kgf-glass" aria-label="知识卡片">
          <h3 class="kgf-cr__h3">
            知识卡片<span class="kgf-cr__count">{{ detail.cards.length }} 张</span>
          </h3>
          <ul class="kgf-cr__cards">
            <li v-for="(c, i) in detail.cards" :key="i" class="kgf-cr__kcard">
              <h4 class="kgf-cr__kcard-title">{{ c.title }}</h4>
              <p class="kgf-cr__kcard-body">{{ c.body }}</p>
              <div v-if="c.anchors.length" class="kgf-cr__anchors">
                <AnchorChip v-for="a in c.anchors" :key="a" :no="a" :text="paras[a]" @pick="locate" />
              </div>
            </li>
          </ul>
        </section>

        <section class="kgf-cr__card kgf-glass" aria-label="原文资料">
          <button type="button" class="kgf-cr__src-toggle" :aria-expanded="sourceOpen" @click="sourceOpen = !sourceOpen">
            <span class="kgf-cr__h3 kgf-cr__h3--inline"
              ><KgfIcon name="doc" :size="18" />原文资料<span class="kgf-cr__count"
                >{{ detail.source.title || '未命名资料' }} · 共 {{ detail.source.paragraphs.length }} 段</span
              ></span
            >
            <KgfIcon name="chevronDown" :size="18" class="kgf-cr__chev" :class="{ 'is-open': sourceOpen }" />
          </button>
          <ol v-show="sourceOpen" class="kgf-cr__src">
            <li
              v-for="p in detail.source.paragraphs"
              :id="`kgf-src-${p.no}`"
              :key="p.no"
              class="kgf-cr__para"
              :class="{ 'is-flash': flashNo === p.no }"
            >
              <span class="kgf-cr__para-no">{{ p.no }}</span>
              <p>{{ p.text }}</p>
            </li>
          </ol>
        </section>
      </div>

      <!-- 右：发布、评测、合规、讲师形象 -->
      <div class="kgf-cr__aside" role="complementary" aria-label="发布、评测与合规">
        <section v-if="canEdit" class="kgf-cr__card kgf-cr__act kgf-glass kgf-glow-border" aria-label="发布" data-testid="publish-panel">
          <div class="kgf-cr__act-row">
            <span class="kgf-cr__act-k">售价</span>
            <span class="kgf-cr__act-v">{{ fmtFen(detail.course.priceFen) }}<small>演示</small></span>
          </div>
          <p v-if="dirty" class="kgf-cr__dirty"><i />有未保存的修改，发布时会先保存</p>
          <el-button
            type="primary"
            size="large"
            class="kgf-btn-grad kgf-cr__publish"
            :disabled="detail.publishBlocked || !voiceConfirmed"
            :loading="saving"
            data-testid="publish-btn"
            @click="openPublish"
          >
            确认发布<KgfIcon name="arrowRight" :size="18" />
          </el-button>
          <p v-if="detail.publishBlocked" class="kgf-cr__why is-block" role="alert">
            <KgfIcon name="alert" :size="15" /><span
              >存在阻断级合规问题，不能发布。请修改相关讲稿并保存，再重新发布。<button type="button" class="kgf-cr__jump" @click="jumpCompliance">
                查看问题
              </button></span
            >
          </p>
          <p v-else-if="!voiceConfirmed" class="kgf-cr__why is-warn">
            <KgfIcon name="volume" :size="15" />请先生成试听并确认音色，避免直接合成错误语言或声音。
          </p>
          <p v-else-if="detail.course.flagged" class="kgf-cr__why is-warn">
            <KgfIcon name="alert" :size="15" />评测未达 90%，发布时需要你勾选人工确认。
          </p>
          <p v-else class="kgf-cr__why">发布后自动生成英、日版本与三语语音字幕，并写入版权存证。</p>
        </section>
        <section class="kgf-cr__card kgf-glass" aria-label="自动评测">
          <h3 class="kgf-cr__h3">自动评测<span class="kgf-cr__count">两项均需 ≥ 90%</span></h3>
          <div class="kgf-cr__rings">
            <ScoreRing :value="detail.evalReport.coverage" label="出处覆盖率" />
            <ScoreRing :value="detail.evalReport.quiz" label="测验自检" />
          </div>
          <ul v-if="detail.evalReport.notes.length" class="kgf-cr__notes">
            <li v-for="(n, i) in detail.evalReport.notes" :key="i">{{ n }}</li>
          </ul>
          <p v-if="evalFlagged" class="kgf-cr__flagnote"><KgfIcon name="alert" :size="15" />有评测项未达标，发布前需要人工确认。</p>
        </section>

        <section class="kgf-cr__card kgf-glass" aria-label="合规检查" data-testid="compliance-panel">
          <h3 class="kgf-cr__h3">
            合规检查
            <span v-if="compliance.available" class="kgf-cr__count">
              <b v-if="blockIssues.length" class="kgf-cr__n kgf-cr__n--block">阻断 {{ blockIssues.length }}</b>
              <b v-if="warnIssues.length" class="kgf-cr__n kgf-cr__n--warn">警告 {{ warnIssues.length }}</b>
            </span>
          </h3>
          <p v-if="compliance.available && compliance.judgeError" class="kgf-cr__flagnote">
            <KgfIcon name="alert" :size="15" />模型审查没有完成，当前只有关键词检查的结果。
          </p>
          <p v-if="!compliance.available" class="kgf-cr__empty">待接入</p>
          <p v-else-if="!compliance.issues.length" class="kgf-cr__ok"><KgfIcon name="check" :size="16" />两道检查均未发现问题</p>
          <ul v-else class="kgf-cr__issues">
            <li v-for="(it, i) in sortedIssues" :key="i" class="kgf-cr__issue" :class="`is-${it.level}`">
              <div class="kgf-cr__issue-top">
                <span class="kgf-cr__lv">{{ it.level === 'block' ? '阻断' : '警告' }}</span>
                <span class="kgf-cr__src-tag">{{ it.source === 'keyword' ? '关键词' : '模型审查' }}</span>
              </div>
              <q v-if="it.excerpt" class="kgf-cr__excerpt">{{ it.excerpt }}</q>
              <p v-if="it.reason" class="kgf-cr__reason">{{ it.reason }}</p>
            </li>
          </ul>
        </section>

        <section class="kgf-cr__card kgf-glass" aria-label="讲师形象">
          <h3 class="kgf-cr__h3">
            讲师形象<span class="kgf-cr__count">{{ detail.avatars.length ? '选择数字人形象' : '' }}</span>
          </h3>
          <div v-if="detail.avatars.length" class="kgf-cr__avatars" role="radiogroup" aria-label="讲师形象">
            <button
              v-for="(a, i) in detail.avatars"
              :key="a.id"
              type="button"
              role="radio"
              class="kgf-cr__avatar"
              :class="{ 'is-on': avatarId === a.id }"
              :aria-checked="avatarId === a.id"
              :disabled="!canEdit"
              @click="selectAvatar(a)"
            >
              <span class="kgf-cr__avatar-img">
                <img :src="avatarSrc(a.id)" :alt="a.label || `形象 ${i + 1}`" loading="lazy" @error="broken.add(a.id)" />
                <i v-if="avatarId === a.id" class="kgf-cr__avatar-ok"><KgfIcon name="check" :size="12" /></i>
              </span>
              <span class="kgf-cr__avatar-label">{{ a.label || `形象 ${i + 1}` }}</span>
            </button>
          </div>
          <div v-else class="kgf-cr__noavatar">
            <p class="kgf-cr__empty">还没有讲师形象预设</p>
            <el-button v-if="canEdit" type="primary" plain :loading="avatarBusy" @click="makePresets">
              {{ avatarBusy ? '生成中，约需 1 分钟' : '生成 4 个形象预设' }}
            </el-button>
          </div>
        </section>

        <section class="kgf-cr__card kgf-glass" aria-label="当前课程声音">
          <h3 class="kgf-cr__h3">当前课程声音</h3>
          <p>{{ currentVoiceLabel }}</p>
          <p class="kgf-cr__preview-hint">通过下方试听选择并确认音色，个人复刻声音可独立于讲师形象使用。</p>
        </section>

        <CourseAssetBindings :course-id="courseId" :status="status" />
        <CourseBackgroundMusic :course-id="courseId" :status="status" />

        <section v-if="canEdit" class="kgf-cr__card kgf-glass kgf-cr__preview" aria-label="合成前试听" data-testid="voice-preview-panel">
          <h3 class="kgf-cr__h3">合成前试听<span class="kgf-cr__count">确认后才开始全量合成</span></h3>
          <p class="kgf-cr__preview-hint">先用课稿的一小段生成试听，音频最多 8 秒；文字较短时按实际时长播放。确认语言和音色后再发布。</p>
          <div class="kgf-cr__preview-row">
            <el-select v-model="previewLanguage" aria-label="试听语言" :disabled="previewBusy || previewConfirming" @change="resetPreviewText">
              <el-option v-for="lang in COURSE_LANGS" :key="lang" :label="LANG_LABEL[lang]" :value="lang" />
            </el-select>
            <el-select
              v-model="previewVoiceId"
              aria-label="试听音色"
              filterable
              :loading="voiceCatalogLoading"
              :disabled="previewBusy || previewConfirming"
            >
              <el-option v-for="voice in previewVoiceOptions" :key="voice.id" :label="voice.label" :value="voice.id">
                <span>{{ voice.label }}</span
                ><small>{{ voiceSourceLabel(voice.source) }}</small>
              </el-option>
            </el-select>
          </div>
          <div class="kgf-cr__preview-actions">
            <el-button link :loading="voiceCatalogLoading" :disabled="previewBusy || previewConfirming" @click="loadVoiceCatalog"
              >刷新音色目录</el-button
            >
            <el-button link :disabled="previewBusy || previewConfirming" @click="router.push('/kgf/assets')">管理本人复刻音色</el-button>
          </div>
          <el-input
            v-model="previewText"
            type="textarea"
            :disabled="previewBusy || previewConfirming"
            :autosize="{ minRows: 2, maxRows: 5 }"
            :maxlength="previewMaxChars"
            show-word-limit
            :placeholder="`默认取当前语言课稿开头，最多 ${previewMaxChars} 字符`"
            aria-label="试听文本"
          />
          <p v-if="voiceCatalogWarning" class="kgf-cr__preview-warning">{{ voiceCatalogWarning }}</p>
          <div class="kgf-cr__preview-actions">
            <el-button
              type="primary"
              plain
              :loading="previewBusy"
              :disabled="!previewVoiceId || previewConfirming || voiceCatalogLoading"
              data-testid="voice-preview-btn"
              @click="runVoicePreview"
              >生成试听</el-button
            >
            <audio v-if="voicePreview?.audioUrl" :src="voicePreview.audioUrl" controls preload="metadata" aria-label="试听音频" />
            <span v-if="voicePreview?.audioUrl">实际试听 {{ (voicePreview.durationMs / 1000).toFixed(1) }} 秒</span>
          </div>
          <div v-if="voicePreview" class="kgf-cr__preview-confirm">
            <el-checkbox v-model="previewAccepted">我已听过这段试听，确认使用这个音色</el-checkbox>
            <el-button
              type="success"
              :loading="previewConfirming"
              :disabled="!previewAccepted"
              data-testid="voice-preview-confirm"
              @click="confirmPreview"
              >确认音色</el-button
            >
          </div>
          <p v-if="voiceConfirmed" class="kgf-cr__preview-ok"><KgfIcon name="check" :size="15" />音色已确认，点击“确认发布”才会开始三语正式合成。</p>
        </section>

        <section v-if="lifecycleActions" class="kgf-cr__card kgf-glass" aria-label="课程状态操作">
          <h3 class="kgf-cr__h3">
            课程状态<span class="kgf-cr__count">{{ status === 'offline' ? '已下架' : status }}</span>
          </h3>
          <div class="kgf-cr__lifecycle">
            <el-button v-if="status === 'published'" type="warning" plain :loading="lifecycleBusy" @click="takeOffline">下架课程</el-button>
            <el-button v-if="status === 'offline'" type="primary" plain :loading="lifecycleBusy" @click="putOnline">重新上架</el-button>
            <el-button v-if="['offline', 'review', 'failed'].includes(status)" type="danger" plain :loading="lifecycleBusy" @click="removeCourse"
              >删除课程</el-button
            >
          </div>
          <p class="kgf-cr__lifecycle-hint">下架保留存证、订单和结算；有订单的课程删除会被后端拒绝。</p>
        </section>
      </div>
    </div>

    <el-dialog v-model="publishOpen" title="确认发布" width="520px" align-center append-to-body :close-on-click-modal="false">
      <p class="kgf-cr__dlg-lead">将发布《{{ detail.course.title }}》，系统会自动完成：</p>
      <ul class="kgf-cr__dlg-list">
        <li><KgfIcon name="globe" :size="16" />生成英文、日文两个语言版本</li>
        <li><KgfIcon name="presenter" :size="16" />为中、英、日三语合成语音与字幕</li>
        <li><KgfIcon name="evidence" :size="16" />写入版权存证，生成可公开核验的存证编号</li>
      </ul>
      <label v-if="detail.course.flagged" class="kgf-cr__confirm">
        <el-checkbox v-model="confirmFlagged" />
        <span>评测有未达标项。我已人工核对课程内容，确认发布（将记录确认人）。</span>
      </label>
      <template #footer>
        <el-button @click="publishOpen = false">再检查一下</el-button>
        <el-button
          type="primary"
          class="kgf-btn-grad"
          :loading="publishing"
          :disabled="detail.course.flagged && !confirmFlagged"
          data-testid="publish-confirm"
          @click="doPublish"
        >
          开始发布
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';
import avatarFallback from '@/assets/images/kgf-avatar.svg';
import {
  confirmCourseVoice,
  deleteCourse,
  generateAvatarPresets,
  getVoiceCatalog,
  offlineCourse,
  onlineCourse,
  previewCourseVoice,
  publishCourse,
  tamperDemo,
  updateCourseLessons
} from '@/api/kgf/course';
import { LANG_LABEL, fmtDuration, fmtFen, fmtFullTime, publicMediaUrl, ttsFailedCount } from '@/kgf/course';
import { COURSE_LANGS } from '@/api/kgf/types';
import { preserveVoiceForAvatar, voiceSourceLabel } from '@/kgf/voiceProfiles';
import type { AvatarPreset, CourseDetail, CourseLang, Lesson, VoiceCatalogItem, VoicePreview } from '@/api/kgf/types';
import AnchorChip from './AnchorChip.vue';
import ScoreRing from './ScoreRing.vue';
import SpeechCheckPanel from './SpeechCheckPanel.vue';
import CourseAssetBindings from './CourseAssetBindings.vue';
import CourseBackgroundMusic from './CourseBackgroundMusic.vue';

const props = defineProps<{ detail: CourseDetail; status: string; reload: () => Promise<void> }>();

const LETTERS = ['A', 'B', 'C', 'D', 'E', 'F'];
const router = useRouter();

const clone = <T,>(v: T): T => JSON.parse(JSON.stringify(v));
const defaultAvatarOf = (d: CourseDetail) => (d.avatars.find((a) => /^(f|female|女)/i.test(a.gender)) ?? d.avatars[0])?.id ?? '';
const effectiveAvatarOf = (d: CourseDetail) => d.course.avatarMediaId || defaultAvatarOf(d);
const avatarGenderOf = (d: CourseDetail, id: string) => d.avatars.find((a) => a.id === id)?.gender || '';
const defaultVoiceOf = (d: CourseDetail, avatarId: string) => {
  const gender = avatarGenderOf(d, avatarId);
  return d.voices.find((v) => v.gender === gender)?.id || d.voices[0]?.id || '';
};
const effectiveVoiceOf = (d: CourseDetail) => {
  const avatarId = effectiveAvatarOf(d);
  const gender = avatarGenderOf(d, avatarId);
  const selected = d.voices.find((v) => v.id === d.course.voiceProfileId && (!gender || v.gender === gender));
  return (
    selected?.id ||
    (d.course.voiceProfileId && !d.voices.some((v) => v.id === d.course.voiceProfileId) ? d.course.voiceProfileId : defaultVoiceOf(d, avatarId))
  );
};
const isTamperedOf = (d: CourseDetail) => (d.lessons.zh[0]?.script ?? '').startsWith('＊');

const courseId = computed(() => props.detail.course.id);
const canEdit = computed(() => props.status === 'review');

const draft = ref<Lesson[]>(clone(props.detail.lessons.zh));
const avatarId = ref(effectiveAvatarOf(props.detail));
const voiceId = ref(effectiveVoiceOf(props.detail));
const lifecycleBusy = ref(false);
const editing = ref(false);
const activeIdx = ref(0);
const saving = ref(false);
const tampered = ref(isTamperedOf(props.detail));
const tampering = ref(false);
const publishOpen = ref(false);
const publishing = ref(false);
const confirmFlagged = ref(false);
const avatarBusy = ref(false);
const sourceOpen = ref(false);
const flashNo = ref('');
const broken = reactive(new Set<string>());
const voiceCatalog = ref<VoiceCatalogItem[]>([]);
const voiceCatalogWarning = ref('');
const voiceCatalogLoading = ref(false);
const previewLanguage = ref<CourseLang>('zh');
const previewVoiceId = ref('');
const previewText = ref('');
const voicePreview = ref<VoicePreview | null>(null);
const previewAccepted = ref(false);
const previewBusy = ref(false);
const previewConfirming = ref(false);
const previewNeedsConfirmation = ref(false);
const voiceConfirmed = computed(
  () =>
    props.detail.course.voicePreviewConfirmed &&
    !previewNeedsConfirmation.value &&
    !previewBusy.value &&
    !dirty.value &&
    previewVoiceId.value === voiceId.value
);
let previewGeneration = 0;
let previewRequest = 0;
let catalogGeneration = 0;
let previewDisposed = false;

const lesson = computed(() => draft.value[activeIdx.value]);
const paras = computed<Record<string, string>>(() => Object.fromEntries(props.detail.source.paragraphs.map((p) => [p.no, p.text])));
const compliance = computed(() => props.detail.compliance);
const blockIssues = computed(() => compliance.value.issues.filter((i) => i.level === 'block'));
const warnIssues = computed(() => compliance.value.issues.filter((i) => i.level === 'warn'));
const sortedIssues = computed(() => [...blockIssues.value, ...warnIssues.value]);

const hasAudio = computed(() => props.detail.media.some((m) => m.kind === 'audio'));
const ttsFailedN = computed(() => ttsFailedCount(props.detail.media));
const ttsFailed = computed(() => props.status !== 'publishing' && ttsFailedN.value > 0);
const evalFlagged = computed(() => {
  const { coverage, quiz } = props.detail.evalReport;
  return (coverage !== null && coverage < 90) || (quiz !== null && quiz < 90);
});

const currentVoiceLabel = computed(
  () =>
    voiceCatalog.value.find((v) => v.id === voiceId.value)?.label ||
    props.detail.voices.find((v) => v.id === voiceId.value)?.label ||
    (voiceId.value.startsWith('personal:') ? '本人复刻音色' : '尚未确认音色')
);
const lifecycleActions = computed(() => ['published', 'offline', 'review', 'failed'].includes(props.status));
const previewVoiceOptions = computed(() =>
  voiceCatalog.value.length ? voiceCatalog.value : props.detail.voices.map((voice) => ({ ...voice, source: 'preset', type: 'preset' }))
);
const previewMaxChars = computed(() => (previewLanguage.value === 'en' ? 64 : 32));

const dirty = computed(
  () =>
    JSON.stringify(draft.value) !== JSON.stringify(props.detail.lessons.zh) ||
    avatarId.value !== effectiveAvatarOf(props.detail) ||
    voiceId.value !== effectiveVoiceOf(props.detail)
);

// 数据重新拉取后（保存、发布、篡改演示）以服务端为准
watch(
  () => props.detail,
  (d) => {
    draft.value = clone(d.lessons.zh);
    avatarId.value = effectiveAvatarOf(d);
    voiceId.value = effectiveVoiceOf(d);
    tampered.value = isTamperedOf(d);
    editing.value = false;
    if (activeIdx.value >= draft.value.length) activeIdx.value = 0;
  }
);

function selectAvatar(avatar: AvatarPreset) {
  avatarId.value = avatar.id;
  voiceId.value = preserveVoiceForAvatar(voiceId.value, avatar.gender, props.detail.voices, defaultVoiceOf(props.detail, avatar.id));
}

function defaultPreviewText(lang: CourseLang) {
  const script = props.detail.lessons[lang]?.[0]?.script || props.detail.source.paragraphs[0]?.text || '';
  return script
    .replace(/\[P\d+\]/g, '')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, previewMaxChars.value);
}

function resetPreviewText() {
  previewText.value = defaultPreviewText(previewLanguage.value);
  invalidatePreview();
}

function invalidatePreview() {
  previewGeneration++;
  voicePreview.value = null;
  previewAccepted.value = false;
}
watch([previewVoiceId, previewLanguage, previewText, courseId, avatarId, voiceId], invalidatePreview, { flush: 'sync' });
watch(courseId, () => {
  previewRequest++;
  previewBusy.value = false;
  previewConfirming.value = false;
  previewNeedsConfirmation.value = false;
  resetPreviewText();
  void loadVoiceCatalog();
});

async function loadVoiceCatalog() {
  const current = ++catalogGeneration;
  const desired = previewVoiceId.value || voiceId.value;
  voiceCatalogLoading.value = true;
  try {
    const result = await getVoiceCatalog();
    if (previewDisposed || current !== catalogGeneration) return;
    voiceCatalog.value = result.voices;
    voiceCatalogWarning.value = result.warning;
    previewVoiceId.value =
      result.voices.find((voice) => voice.id === desired)?.id || (desired.startsWith('personal:') ? '' : result.voices[0]?.id || voiceId.value);
    if (desired.startsWith('personal:') && !previewVoiceId.value)
      voiceCatalogWarning.value = '此前选择的个人音色当前不可用，请核对授权或重新选择音色。';
    if (!previewText.value) resetPreviewText();
  } catch {
    if (previewDisposed || current !== catalogGeneration) return;
    voiceCatalog.value = [];
    previewVoiceId.value = props.detail.voices.find((v) => v.id === voiceId.value)?.id || '';
    voiceCatalogWarning.value = '音色目录暂时不可用，可使用平台预置音色继续试听';
  } finally {
    if (!previewDisposed && current === catalogGeneration) voiceCatalogLoading.value = false;
  }
}

async function runVoicePreview() {
  if (!previewVoiceId.value || previewBusy.value || previewConfirming.value) return;
  const selectedCourse = courseId.value;
  const request = ++previewRequest;
  previewBusy.value = true;
  invalidatePreview();
  try {
    if (dirty.value && !(await save(true))) return;
    if (previewDisposed || request !== previewRequest || selectedCourse !== courseId.value) return;
    const generation = previewGeneration;
    previewNeedsConfirmation.value = true;
    const result = await previewCourseVoice(selectedCourse, previewLanguage.value, previewVoiceId.value, previewText.value);
    if (previewDisposed || request !== previewRequest || generation !== previewGeneration || selectedCourse !== courseId.value) return;
    previewText.value = result.text;
    voicePreview.value = result;
    ElMessage.success('试听已生成，请播放确认');
  } catch {
    /* 请求层已提示 */
  } finally {
    if (!previewDisposed && request === previewRequest) previewBusy.value = false;
  }
}

async function confirmPreview() {
  if (!voicePreview.value || !previewAccepted.value || previewBusy.value || previewConfirming.value) return;
  const selectedCourse = courseId.value;
  const generation = previewGeneration;
  previewConfirming.value = true;
  try {
    await confirmCourseVoice(selectedCourse, voicePreview.value);
    if (previewDisposed || generation !== previewGeneration || selectedCourse !== courseId.value) return;
    await props.reload();
    previewNeedsConfirmation.value = false;
    invalidatePreview();
    ElMessage.success('音色已确认，发布时才会开始全量合成');
  } catch {
    /* 请求层已提示 */
  } finally {
    if (!previewDisposed && selectedCourse === courseId.value) previewConfirming.value = false;
  }
}

const avatarSrc = (id: string) => (broken.has(id) ? avatarFallback : publicMediaUrl(id));

const langStats = computed(() =>
  COURSE_LANGS.map((lang) => {
    const items = props.detail.media.filter((m) => m.kind === 'audio' && m.lang === lang);
    return { lang, count: items.length, ms: items.reduce((sum, m) => sum + m.durationMs, 0) };
  })
);
const hasMedia = computed(() => langStats.value.some((s) => s.count > 0));

const publicHref = computed(() => router.resolve(`/p/course/${courseId.value}`).href);
const verifyHref = computed(() => (props.detail.course.ledgerEntryId ? router.resolve(`/p/verify/${props.detail.course.ledgerEntryId}`).href : ''));

async function copyLink() {
  try {
    await navigator.clipboard.writeText(new URL(publicHref.value, window.location.origin).href);
    ElMessage.success('课程页链接已复制');
  } catch {
    ElMessage.warning('浏览器不允许自动复制，请手动复制地址栏链接');
  }
}

function cancelEdit() {
  draft.value = clone(props.detail.lessons.zh);
  avatarId.value = effectiveAvatarOf(props.detail);
  voiceId.value = effectiveVoiceOf(props.detail);
  editing.value = false;
}

async function save(silent = false): Promise<boolean> {
  saving.value = true;
  try {
    const lessons = draft.value.map(({ seq, title, script, keyPoints, quiz }) => clone({ seq, title, script, keyPoints, quiz }));
    await updateCourseLessons(courseId.value, { lessons, avatarMediaId: avatarId.value || undefined, voiceId: voiceId.value || undefined });
    await props.reload();
    if (!silent) ElMessage.success('修改已保存');
    return true;
  } catch {
    return false;
  } finally {
    saving.value = false;
  }
}

async function openPublish() {
  if (props.detail.publishBlocked) return;
  if (!voiceConfirmed.value) {
    ElMessage.warning('请先完成试听并确认音色');
    return;
  }
  if (dirty.value && !(await save(true))) return;
  if (!voiceConfirmed.value) {
    ElMessage.warning('修改已保存，请重新试听并确认音色');
    return;
  }
  if (props.detail.publishBlocked) {
    ElMessage.warning('保存后检测到阻断级合规问题，暂不能发布');
    return;
  }
  confirmFlagged.value = false;
  publishOpen.value = true;
}

async function doPublish() {
  if (props.detail.course.flagged && !confirmFlagged.value) return;
  publishing.value = true;
  try {
    await publishCourse(courseId.value, props.detail.course.flagged && confirmFlagged.value);
    publishOpen.value = false;
    ElMessage.success('已开始发布：正在生成英日版本与三语语音');
    await props.reload();
  } catch {
    /* 请求层已提示 */
  } finally {
    publishing.value = false;
  }
}

async function toggleTamper() {
  tampering.value = true;
  try {
    const result = await tamperDemo(courseId.value, !tampered.value);
    tampered.value = result;
    ElMessage({ type: result ? 'warning' : 'success', message: result ? '已模拟篡改：核验页将提示内容与存证不一致' : '已恢复原文：核验页重新通过' });
    await props.reload();
  } catch {
    /* 请求层已提示 */
  } finally {
    tampering.value = false;
  }
}

async function makePresets() {
  avatarBusy.value = true;
  try {
    const list = await generateAvatarPresets();
    ElMessage.success(`已生成 ${list.length} 个讲师形象`);
    await props.reload();
  } catch {
    /* 请求层已提示 */
  } finally {
    avatarBusy.value = false;
  }
}

async function takeOffline() {
  try {
    await ElMessageBox.confirm('下架后公开页暂时不可访问，但存证、订单和结算会保留。', '确认下架课程', { type: 'warning' });
    lifecycleBusy.value = true;
    await offlineCourse(courseId.value);
    ElMessage.success('课程已下架');
    await props.reload();
  } catch {
    /* 用户取消或请求层已提示 */
  } finally {
    lifecycleBusy.value = false;
  }
}

async function putOnline() {
  lifecycleBusy.value = true;
  try {
    await onlineCourse(courseId.value);
    ElMessage.success('课程已重新上架');
    await props.reload();
  } catch {
    /* 请求层已提示 */
  } finally {
    lifecycleBusy.value = false;
  }
}

async function removeCourse() {
  try {
    await ElMessageBox.confirm('删除后课程、课节和媒体会清理，存证链条目保留；有订单的课程不能删除。', '确认删除课程', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    });
    lifecycleBusy.value = true;
    await deleteCourse(courseId.value);
    ElMessage.success('课程已删除');
    await props.reload();
    router.push('/course');
  } catch {
    /* 用户取消或请求层已提示 */
  } finally {
    lifecycleBusy.value = false;
  }
}

onMounted(() => {
  resetPreviewText();
  void loadVoiceCatalog();
});
onBeforeUnmount(() => {
  previewDisposed = true;
  previewGeneration++;
  previewRequest++;
  catalogGeneration++;
});

function jumpCompliance() {
  document.querySelector('[data-testid="compliance-panel"]')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
}

async function locate(no: string) {
  sourceOpen.value = true;
  await nextTick();
  const el = document.getElementById(`kgf-src-${no}`);
  if (!el) return;
  el.scrollIntoView({ behavior: 'smooth', block: 'center' });
  flashNo.value = no;
  setTimeout(() => {
    if (flashNo.value === no) flashNo.value = '';
  }, 1800);
}

onBeforeRouteLeave(async () => {
  if (!canEdit.value || !dirty.value) return true;
  try {
    await ElMessageBox.confirm('有未保存的修改，离开后将丢失。', '离开此页？', {
      confirmButtonText: '离开',
      cancelButtonText: '留下',
      type: 'warning'
    });
    return true;
  } catch {
    return false;
  }
});
</script>

<style scoped>
.kgf-cr {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

/* ---------- 通用 ---------- */
.kgf-cr__grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 380px;
  gap: 20px;
  align-items: stretch;
}

.kgf-cr__main,
.kgf-cr__aside {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.kgf-cr__card {
  padding: 20px 22px 22px;
}

.kgf-cr__h3 {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 10px;
  margin: 0 0 16px;
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--kgf-text);
}

.kgf-cr__h3--inline {
  display: inline-flex;
  align-items: center;
  margin: 0;
}

.kgf-cr__count {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: var(--kgf-fs-xs);
  font-weight: 400;
  letter-spacing: 0;
  color: var(--kgf-text-muted);
}

.kgf-cr__count.is-over {
  color: #fcd34d;
}

.kgf-cr__anchors {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.kgf-cr__empty {
  margin: 0;
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
}

.kgf-cr__preview-hint {
  margin: -6px 0 14px;
  color: var(--kgf-text-muted);
  font-size: var(--kgf-fs-sm);
  line-height: 1.6;
}

.kgf-cr__preview-row {
  display: grid;
  grid-template-columns: 120px minmax(0, 1fr);
  gap: 8px;
  margin-bottom: 10px;
}

.kgf-cr__preview-actions,
.kgf-cr__preview-confirm {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 12px;
}

.kgf-cr__preview-actions audio {
  max-width: 100%;
  height: 34px;
}

.kgf-cr__preview-warning {
  margin: 8px 0 0;
  color: #fcd34d;
  font-size: var(--kgf-fs-xs);
}

.kgf-cr__preview-ok {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 12px 0 0;
  color: #86efac;
  font-size: var(--kgf-fs-sm);
}

/* ---------- 按钮（链接型） ---------- */
.kgf-cr__btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 40px;
  padding: 0 16px;
  border: 1px solid var(--kgf-border-strong);
  border-radius: var(--kgf-radius-md);
  background: var(--kgf-surface);
  color: var(--kgf-text) !important;
  font: inherit;
  font-size: var(--kgf-fs-md);
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
  transition:
    border-color var(--kgf-dur) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-cr__btn:hover {
  border-color: var(--kgf-border-glow);
  background: var(--kgf-surface-strong);
}

.kgf-cr__btn:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-cr__btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.kgf-cr__btn--grad {
  border: 0;
  color: var(--kgf-text-on-accent) !important;
  font-weight: 600;
  background-image: var(--kgf-grad);
  background-size: 140% 100%;
  background-position: 0 50%;
  box-shadow: 0 10px 26px -12px rgba(34, 211, 238, 0.65);
  transition:
    background-position var(--kgf-dur-slow) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-cr__btn--grad:hover {
  background-color: transparent;
  background-position: 100% 50%;
  box-shadow: 0 12px 30px -10px rgba(139, 92, 246, 0.7);
}

.kgf-cr__btn--ghost {
  border-color: transparent;
  background: transparent;
  color: var(--kgf-text-secondary) !important;
}

.kgf-cr__btn--danger {
  border-color: rgba(251, 113, 133, 0.4);
  background: rgba(251, 113, 133, 0.1);
  color: #fda4af !important;
}

.kgf-cr__btn--danger:hover {
  border-color: rgba(251, 113, 133, 0.75);
  background: rgba(251, 113, 133, 0.18);
}

/* ---------- 语音自检未通过提示 ---------- */
.kgf-cr__alert {
  display: flex;
  gap: 14px;
  padding: 16px 18px;
  border-radius: var(--kgf-radius-lg);
  border: 1px solid rgba(251, 113, 133, 0.45);
  background: rgba(251, 113, 133, 0.08);
  color: #fda4af;
}

.kgf-cr__alert strong {
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
}

.kgf-cr__alert p {
  margin: 6px 0 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.7;
  color: var(--kgf-text-secondary);
}

/* ---------- 已发布面板 ---------- */
.kgf-cr__pub {
  padding: 22px 24px;
  border-radius: var(--kgf-radius-xl);
}

.kgf-cr__pub-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 18px;
}

.kgf-cr__pub-head {
  display: flex;
  align-items: center;
  gap: 14px;
}

.kgf-cr__pub-badge {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  border-radius: 12px;
  color: #6ee7b7;
  background: rgba(52, 211, 153, 0.12);
  border: 1px solid rgba(52, 211, 153, 0.4);
  box-shadow: 0 8px 22px -8px rgba(52, 211, 153, 0.5);
}

.kgf-cr__pub-title {
  margin: 0;
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
}

.kgf-cr__pub-meta {
  margin: 4px 0 0;
  font-size: var(--kgf-fs-sm);
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text-muted);
}

.kgf-cr__pub-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.kgf-cr__langs {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin: 20px 0 0;
  padding: 0;
  list-style: none;
}

.kgf-cr__lang {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 14px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid var(--kgf-border);
  background: rgba(255, 255, 255, 0.025);
}

.kgf-cr__lang-name {
  font-size: var(--kgf-fs-sm);
  font-weight: 600;
  color: var(--kgf-text);
}

.kgf-cr__lang-val {
  font-size: var(--kgf-fs-xs);
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text-muted);
}

.kgf-cr__tamper {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 14px;
  margin-top: 18px;
  padding: 14px 16px;
  border-radius: var(--kgf-radius-md);
  border: 1px dashed rgba(148, 163, 184, 0.3);
  background: rgba(255, 255, 255, 0.02);
}

.kgf-cr__tamper.is-on {
  border-style: solid;
  border-color: rgba(251, 113, 133, 0.42);
  background: rgba(251, 113, 133, 0.07);
}

.kgf-cr__tamper-text {
  flex: 1;
  min-width: 240px;
}

.kgf-cr__tamper-text strong {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: var(--kgf-fs-md);
  color: var(--kgf-text);
}

.kgf-cr__tamper-text p {
  margin: 6px 0 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.65;
  color: var(--kgf-text-muted);
}

.kgf-cr__tamper.is-on .kgf-cr__tamper-text strong {
  color: #fda4af;
}

/* ---------- 课节 ---------- */
.kgf-cr__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 20px;
}

.kgf-cr__tabs {
  display: inline-flex;
  padding: 3px;
  border: 1px solid var(--kgf-border);
  border-radius: var(--kgf-radius-pill);
  background: var(--kgf-surface);
}

.kgf-cr__tab {
  height: 30px;
  padding: 0 16px;
  border: 0;
  border-radius: var(--kgf-radius-pill);
  background: transparent;
  color: var(--kgf-text-muted);
  font: inherit;
  font-size: var(--kgf-fs-sm);
  cursor: pointer;
  transition:
    color var(--kgf-dur-fast) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-cr__tab:hover {
  color: var(--kgf-text);
}

.kgf-cr__tab.is-active {
  color: var(--kgf-text);
  background: linear-gradient(120deg, rgba(34, 211, 238, 0.22), rgba(139, 92, 246, 0.22));
  box-shadow: 0 0 16px -6px rgba(34, 211, 238, 0.6);
}

.kgf-cr__tab:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-cr__edit {
  display: flex;
  gap: 8px;
}

.kgf-cr__edit :deep(.el-button span) {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.kgf-cr__lesson {
  animation: kgf-cr-fade var(--kgf-dur-slow) var(--kgf-ease) both;
}

.kgf-cr__lesson-title {
  margin: 0;
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
  line-height: 1.4;
  color: var(--kgf-text);
}

.kgf-cr__sec {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin: 26px 0 12px;
  font-size: var(--kgf-fs-sm);
  font-weight: 600;
  letter-spacing: 0.14em;
  color: var(--kgf-text-secondary);
}

.kgf-cr__sec::after {
  content: '';
  flex: 1;
  height: 1px;
  background: linear-gradient(90deg, var(--kgf-border), transparent);
  order: 3;
}

.kgf-cr__sec .kgf-cr__count {
  order: 2;
  letter-spacing: 0;
}

.kgf-cr__script {
  margin: 0;
  font-size: 15px;
  line-height: 1.95;
  color: var(--kgf-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
}

.kgf-cr__kps {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-cr__kp {
  display: flex;
  gap: 12px;
}

.kgf-cr__kp-no {
  display: grid;
  place-items: center;
  flex: 0 0 24px;
  height: 24px;
  margin-top: 1px;
  border-radius: 8px;
  background: var(--kgf-grad-soft);
  border: 1px solid rgba(103, 232, 249, 0.22);
  color: var(--kgf-cyan-soft);
  font-size: var(--kgf-fs-xs);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.kgf-cr__kp-body {
  flex: 1;
  min-width: 0;
}

.kgf-cr__kp-text {
  margin: 0;
  font-size: var(--kgf-fs-md);
  line-height: 1.75;
  color: var(--kgf-text);
}

.kgf-cr__quiz {
  margin-top: 14px;
  padding: 14px 16px 14px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid var(--kgf-border);
  background: rgba(255, 255, 255, 0.022);
}

.kgf-cr__q-head {
  display: flex;
  gap: 12px;
}

.kgf-cr__q-no {
  flex: 0 0 auto;
  font-size: var(--kgf-fs-sm);
  font-weight: 700;
  letter-spacing: 0.06em;
  color: var(--kgf-violet-soft);
}

.kgf-cr__q-text {
  flex: 1;
  margin: 0;
  font-size: var(--kgf-fs-md);
  line-height: 1.7;
  font-weight: 500;
  color: var(--kgf-text);
}

.kgf-cr__q-head :deep(.el-textarea) {
  flex: 1;
}

.kgf-cr__opts {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  margin: 12px 0 0;
  padding: 0;
  list-style: none;
}

.kgf-cr__opt {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 38px;
  padding: 6px 12px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid var(--kgf-border);
  background: rgba(255, 255, 255, 0.02);
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-secondary);
}

.kgf-cr__opt.is-correct {
  border-color: rgba(52, 211, 153, 0.45);
  background: rgba(52, 211, 153, 0.08);
  color: var(--kgf-text);
}

.kgf-cr__opt-letter {
  display: grid;
  place-items: center;
  flex: 0 0 22px;
  height: 22px;
  border-radius: 7px;
  background: rgba(148, 163, 184, 0.14);
  font-size: var(--kgf-fs-xs);
  font-weight: 700;
  color: var(--kgf-text-secondary);
}

.kgf-cr__opt.is-correct .kgf-cr__opt-letter {
  background: rgba(52, 211, 153, 0.22);
  color: #6ee7b7;
}

.kgf-cr__opt-text {
  flex: 1;
  line-height: 1.6;
}

.kgf-cr__opt-ok {
  color: #6ee7b7;
}

.kgf-cr__opt :deep(.el-input) {
  flex: 1;
}

.kgf-cr__q-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.kgf-cr__q-foot .kgf-cr__anchors {
  margin-top: 10px;
}

.kgf-cr__ans {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 10px;
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
}

/* ---------- 知识卡片 ---------- */
.kgf-cr__cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 12px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-cr__kcard {
  padding: 14px 16px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid var(--kgf-border);
  background: linear-gradient(180deg, rgba(139, 92, 246, 0.07), rgba(34, 211, 238, 0.03));
}

.kgf-cr__kcard-title {
  margin: 0;
  font-size: var(--kgf-fs-md);
  font-weight: 600;
  color: var(--kgf-text);
}

.kgf-cr__kcard-body {
  margin: 6px 0 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.7;
  color: var(--kgf-text-secondary);
}

/* ---------- 原文 ---------- */
.kgf-cr__src-toggle {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding: 0;
  border: 0;
  background: none;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.kgf-cr__src-toggle:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
  border-radius: var(--kgf-radius-sm);
}

.kgf-cr__src-toggle .kgf-cr__h3 {
  gap: 8px;
}

.kgf-cr__chev {
  flex-shrink: 0;
  color: var(--kgf-text-muted);
  transition: transform var(--kgf-dur) var(--kgf-ease);
}

.kgf-cr__chev.is-open {
  transform: rotate(180deg);
}

.kgf-cr__src {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin: 16px 0 0;
  padding: 0;
  list-style: none;
}

.kgf-cr__para {
  display: flex;
  gap: 12px;
  padding: 10px 12px;
  border-radius: var(--kgf-radius-md);
  transition: background-color 400ms var(--kgf-ease);
}

.kgf-cr__para p {
  margin: 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.8;
  color: var(--kgf-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
}

.kgf-cr__para.is-flash {
  background: rgba(34, 211, 238, 0.14);
  box-shadow: inset 0 0 0 1px rgba(103, 232, 249, 0.4);
}

.kgf-cr__para-no {
  flex: 0 0 34px;
  font-size: var(--kgf-fs-xs);
  font-weight: 700;
  line-height: 1.8;
  font-variant-numeric: tabular-nums;
  color: var(--kgf-cyan-soft);
}

/* ---------- 评测 ---------- */
.kgf-cr__rings {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  padding: 6px 0 2px;
}

.kgf-cr__notes {
  margin: 14px 0 0;
  padding: 10px 14px 10px 28px;
  border-radius: var(--kgf-radius-md);
  background: rgba(255, 255, 255, 0.03);
  font-size: var(--kgf-fs-xs);
  line-height: 1.7;
  color: var(--kgf-text-muted);
}

.kgf-cr__flagnote {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin: 14px 0 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.6;
  color: #fcd34d;
}

.kgf-cr__flagnote :deep(.kgf-icon) {
  margin-top: 2px;
}

/* ---------- 合规 ---------- */
.kgf-cr__n {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 8px;
  border-radius: var(--kgf-radius-pill);
  font-size: var(--kgf-fs-xs);
  font-weight: 600;
  line-height: 1;
}

.kgf-cr__n--block {
  background: rgba(251, 113, 133, 0.14);
  color: #fda4af;
}

.kgf-cr__n--warn {
  background: rgba(251, 191, 36, 0.14);
  color: #fcd34d;
}

.kgf-cr__ok {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0;
  font-size: var(--kgf-fs-sm);
  color: #6ee7b7;
}

.kgf-cr__issues {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-cr__issue {
  padding: 12px 14px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid rgba(251, 191, 36, 0.3);
  border-left-width: 3px;
  background: rgba(251, 191, 36, 0.06);
}

.kgf-cr__issue.is-block {
  border-color: rgba(251, 113, 133, 0.38);
  background: rgba(251, 113, 133, 0.07);
}

.kgf-cr__issue-top {
  display: flex;
  align-items: center;
  gap: 8px;
}

.kgf-cr__lv {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 8px;
  border-radius: var(--kgf-radius-pill);
  background: rgba(251, 191, 36, 0.18);
  color: #fcd34d;
  font-size: var(--kgf-fs-xs);
  font-weight: 700;
  line-height: 1;
}

.kgf-cr__issue.is-block .kgf-cr__lv {
  background: rgba(251, 113, 133, 0.2);
  color: #fda4af;
}

.kgf-cr__src-tag {
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-cr__excerpt {
  display: block;
  margin-top: 8px;
  font-size: var(--kgf-fs-sm);
  line-height: 1.7;
  color: var(--kgf-text);
  quotes: '「' '」';
}

.kgf-cr__reason {
  margin: 4px 0 0;
  font-size: var(--kgf-fs-xs);
  line-height: 1.65;
  color: var(--kgf-text-muted);
}

/* ---------- 讲师形象 ---------- */
.kgf-cr__avatars {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

.kgf-cr__avatar {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  padding: 0;
  border: 0;
  background: none;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.kgf-cr__avatar:disabled {
  cursor: default;
}

.kgf-cr__avatar-img {
  position: relative;
  display: block;
  aspect-ratio: 3 / 4;
  border-radius: var(--kgf-radius-lg);
  overflow: hidden;
  background: #10172b;
  border: 1px solid var(--kgf-border);
  transition:
    border-color var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-cr__avatar-img img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.kgf-cr__avatar:not(:disabled):hover .kgf-cr__avatar-img {
  border-color: rgba(103, 232, 249, 0.5);
}

.kgf-cr__avatar:focus-visible .kgf-cr__avatar-img {
  box-shadow: var(--kgf-focus-ring);
}

.kgf-cr__avatar.is-on .kgf-cr__avatar-img {
  border-color: var(--kgf-cyan);
  box-shadow:
    0 0 0 2px rgba(34, 211, 238, 0.35),
    0 10px 28px -10px rgba(34, 211, 238, 0.6);
}

.kgf-cr__avatar-ok {
  position: absolute;
  top: 5px;
  right: 5px;
  display: grid;
  place-items: center;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--kgf-grad);
  color: var(--kgf-text-on-accent);
}

.kgf-cr__avatar-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-secondary);
}

.kgf-cr__avatar.is-on .kgf-cr__avatar-label {
  color: var(--kgf-cyan-soft);
}

.kgf-cr__voices {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.kgf-cr__voice {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 10px 12px;
  border: 1px solid var(--kgf-border, rgba(255, 255, 255, 0.12));
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.03);
  color: inherit;
  text-align: left;
  cursor: pointer;
}

.kgf-cr__voice.is-on {
  border-color: var(--el-color-primary);
  background: rgba(64, 158, 255, 0.12);
}

.kgf-cr__voice:disabled {
  cursor: default;
  opacity: 0.72;
}

.kgf-cr__voice-icon {
  display: inline-flex;
  color: var(--el-color-primary);
}

.kgf-cr__voice-label {
  flex: 1;
}

.kgf-cr__lifecycle {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.kgf-cr__lifecycle-hint {
  margin: 10px 0 0;
  color: var(--kgf-text-muted);
  font-size: var(--kgf-fs-xs);
  line-height: 1.6;
}

.kgf-cr__noavatar {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 12px;
}

/* ---------- 发布 ---------- */
.kgf-cr__act {
  background: linear-gradient(180deg, rgba(23, 33, 66, 0.96), rgba(16, 23, 43, 0.97));
  border-radius: var(--kgf-radius-lg);
}

.kgf-cr__act-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 12px;
}

.kgf-cr__act-k {
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
}

.kgf-cr__act-v {
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text);
}

.kgf-cr__act-v small {
  margin-left: 8px;
  font-size: var(--kgf-fs-xs);
  font-weight: 400;
  color: var(--kgf-text-muted);
}

.kgf-cr__dirty {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0 0 10px;
  font-size: var(--kgf-fs-xs);
  color: #fcd34d;
}

.kgf-cr__dirty i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #fbbf24;
  box-shadow: 0 0 8px rgba(251, 191, 36, 0.9);
}

.el-button.kgf-cr__publish {
  width: 100%;
  height: 46px;
  border-radius: var(--kgf-radius-md);
  font-size: var(--kgf-fs-lg);
}

.el-button.kgf-cr__publish.is-disabled {
  opacity: 0.45;
  box-shadow: none;
}

.kgf-cr__publish :deep(span) {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.kgf-cr__why {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin: 12px 0 0;
  font-size: var(--kgf-fs-xs);
  line-height: 1.7;
  color: var(--kgf-text-muted);
}

.kgf-cr__why :deep(.kgf-icon) {
  margin-top: 2px;
}

.kgf-cr__why.is-block {
  color: #fda4af;
}

.kgf-cr__jump {
  margin-left: 8px;
  padding: 0;
  border: 0;
  background: none;
  color: var(--kgf-cyan-soft);
  font: inherit;
  text-decoration: underline;
  cursor: pointer;
}

.kgf-cr__why.is-warn {
  color: #fcd34d;
}

/* ---------- 对话框 ---------- */
.kgf-cr__dlg-lead {
  margin: 0 0 14px;
  font-size: var(--kgf-fs-md);
  color: var(--kgf-text-secondary);
}

.kgf-cr__dlg-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-cr__dlg-list li {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: var(--kgf-fs-md);
  color: var(--kgf-text);
}

.kgf-cr__dlg-list :deep(.kgf-icon) {
  color: var(--kgf-cyan-soft);
}

.kgf-cr__confirm {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  margin-top: 18px;
  padding: 12px 14px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid rgba(251, 191, 36, 0.34);
  background: rgba(251, 191, 36, 0.08);
  font-size: var(--kgf-fs-sm);
  line-height: 1.7;
  color: var(--kgf-text);
  cursor: pointer;
}

@keyframes kgf-cr-fade {
  from {
    opacity: 0;
    transform: translateY(4px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@media (max-width: 1099px) {
  .kgf-cr__grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 760px) {
  .kgf-cr__opts {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 640px) {
  .kgf-cr__card {
    padding: 16px 16px 18px;
  }

  .kgf-cr__langs {
    grid-template-columns: minmax(0, 1fr);
  }

  .kgf-cr__pub {
    padding: 18px 16px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-cr__lesson {
    animation: none;
  }
}
</style>
