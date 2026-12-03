-- 课工坊 M2：课程、课节、媒体、存证表，课程菜单与权限，提示词模板种子（重复执行结果相同）
-- 排序规则与 kgf_001 及库默认值一致（utf8mb4_general_ci），避免与 sys_* 表关联时出现排序规则冲突。
-- 回滚：DROP TABLE kgf_source_doc, kgf_course, kgf_lesson, kgf_media, kgf_ledger_entry;
--       DELETE FROM sys_menu WHERE menu_id BETWEEN 12000 AND 12009;
--       DELETE FROM kgf_prompt_template WHERE id BETWEEN 2026100301 AND 2026100305;

CREATE TABLE IF NOT EXISTS kgf_source_doc (
  id           BIGINT       NOT NULL COMMENT '主键',
  tenant_id    VARCHAR(20)  NOT NULL DEFAULT '000000' COMMENT '租户编号',
  title        VARCHAR(200) NOT NULL COMMENT '资料标题',
  file_name    VARCHAR(255) NULL COMMENT '上传文件名（粘贴文本时为空）',
  full_text    MEDIUMTEXT   NOT NULL COMMENT '规整后的全文（段与段之间一个空行）',
  para_count   INT          NOT NULL DEFAULT 0 COMMENT '段数（编号 P1…Pn）',
  sha256       CHAR(64)     NOT NULL COMMENT '全文 SHA-256',
  create_dept  BIGINT       NULL,
  create_by    BIGINT       NULL,
  create_time  DATETIME     NULL,
  update_by    BIGINT       NULL,
  update_time  DATETIME     NULL,
  PRIMARY KEY (id),
  KEY idx_source_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-资料原文';

CREATE TABLE IF NOT EXISTS kgf_course (
  id               BIGINT        NOT NULL COMMENT '主键',
  tenant_id        VARCHAR(20)   NOT NULL DEFAULT '000000' COMMENT '租户编号',
  source_doc_id    BIGINT        NULL COMMENT '资料原文',
  title            VARCHAR(200)  NOT NULL COMMENT '课程标题（中文）',
  summary          VARCHAR(500)  NULL COMMENT '课程简介（中文）',
  status           VARCHAR(20)   NOT NULL DEFAULT 'generating' COMMENT 'generating / review / publishing / published / failed',
  step             VARCHAR(40)   NULL COMMENT '当前步骤',
  error_msg        VARCHAR(1000) NULL COMMENT '失败原因',
  price_fen        INT           NOT NULL DEFAULT 9900 COMMENT '售价（分）',
  avatar_media_id  BIGINT        NULL COMMENT '讲师形象（kgf_media，kind=avatar）',
  cards_json       JSON          NULL COMMENT '知识卡片 [{title,body,anchors}]',
  eval_json        JSON          NULL COMMENT '评测结果',
  compliance_json  JSON          NULL COMMENT '合规结果',
  flagged          CHAR(1)       NOT NULL DEFAULT '0' COMMENT '1 发布前须人工确认',
  version          INT           NOT NULL DEFAULT 0 COMMENT '发布版本',
  reviewed_by      VARCHAR(64)   NULL COMMENT '确认人',
  reviewed_at      DATETIME      NULL COMMENT '确认时间',
  published_at     DATETIME      NULL COMMENT '发布时间',
  ledger_entry_id  BIGINT        NULL COMMENT '最近一次发布的存证条目',
  ext_json         JSON          NULL COMMENT '扩展（相对规格新增）：i18n 为英日课程标题与简介，tamper 为篡改演示保存的原字',
  create_dept      BIGINT        NULL,
  create_by        BIGINT        NULL,
  create_time      DATETIME      NULL,
  update_by        BIGINT        NULL,
  update_time      DATETIME      NULL,
  PRIMARY KEY (id),
  KEY idx_course_tenant_status (tenant_id, status),
  KEY idx_course_status_published (status, published_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-课程';

CREATE TABLE IF NOT EXISTS kgf_lesson (
  id               BIGINT       NOT NULL COMMENT '主键',
  tenant_id        VARCHAR(20)  NOT NULL DEFAULT '000000' COMMENT '租户编号',
  course_id        BIGINT       NOT NULL COMMENT '课程',
  lang             VARCHAR(8)   NOT NULL COMMENT 'zh / en / ja',
  seq              INT          NOT NULL COMMENT '课节序号',
  title            VARCHAR(200) NOT NULL COMMENT '课节标题',
  script           TEXT         NULL COMMENT '讲稿',
  key_points_json  JSON         NULL COMMENT '知识点 [{text,anchors}]',
  quiz_json        JSON         NULL COMMENT '测验 [{question,options,answer,anchors}]',
  create_dept      BIGINT       NULL,
  create_by        BIGINT       NULL,
  create_time      DATETIME     NULL,
  update_by        BIGINT       NULL,
  update_time      DATETIME     NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_lesson_course_lang_seq (course_id, lang, seq)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-课节（按语言一套）';

CREATE TABLE IF NOT EXISTS kgf_media (
  id             BIGINT       NOT NULL COMMENT '主键',
  tenant_id      VARCHAR(20)  NOT NULL DEFAULT '000000' COMMENT '租户编号',
  course_id      BIGINT       NOT NULL DEFAULT 0 COMMENT '课程；预设形象为 0',
  lesson_id      BIGINT       NULL COMMENT '课节（语音）',
  lang           VARCHAR(8)   NULL COMMENT 'zh / en / ja',
  kind           VARCHAR(20)  NOT NULL COMMENT 'audio / avatar',
  object_key     VARCHAR(500) NOT NULL COMMENT '对象存储键（私有桶）',
  content_type   VARCHAR(100) NULL,
  duration_ms    INT          NULL COMMENT '音频时长（毫秒）',
  subtitle_json  JSON         NULL COMMENT '字幕 [{text,startMs,endMs}]',
  meta_json      JSON         NULL COMMENT '附加信息；预设形象含 gender、label',
  create_dept    BIGINT       NULL,
  create_by      BIGINT       NULL,
  create_time    DATETIME     NULL,
  update_by      BIGINT       NULL,
  update_time    DATETIME     NULL,
  PRIMARY KEY (id),
  KEY idx_media_course_kind (course_id, kind),
  KEY idx_media_lesson (lesson_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-媒体（语音与形象）';

-- 存证链：全平台一条，不带租户（application.yml 的 tenant.excludes 已列入），也不带审计列。
CREATE TABLE IF NOT EXISTS kgf_ledger_entry (
  id            BIGINT       NOT NULL COMMENT '主键',
  seq           BIGINT       NOT NULL COMMENT '链上序号，从 1 开始',
  object_type   VARCHAR(40)  NOT NULL COMMENT '对象类型，如 course',
  object_id     BIGINT       NOT NULL COMMENT '对象 ID',
  content_hash  CHAR(64)     NOT NULL COMMENT '内容 SHA-256',
  prev_hash     CHAR(64)     NOT NULL COMMENT '上一条 entry_hash；首条为 64 个 0',
  entry_hash    CHAR(64)     NOT NULL COMMENT 'SHA-256(seq|object_type|object_id|content_hash|prev_hash|created_at 毫秒)',
  signature     VARCHAR(200) NOT NULL COMMENT 'Ed25519 对 entry_hash 的签名（Base64）',
  created_at    DATETIME(3)  NOT NULL COMMENT '写入时间（毫秒）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_ledger_seq (seq),
  KEY idx_ledger_object (object_type, object_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-存证链（平台级）';

-- 菜单与权限：顶级菜单「课程」与按钮权限；超级管理员自动拥有。
INSERT INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query_param, is_frame, is_cache, menu_type, visible, status, perms, icon, create_dept, create_by, create_time, update_by, update_time, remark) VALUES
(12000, '课程',     0,     0, 'course', 'kgf/course/index', '', 1, 0, 'C', '0', '0', 'kgf:course:list',    'documentation', 103, 1, NOW(), NULL, NULL, '课工坊课程'),
(12001, '课程查询', 12000, 1, '#',      '',                 '', 1, 0, 'F', '0', '0', 'kgf:course:query',   '#',             103, 1, NOW(), NULL, NULL, ''),
(12002, '课程新增', 12000, 2, '#',      '',                 '', 1, 0, 'F', '0', '0', 'kgf:course:add',     '#',             103, 1, NOW(), NULL, NULL, ''),
(12003, '课程修改', 12000, 3, '#',      '',                 '', 1, 0, 'F', '0', '0', 'kgf:course:edit',    '#',             103, 1, NOW(), NULL, NULL, ''),
(12004, '课程发布', 12000, 4, '#',      '',                 '', 1, 0, 'F', '0', '0', 'kgf:course:publish', '#',             103, 1, NOW(), NULL, NULL, '')
ON DUPLICATE KEY UPDATE menu_name = VALUES(menu_name), path = VALUES(path), component = VALUES(component), perms = VALUES(perms), visible = VALUES(visible);

-- 提示词模板种子（键 / 版本 1；正文取自主流程精简规格第 3 节，逐字不改；重复执行结果相同）
INSERT INTO kgf_prompt_template (id, tpl_key, tpl_version, content, active, remark, create_dept, create_by, create_time, update_by, update_time) VALUES
(2026100301, 'course.generate', 1, '你是资深企业培训课程设计师。只依据下面的编号原文设计一门面向一线员工的微课，不得编造原文没有的事实。
要求：
1. 共 3 节课；每节 3–5 个知识点、2 道单选题（4 个选项，answer 为 A/B/C/D 之一）。
2. 讲稿口语化、积极正向，每节不超过 600 字，结尾一句继续学习的引导；不得出现疗效、收益承诺与绝对化用语。
3. 每个知识点、测验题都用 anchors 标注依据的段落编号（如 "P3"），只能引用下方真实存在的编号。
4. 另给 3–5 张知识卡片 cards，同样标注 anchors。
5. 只输出一个 JSON 对象，不要输出其他文字，结构：
{"title":"","summary":"","lessons":[{"seq":1,"title":"","script":"","keyPoints":[{"text":"","anchors":["P1"]}],"quiz":[{"question":"","options":["","","",""],"answer":"A","anchors":["P2"]}]}],"cards":[{"title":"","body":"","anchors":["P3"]}]}
资料标题：${title}
编号原文：
${paragraphs}', '1', '主流程精简规格第 3 节', 103, 1, NOW(), 1, NOW()),
(2026100302, 'course.repair', 1, '你上一次的输出不符合要求：${error}
请严格按原要求只输出修正后的完整 JSON 对象，不要输出其他文字。
上一次的输出：
${previous}', '1', '主流程精简规格第 3 节', 103, 1, NOW(), 1, NOW()),
(2026100303, 'quiz.selfcheck', 1, '只依据下面的编号原文回答单选题，不要使用原文以外的知识。只输出 JSON：{"answers":["A","C"]}，顺序与题目一致。
编号原文：
${paragraphs}
题目（JSON）：
${questions}', '1', '主流程精简规格第 3 节', 103, 1, NOW(), 1, NOW()),
(2026100304, 'compliance.judge', 1, '你是教育内容合规审核员。审查下面的课程文本是否含有：诊疗或疗效暗示、违规金融诱导、低俗、政治敏感或歧视、虚假宣传。
只输出 JSON：{"issues":[{"category":"medical|finance|vulgar|sensitive|false_ad","level":"block|warn","excerpt":"原文片段","reason":"理由"}]}；没有问题输出 {"issues":[]}。
课程文本：
${text}', '1', '主流程精简规格第 3 节', 103, 1, NOW(), 1, NOW()),
(2026100305, 'translate.course', 1, '把下面课程 JSON 翻译成${language}。保持 JSON 结构、seq、anchors、answer 原样不变，只翻译 title、summary、script、keyPoints[].text、quiz[].question、quiz[].options；讲稿保持口语化、适合配音。只输出 JSON 对象。
课程 JSON：
${json}', '1', '主流程精简规格第 3 节', 103, 1, NOW(), 1, NOW())
ON DUPLICATE KEY UPDATE content = VALUES(content), active = '1';
