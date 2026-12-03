-- 课工坊真人讲师资产 P1-P3：私有媒体元数据、授权、课程版本绑定、预览和审计。
-- 本迁移不调用真实外部供应商；供应商处理属于后续 P4。
-- 回滚须先解绑验收课程或恢复其 ext_json 引用标记；仅限五表尚无业务数据时再删除新表。
-- 新表清单：kgf_course_asset_ref, kgf_media_audit, kgf_media_job, kgf_media_consent, kgf_media_asset。

CREATE TABLE IF NOT EXISTS kgf_media_asset (
  id             BIGINT        NOT NULL COMMENT '主键',
  tenant_id      VARCHAR(20)   NOT NULL DEFAULT '000000' COMMENT '租户编号',
  owner_id       BIGINT        NULL COMMENT '资产所有人',
  kind           VARCHAR(20)   NOT NULL COMMENT 'avatar / voice',
  display_name   VARCHAR(200)  NOT NULL COMMENT '资产展示名',
  object_key     VARCHAR(500)  NOT NULL COMMENT '私有对象存储键；不保存 URL 或媒体内容',
  content_type   VARCHAR(100)  NOT NULL COMMENT '媒体类型',
  sha256         CHAR(64)      NULL COMMENT '原始对象摘要',
  file_size      BIGINT        NULL COMMENT '原始对象大小（字节）',
  duration_seconds BIGINT      NULL COMMENT '音视频时长（秒）',
  status         VARCHAR(30)   NOT NULL COMMENT 'uploaded / consent_pending / processing / ready / revoked / deleted / failed',
  consent_id     BIGINT        NULL COMMENT '当前授权记录',
  version        INT           NOT NULL DEFAULT 1 COMMENT '资产版本',
  create_dept    BIGINT        NULL,
  create_by      BIGINT        NULL,
  create_time    DATETIME      NULL,
  update_by      BIGINT        NULL,
  update_time    DATETIME      NULL,
  PRIMARY KEY (id),
  KEY idx_media_asset_tenant_status (tenant_id, status),
  KEY idx_media_asset_owner (tenant_id, owner_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-真人讲师资产元数据';

CREATE TABLE IF NOT EXISTS kgf_media_consent (
  id             BIGINT        NOT NULL COMMENT '主键',
  tenant_id      VARCHAR(20)   NOT NULL DEFAULT '000000' COMMENT '租户编号',
  asset_id       BIGINT        NOT NULL COMMENT '资产',
  subject_id     BIGINT        NOT NULL COMMENT '授权主体（本人）',
  scope          VARCHAR(500)  NOT NULL COMMENT '授权范围',
  purpose        VARCHAR(500)  NOT NULL COMMENT '使用目的',
  expires_at     DATETIME      NULL COMMENT '授权到期时间',
  revoked_at     DATETIME      NULL COMMENT '撤回时间',
  policy_version VARCHAR(64)   NOT NULL COMMENT '授权政策版本',
  evidence_hash  CHAR(64)      NULL COMMENT '授权证据摘要',
  create_dept    BIGINT        NULL,
  create_by      BIGINT        NULL,
  create_time    DATETIME      NULL,
  update_by      BIGINT        NULL,
  update_time    DATETIME      NULL,
  PRIMARY KEY (id),
  KEY idx_media_consent_asset (tenant_id, asset_id),
  KEY idx_media_consent_subject (tenant_id, subject_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-真人讲师资产授权';

CREATE TABLE IF NOT EXISTS kgf_media_job (
  id             BIGINT        NOT NULL COMMENT '主键',
  tenant_id      VARCHAR(20)   NOT NULL DEFAULT '000000' COMMENT '租户编号',
  asset_id       BIGINT        NOT NULL COMMENT '资产',
  asset_version  INT           NOT NULL COMMENT '资产版本',
  provider       VARCHAR(64)   NOT NULL COMMENT 'stub 或受审核供应商标识',
  stage          VARCHAR(64)   NOT NULL COMMENT '处理阶段',
  status         VARCHAR(30)   NOT NULL COMMENT 'queued / processing / completed / failed',
  error_code     VARCHAR(100)  NULL COMMENT '错误码，不记录媒体或凭据',
  retry_count    INT           NOT NULL DEFAULT 0,
  started_at     DATETIME      NULL,
  finished_at    DATETIME      NULL,
  create_dept    BIGINT        NULL,
  create_by      BIGINT        NULL,
  create_time    DATETIME      NULL,
  update_by      BIGINT        NULL,
  update_time    DATETIME      NULL,
  PRIMARY KEY (id),
  KEY idx_media_job_asset (tenant_id, asset_id, asset_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-真人讲师资产处理任务';

CREATE TABLE IF NOT EXISTS kgf_media_audit (
  id              BIGINT        NOT NULL COMMENT '主键',
  tenant_id       VARCHAR(20)   NOT NULL DEFAULT '000000' COMMENT '租户编号',
  asset_id        BIGINT        NOT NULL COMMENT '资产',
  action          VARCHAR(30)   NOT NULL COMMENT 'created / consented / revoked / deleted',
  actor_id        BIGINT        NULL COMMENT '操作者',
  from_status     VARCHAR(30)   NULL,
  to_status       VARCHAR(30)   NULL,
  idempotency_key VARCHAR(128)  NOT NULL COMMENT '状态变更幂等键',
  details_json    JSON          NULL COMMENT '脱敏细节，不得含 URL、媒体、token',
  create_dept     BIGINT        NULL,
  create_by       BIGINT        NULL,
  create_time     DATETIME      NULL,
  update_by       BIGINT        NULL,
  update_time     DATETIME      NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_media_audit_idem (tenant_id, idempotency_key),
  KEY idx_media_audit_asset (tenant_id, asset_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-真人讲师资产审计';

CREATE TABLE IF NOT EXISTS kgf_course_asset_ref (
  id               BIGINT       NOT NULL COMMENT '主键',
  tenant_id        VARCHAR(20)  NOT NULL DEFAULT '000000' COMMENT '租户编号',
  course_id        BIGINT       NOT NULL COMMENT '课程',
  asset_id         BIGINT       NOT NULL COMMENT '真人资产',
  asset_version    INT          NOT NULL COMMENT '绑定时资产版本',
  role             VARCHAR(20)  NOT NULL COMMENT 'avatar / voice',
  status           VARCHAR(20)  NOT NULL DEFAULT 'active' COMMENT 'active / invalidated',
  invalidated_at   DATETIME     NULL COMMENT '撤回或删除传播时间',
  create_dept      BIGINT       NULL,
  create_by       BIGINT       NULL,
  create_time      DATETIME     NULL,
  update_by        BIGINT       NULL,
  update_time      DATETIME     NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_course_asset_role (tenant_id, course_id, role),
  KEY idx_course_asset_ref_asset (tenant_id, asset_id, status),
  KEY idx_course_asset_ref_course (tenant_id, course_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='课工坊-课程真人资产版本绑定';
