/** 数字人课程公开页的界面文案（中 / 英 / 日）。课程内容本身由接口按 lang 返回。 */
export type PubLang = 'zh' | 'en' | 'ja';

export interface PubText {
  htmlLang: string;
  lessonN: (n: number) => string;
  lessonCount: (n: number) => string;
  totalTime: string;
  play: string;
  pause: string;
  replay: string;
  prev: string;
  next: string;
  seek: string;
  tapToPlay: string;
  transcript: string;
  noSubtitle: string;
  price: string;
  buy: string;
  aiBadge: string;
  ledgerTitle: string;
  ledgerNo: (id: string) => string;
  ledgerHint: string;
  verify: string;
  buyTitle: string;
  buyLead: string;
  buySteps: string[];
  buyNote: string;
  buyOk: string;
  loading: string;
  notFound: string;
  notFoundHint: string;
  backHome: string;
  retry: string;
  audioMissing: string;
  audioError: string;
  finished: string;
  switchLang: string;
  langName: Record<PubLang, string>;
}

export const PUB_TEXT: Record<PubLang, PubText> = {
  zh: {
    htmlLang: 'zh-CN',
    lessonN: (n) => `第 ${n} 课`,
    lessonCount: (n) => `${n} 节微课`,
    totalTime: '总时长',
    play: '播放',
    pause: '暂停',
    replay: '重新播放',
    prev: '上一节',
    next: '下一节',
    seek: '播放进度',
    tapToPlay: '点击播放，开始听讲',
    transcript: '讲稿字幕',
    noSubtitle: '本节暂无字幕',
    price: '课程价格',
    buy: '购买（演示）',
    aiBadge: 'AI 生成内容 · 虚拟形象',
    ledgerTitle: '版权存证',
    ledgerNo: (id) => `存证编号 #${id}`,
    ledgerHint: '内容哈希与签名已写入存证链，任何改动都会让核验失败',
    verify: '核验存证',
    buyTitle: '购买（演示）',
    buyLead: '当前为演示环境，不会产生真实扣款。接入下单后，这个按钮将完成：',
    buySteps: ['下单并完成支付', '签发课程授权，并写入版权存证', '订单金额按约定自动分账'],
    buyNote: '演示数据，仅用于展示购买入口。',
    buyOk: '知道了',
    loading: '正在加载课程…',
    notFound: '课程不存在或尚未发布',
    notFoundHint: '链接可能已失效，或课程仍在审核发布中。',
    backHome: '回到首页',
    retry: '重新加载',
    audioMissing: '本节暂无语音',
    audioError: '语音加载失败，请稍后重试',
    finished: '全部课节已学完',
    switchLang: '语言',
    langName: { zh: '中文', en: 'English', ja: '日本語' }
  },
  en: {
    htmlLang: 'en',
    lessonN: (n) => `Lesson ${n}`,
    lessonCount: (n) => `${n} micro-lessons`,
    totalTime: 'Total',
    play: 'Play',
    pause: 'Pause',
    replay: 'Replay',
    prev: 'Previous lesson',
    next: 'Next lesson',
    seek: 'Playback position',
    tapToPlay: 'Tap to play and start learning',
    transcript: 'Transcript',
    noSubtitle: 'No subtitles for this lesson',
    price: 'Price',
    buy: 'Buy (demo)',
    aiBadge: 'AI-generated content · Virtual avatar',
    ledgerTitle: 'Copyright ledger',
    ledgerNo: (id) => `Entry #${id}`,
    ledgerHint: 'The content hash and signature are on the ledger; any change makes verification fail',
    verify: 'Verify entry',
    buyTitle: 'Buy (demo)',
    buyLead: 'This is a demo environment and no real payment is made. Once ordering is connected, this button will:',
    buySteps: ['Place the order and take payment', 'Issue the course licence and record it on the copyright ledger', 'Split the order revenue automatically as agreed'],
    buyNote: 'Demo only, shown to illustrate the purchase entry.',
    buyOk: 'Got it',
    loading: 'Loading course…',
    notFound: 'Course not found or not yet published',
    notFoundHint: 'The link may have expired, or the course is still being published.',
    backHome: 'Back to home',
    retry: 'Reload',
    audioMissing: 'No audio for this lesson',
    audioError: 'Audio failed to load, please try again',
    finished: 'All lessons completed',
    switchLang: 'Language',
    langName: { zh: '中文', en: 'English', ja: '日本語' }
  },
  ja: {
    htmlLang: 'ja',
    lessonN: (n) => `第${n}課`,
    lessonCount: (n) => `${n}本のマイクロレッスン`,
    totalTime: '合計',
    play: '再生',
    pause: '一時停止',
    replay: 'もう一度再生',
    prev: '前のレッスン',
    next: '次のレッスン',
    seek: '再生位置',
    tapToPlay: 'タップして再生し、受講を始めましょう',
    transcript: '字幕・講義テキスト',
    noSubtitle: 'このレッスンには字幕がありません',
    price: '価格',
    buy: '購入（デモ）',
    aiBadge: 'AI生成コンテンツ・バーチャルアバター',
    ledgerTitle: '著作権の存証',
    ledgerNo: (id) => `存証番号 #${id}`,
    ledgerHint: '内容のハッシュと署名を存証チェーンに記録しており、改変すると検証に失敗します',
    verify: '存証を検証',
    buyTitle: '購入（デモ）',
    buyLead: 'これはデモ環境であり、実際の決済は行われません。注文機能の接続後、このボタンで次の処理を行います。',
    buySteps: ['注文と支払いの完了', 'コース利用許諾の発行と著作権の存証への記録', '注文金額の取り決めどおりの自動分配'],
    buyNote: 'デモ用データです。購入の入口を示すためのものです。',
    buyOk: '了解しました',
    loading: 'コースを読み込み中…',
    notFound: 'コースが存在しないか、まだ公開されていません',
    notFoundHint: 'リンクの有効期限が切れたか、コースが公開処理中の可能性があります。',
    backHome: 'ホームへ戻る',
    retry: '再読み込み',
    audioMissing: 'このレッスンには音声がありません',
    audioError: '音声を読み込めませんでした。しばらくしてからお試しください',
    finished: 'すべてのレッスンを修了しました',
    switchLang: '言語',
    langName: { zh: '中文', en: 'English', ja: '日本語' }
  }
};

export const parsePubLang = (v: unknown): PubLang => {
  const s = String(Array.isArray(v) ? v[0] : (v ?? '')).toLowerCase();
  return s === 'en' || s === 'ja' || s === 'zh' ? s : 'zh';
};
