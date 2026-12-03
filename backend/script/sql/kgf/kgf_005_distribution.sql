-- 课工坊 B 部分：分发渠道与链接、点击、订单、分润规则、结算、实训包与领取；菜单权限；演示种子；提示词模板（重复执行结果相同）
-- 排序规则与 kgf_001 / kgf_004 一致（utf8mb4_general_ci）。金额一律是整数「分」。
-- 回滚：DROP TABLE kgf_channel, kgf_dist_link, kgf_click_event, kgf_order, kgf_split_rule, kgf_settlement, kgf_training_kit, kgf_kit_claim;
--       DELETE FROM sys_menu WHERE menu_id BETWEEN 12005 AND 12039;
--       DELETE FROM kgf_prompt_template WHERE id IN (2026100421, 2026100422);

-- 渠道：达人（promoter）与网点（outlet）。code 全局唯一：网点码用于下单归因，达人码用于识别渠道。
CREATE TABLE IF NOT EXISTS kgf_channel (
  id            BIGINT       NOT NULL COMMENT '主键',
  tenant_id     VARCHAR(20)  NOT NULL DEFAULT '000000' COMMENT '租户编号',
  channel_type  VARCHAR(20)  NOT NULL COMMENT 'promoter 达人 / outlet 网点',
  name          VARCHAR(100) NOT NULL COMMENT '渠道名称',
  platform      VARCHAR(20)  NULL COMMENT '达人所在平台 douyin / xiaohongshu / shipinhao / other；网点为空',
  bind_user_id  BIGINT       NULL COMMENT '绑定的登录账号（达人账号只看自己绑定的渠道）',
  code          VARCHAR(32)  NOT NULL COMMENT '渠道码（全局唯一）',
  create_dept   BIGINT       NULL,
  create_by     BIGINT       NULL,
  create_time   DATETIME     NULL,
  update_by     BIGINT       NULL,
  update_time   DATETIME     NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_channel_code (code),
  KEY idx_channel_tenant_type (tenant_id, channel_type),
  KEY idx_channel_bind_user (bind_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-分发渠道';

-- 分发链接：每门课每个渠道一条；track_code 全局唯一 8 位；copy_json 是三平台文案，compliance_json 是两道合规的结果。
CREATE TABLE IF NOT EXISTS kgf_dist_link (
  id               BIGINT      NOT NULL COMMENT '主键',
  tenant_id        VARCHAR(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  course_id        BIGINT      NOT NULL COMMENT '课程',
  channel_id       BIGINT      NOT NULL COMMENT '渠道',
  track_code       CHAR(8)     NOT NULL COMMENT '追踪码（全局唯一）',
  copy_json        JSON        NULL COMMENT '分平台文案 {douyin,xiaohongshu,shipinhao}',
  compliance_json  JSON        NULL COMMENT '文案合规结果（两道关）',
  create_dept      BIGINT      NULL,
  create_by        BIGINT      NULL,
  create_time      DATETIME    NULL,
  update_by        BIGINT      NULL,
  update_time      DATETIME    NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_link_track (track_code),
  UNIQUE KEY uk_link_course_channel (course_id, channel_id),
  KEY idx_link_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-分发链接';

-- 点击事件：同一 session_id + track_code 只记一次（唯一索引兜底）；IP 与 UA 只存加盐哈希。
CREATE TABLE IF NOT EXISTS kgf_click_event (
  id           BIGINT      NOT NULL COMMENT '主键',
  tenant_id    VARCHAR(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  track_code   CHAR(8)     NOT NULL COMMENT '追踪码',
  session_id   VARCHAR(64) NOT NULL COMMENT '访客会话',
  ip_hash      CHAR(64)    NULL COMMENT 'IP 的加盐 SHA-256',
  ua_hash      CHAR(64)    NULL COMMENT 'UA 的加盐 SHA-256',
  create_dept  BIGINT      NULL,
  create_by    BIGINT      NULL,
  create_time  DATETIME    NULL,
  update_by    BIGINT      NULL,
  update_time  DATETIME    NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_click_session_track (session_id, track_code),
  KEY idx_click_track (track_code),
  KEY idx_click_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-点击事件';

-- 订单（模拟已付）：授权类订单的存证条目写在 ledger_entry_id；license_json 是授权内容的原文快照（TEXT：保持字节不变，核验时重算哈希）。
CREATE TABLE IF NOT EXISTS kgf_order (
  id                   BIGINT       NOT NULL COMMENT '主键',
  tenant_id            VARCHAR(20)  NOT NULL DEFAULT '000000' COMMENT '租户编号',
  order_no             VARCHAR(32)  NOT NULL COMMENT '订单号（唯一）',
  order_type           VARCHAR(20)  NOT NULL COMMENT 'course / org_license / commercial_license',
  course_id            BIGINT       NOT NULL COMMENT '课程',
  course_title         VARCHAR(200) NULL COMMENT '下单时的课程标题（快照）',
  track_code           CHAR(8)      NULL COMMENT '归因的追踪码',
  promoter_channel_id  BIGINT       NULL COMMENT '达人渠道',
  outlet_channel_id    BIGINT       NULL COMMENT '网点渠道',
  buyer_name           VARCHAR(100) NOT NULL COMMENT '买家 / 被授权方',
  session_id           VARCHAR(64)  NULL COMMENT '下单会话',
  amount_fen           INT          NOT NULL COMMENT '订单金额（分）',
  status               VARCHAR(20)  NOT NULL DEFAULT 'paid' COMMENT 'paid（模拟）',
  ledger_entry_id      BIGINT       NULL COMMENT '授权类订单的存证条目',
  license_json         TEXT         NULL COMMENT '授权内容快照（规范化 JSON 原文）',
  create_dept          BIGINT       NULL,
  create_by            BIGINT       NULL,
  create_time          DATETIME     NULL,
  update_by            BIGINT       NULL,
  update_time          DATETIME     NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_no (order_no),
  KEY idx_order_tenant_time (tenant_id, create_time),
  KEY idx_order_course (course_id),
  KEY idx_order_track (track_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-订单';

-- 分润规则：按租户一套，版本递增，只有一个生效版本。
CREATE TABLE IF NOT EXISTS kgf_split_rule (
  id            BIGINT      NOT NULL COMMENT '主键',
  tenant_id     VARCHAR(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  version       INT         NOT NULL COMMENT '规则版本',
  creator_pct   INT         NOT NULL COMMENT '创作者份额（%）',
  platform_pct  INT         NOT NULL COMMENT '平台份额（%）',
  outlet_pct    INT         NOT NULL COMMENT '网点份额（%）',
  promoter_pct  INT         NOT NULL COMMENT '达人份额（%）',
  active        CHAR(1)     NOT NULL DEFAULT '1' COMMENT '1 生效 / 0 历史',
  create_dept   BIGINT      NULL,
  create_by     BIGINT      NULL,
  create_time   DATETIME    NULL,
  update_by     BIGINT      NULL,
  update_time   DATETIME    NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_rule_tenant_version (tenant_id, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-分润规则';

-- 结算明细：每个订单按当时生效的规则拆成各方金额；已有订单的明细不随规则变更。
CREATE TABLE IF NOT EXISTS kgf_settlement (
  id            BIGINT      NOT NULL COMMENT '主键',
  tenant_id     VARCHAR(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  order_id      BIGINT      NOT NULL COMMENT '订单',
  party_type    VARCHAR(20) NOT NULL COMMENT 'creator / platform / outlet / promoter',
  party_ref     VARCHAR(64) NULL COMMENT '分润对象：创作者用户 ID、渠道 ID，平台为 platform',
  amount_fen    INT         NOT NULL COMMENT '分润金额（分）',
  rule_version  INT         NOT NULL COMMENT '适用的规则版本',
  create_dept   BIGINT      NULL,
  create_by     BIGINT      NULL,
  create_time   DATETIME    NULL,
  update_by     BIGINT      NULL,
  update_time   DATETIME    NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_settlement_order_party (order_id, party_type),
  KEY idx_settlement_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-结算明细';

-- 实训包：每门课每个课程版本一份（重新生成覆盖内容）。
CREATE TABLE IF NOT EXISTS kgf_training_kit (
  id            BIGINT      NOT NULL COMMENT '主键',
  tenant_id     VARCHAR(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  course_id     BIGINT      NOT NULL COMMENT '课程',
  version       INT         NOT NULL COMMENT '生成时的课程版本',
  content_json  JSON        NOT NULL COMMENT '教案、练习、教师指南',
  create_dept   BIGINT      NULL,
  create_by     BIGINT      NULL,
  create_time   DATETIME    NULL,
  update_by     BIGINT      NULL,
  update_time   DATETIME    NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_kit_course_version (course_id, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-实训包';

-- 网点领取记录：同一网点对同一实训包只记一次。
CREATE TABLE IF NOT EXISTS kgf_kit_claim (
  id                 BIGINT      NOT NULL COMMENT '主键',
  tenant_id          VARCHAR(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  kit_id             BIGINT      NOT NULL COMMENT '实训包',
  outlet_channel_id  BIGINT      NOT NULL COMMENT '领取的网点',
  claimed_by         BIGINT      NULL COMMENT '操作人',
  create_dept        BIGINT      NULL,
  create_by          BIGINT      NULL,
  create_time        DATETIME    NULL,
  update_by          BIGINT      NULL,
  update_time        DATETIME    NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_claim_kit_outlet (kit_id, outlet_channel_id),
  KEY idx_claim_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-实训包领取';

-- 菜单与权限：课程下的删除与实训包按钮；顶级菜单「分发」「订单与结算」「存证」；超级管理员自动拥有。
INSERT INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query_param, is_frame, is_cache, menu_type, visible, status, perms, icon, create_dept, create_by, create_time, update_by, update_time, remark) VALUES
(12005, '课程删除',     12000, 5,  '#',            '',                       '', 1, 0, 'F', '0', '0', 'kgf:course:remove', '#',        103, 1, NOW(), NULL, NULL, ''),
(12006, '实训包生成',   12000, 6,  '#',            '',                       '', 1, 0, 'F', '0', '0', 'kgf:kit:add',       '#',        103, 1, NOW(), NULL, NULL, ''),
(12007, '实训包查看',   12000, 7,  '#',            '',                       '', 1, 0, 'F', '0', '0', 'kgf:kit:query',     '#',        103, 1, NOW(), NULL, NULL, ''),
(12008, '实训包领取',   12000, 8,  '#',            '',                       '', 1, 0, 'F', '0', '0', 'kgf:kit:claim',     '#',        103, 1, NOW(), NULL, NULL, ''),
(12010, '分发',         0,     1,  'distribution', 'kgf/distribution/index', '', 1, 0, 'C', '0', '0', 'kgf:dist:list',     'guide',    103, 1, NOW(), NULL, NULL, '课工坊分发'),
(12011, '分发新增',     12010, 1,  '#',            '',                       '', 1, 0, 'F', '0', '0', 'kgf:dist:add',      '#',        103, 1, NOW(), NULL, NULL, ''),
(12020, '订单与结算',   0,     2,  'orders',       'kgf/orders/index',       '', 1, 0, 'C', '0', '0', 'kgf:order:list',    'money',    103, 1, NOW(), NULL, NULL, '课工坊订单与结算'),
(12021, '结算导出',     12020, 1,  '#',            '',                       '', 1, 0, 'F', '0', '0', 'kgf:order:export',  '#',        103, 1, NOW(), NULL, NULL, ''),
(12022, '分润规则修改', 12020, 2,  '#',            '',                       '', 1, 0, 'F', '0', '0', 'kgf:order:rule',    '#',        103, 1, NOW(), NULL, NULL, ''),
(12030, '存证',         0,     3,  'ledger',       'kgf/ledger/index',       '', 1, 0, 'C', '0', '0', 'kgf:ledger:list',   'checkbox', 103, 1, NOW(), NULL, NULL, '课工坊存证')
ON DUPLICATE KEY UPDATE menu_name = VALUES(menu_name), parent_id = VALUES(parent_id), order_num = VALUES(order_num), path = VALUES(path), component = VALUES(component), perms = VALUES(perms), visible = VALUES(visible);

-- 演示种子（虚构）：两个达人渠道、两个网点、默认分润规则 v1 = 创作者 50 / 平台 20 / 网点 15 / 达人 15
INSERT INTO kgf_channel (id, tenant_id, channel_type, name, platform, bind_user_id, code, create_dept, create_by, create_time, update_by, update_time) VALUES
(2026100401, '000000', 'promoter', '小课达人阿梨',         'douyin',      NULL, 'ALIDY001',  103, 1, NOW(), 1, NOW()),
(2026100402, '000000', 'promoter', '职场成长研究所',       'xiaohongshu', NULL, 'ZCXHS001',  103, 1, NOW(), 1, NOW()),
(2026100403, '000000', 'outlet',   '示例连锁·西安高新店',  NULL,          NULL, 'XAGX0001',  103, 1, NOW(), 1, NOW()),
(2026100404, '000000', 'outlet',   '示例连锁·西安曲江店',  NULL,          NULL, 'XAQJ0001',  103, 1, NOW(), 1, NOW())
ON DUPLICATE KEY UPDATE name = VALUES(name), platform = VALUES(platform);

INSERT INTO kgf_split_rule (id, tenant_id, version, creator_pct, platform_pct, outlet_pct, promoter_pct, active, create_dept, create_by, create_time, update_by, update_time) VALUES
(2026100411, '000000', 1, 50, 20, 15, 15, '1', 103, 1, NOW(), 1, NOW())
ON DUPLICATE KEY UPDATE version = version;

-- 提示词模板种子（键 / 版本 1）：分发文案与实训包教师指南
INSERT INTO kgf_prompt_template (id, tpl_key, tpl_version, content, active, remark, create_dept, create_by, create_time, update_by, update_time) VALUES
(2026100421, 'dist.copy', 1, '你是内容平台的课程推广文案撰稿人。只依据下面的课程信息，为三个平台各写一条推广文案，不得编造课程没有的内容。
要求：
1. 抖音：口播短视频文案，60–120 字，先抛一个具体场景或问题，再说这门课能帮到什么，结尾引导点击链接学习。
2. 小红书：先写一行标题（不超过 20 字），换行后写正文 100–180 字，口吻亲切，可以分点，结尾引导点击链接。
3. 视频号：温和稳重，80–150 字，适合转发到微信群，结尾一句邀请学习。
4. 文案里要点明这是由 AI 讲师讲解的数字人课程；不得出现疗效、收益承诺、返利，不使用最、第一、100%、绝对、顶级等绝对化用语，不使用表情符号与夸张的感叹。
5. 不要在文案里写网址或二维码，链接由系统另行附上。
6. 只输出一个 JSON 对象，不要输出其他文字，结构：
{"douyin":"","xiaohongshu":"","shipinhao":""}
课程名称：${title}
课程简介：${summary}
课程大纲：
${outline}', '1', 'B 部分：分发链接分平台文案', 103, 1, NOW(), 1, NOW()),
(2026100422, 'kit.guide', 1, '你是资深企业培训师，为门店网点的培训师写一份教师指南。只依据下面的课程内容，不得编造课程没有的事实。
要求：
1. 整体基调积极正向，不得出现疗效、收益承诺与绝对化用语（最、第一、100%、绝对、顶级）。
2. teachingTips 的条数与课节数一致，按课节顺序排列，每条 40–100 字，说明这一课怎么讲、怎么演示；commonMistakes 写学员容易出错或遗漏的地方，3–5 条。
3. 只输出一个 JSON 对象，不要输出其他文字，结构：
{"overview":"课程教学目标与适用人群，80–150 字","teachingTips":[""],"commonMistakes":[""],"assessment":"如何在课堂上检查学员是否掌握，60–120 字"}
课程名称：${title}
课程简介：${summary}
课节与知识点：
${outline}', '1', 'B 部分：实训包教师指南', 103, 1, NOW(), 1, NOW())
ON DUPLICATE KEY UPDATE content = VALUES(content), active = '1';
