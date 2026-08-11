-- ============================================================================
-- EDC Connector - H2 兼容的 DDL 初始化脚本
-- 移除了 PostgreSQL 特有语法（COMMENT ON COLUMN, ::json 类型转换等）
-- 适配 H2 2.x 嵌入式文件模式
-- ============================================================================

-- 1. 资产索引
CREATE TABLE IF NOT EXISTS edc_asset
(
    asset_id                VARCHAR PRIMARY KEY,
    created_at              BIGINT  NOT NULL,
    properties              TEXT    DEFAULT '{}',
    private_properties      TEXT    DEFAULT '{}',
    data_address            TEXT    DEFAULT '{}',
    participant_context_id  VARCHAR NOT NULL,
    dataplane_metadata      TEXT
);

-- 2. 策略定义
CREATE TABLE IF NOT EXISTS edc_policydefinitions
(
    policy_id              VARCHAR NOT NULL,
    created_at             BIGINT  NOT NULL,
    permissions            TEXT,
    prohibitions           TEXT,
    duties                 TEXT,
    profiles               TEXT,
    extensible_properties  TEXT,
    inherits_from          VARCHAR,
    assigner               VARCHAR,
    assignee               VARCHAR,
    target                 VARCHAR,
    policy_type            VARCHAR NOT NULL,
    private_properties     TEXT,
    participant_context_id VARCHAR NOT NULL,
    PRIMARY KEY (policy_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS edc_policydefinitions_id_uindex
    ON edc_policydefinitions (policy_id);

-- 3. 合约定义
CREATE TABLE IF NOT EXISTS edc_contract_definitions
(
    created_at              BIGINT  NOT NULL,
    contract_definition_id  VARCHAR NOT NULL,
    access_policy_id        VARCHAR NOT NULL,
    contract_policy_id      VARCHAR NOT NULL,
    assets_selector         TEXT    NOT NULL,
    private_properties      TEXT,
    participant_context_id  VARCHAR NOT NULL,
    PRIMARY KEY (contract_definition_id)
);

-- 4. 租约锁（合约协商 + 传输流程共享）
CREATE TABLE IF NOT EXISTS edc_lease
(
    leased_by      VARCHAR               NOT NULL,
    leased_at      BIGINT,
    lease_duration INTEGER DEFAULT 60000 NOT NULL,
    resource_id    VARCHAR NOT NULL,
    resource_kind  VARCHAR NOT NULL,
    PRIMARY KEY(resource_id, resource_kind)
);

-- 5. 合约协议
CREATE TABLE IF NOT EXISTS edc_contract_agreement
(
    agr_id                      VARCHAR NOT NULL PRIMARY KEY,
    provider_agent_id           VARCHAR,
    consumer_agent_id           VARCHAR,
    signing_date                BIGINT,
    start_date                  BIGINT,
    end_date                    INTEGER,
    asset_id                    VARCHAR NOT NULL,
    policy                      TEXT,
    agr_participant_context_id  VARCHAR NOT NULL,
    agr_agreement_id            VARCHAR NOT NULL,
    claims                      TEXT,
    UNIQUE (agr_agreement_id, agr_participant_context_id)
);

-- 6. 合约协商
CREATE TABLE IF NOT EXISTS edc_contract_negotiation
(
    id                    VARCHAR NOT NULL PRIMARY KEY,
    created_at            BIGINT  NOT NULL,
    updated_at            BIGINT  NOT NULL,
    correlation_id        VARCHAR,
    counterparty_id       VARCHAR NOT NULL,
    counterparty_address  VARCHAR NOT NULL,
    protocol              VARCHAR NOT NULL,
    type                  VARCHAR NOT NULL,
    state                 INTEGER DEFAULT 0 NOT NULL,
    state_count           INTEGER DEFAULT 0,
    state_timestamp       BIGINT,
    error_detail          VARCHAR,
    agreement_id          VARCHAR REFERENCES edc_contract_agreement(agr_id),
    contract_offers       TEXT,
    callback_addresses    TEXT,
    trace_context         TEXT,
    pending               BOOLEAN DEFAULT FALSE,
    protocol_messages     TEXT,
    participant_context_id VARCHAR NOT NULL
);

CREATE INDEX IF NOT EXISTS contract_negotiation_correlationid_index
    ON edc_contract_negotiation (correlation_id);

CREATE UNIQUE INDEX IF NOT EXISTS contract_negotiation_id_uindex
    ON edc_contract_negotiation (id);

CREATE UNIQUE INDEX IF NOT EXISTS contract_agreement_id_uindex
    ON edc_contract_agreement (agr_id);

CREATE INDEX IF NOT EXISTS contract_negotiation_agreement_id_index
    ON edc_contract_negotiation (agreement_id);

CREATE INDEX IF NOT EXISTS contract_negotiation_state
    ON edc_contract_negotiation (state, state_timestamp);

-- 7. 传输流程
CREATE TABLE IF NOT EXISTS edc_transfer_process
(
    transferprocess_id        VARCHAR PRIMARY KEY,
    type                      VARCHAR NOT NULL,
    state                     INTEGER NOT NULL,
    state_count               INTEGER DEFAULT 0 NOT NULL,
    state_time_stamp          BIGINT,
    created_at                BIGINT  NOT NULL,
    updated_at                BIGINT  NOT NULL,
    trace_context             TEXT,
    error_detail              VARCHAR,
    content_data_address      TEXT,
    private_properties        TEXT,
    callback_addresses        TEXT,
    pending                   BOOLEAN DEFAULT FALSE,
    transfer_type             VARCHAR,
    protocol_messages         TEXT,
    data_plane_id             VARCHAR,
    correlation_id            VARCHAR,
    counter_party_address     VARCHAR,
    protocol                  VARCHAR,
    asset_id                  VARCHAR,
    contract_id               VARCHAR,
    data_destination          TEXT,
    participant_context_id    VARCHAR NOT NULL,
    dataplane_metadata        TEXT,
    data_address_alias        TEXT,
    claims                    TEXT
);

CREATE INDEX IF NOT EXISTS transfer_process_state ON edc_transfer_process (state, state_time_stamp);

-- 8. EDR 索引
CREATE TABLE IF NOT EXISTS edc_edr_entry
(
    transfer_process_id      VARCHAR NOT NULL PRIMARY KEY,
    agreement_id             VARCHAR NOT NULL,
    asset_id                 VARCHAR NOT NULL,
    provider_id              VARCHAR NOT NULL,
    contract_negotiation_id  VARCHAR,
    created_at               BIGINT  NOT NULL,
    participant_context_id   VARCHAR NOT NULL
);

-- 9. 数据平面实例
CREATE TABLE IF NOT EXISTS edc_data_plane_instance
(
    id   VARCHAR NOT NULL PRIMARY KEY,
    data TEXT
);

-- 10. 联邦目录缓存
CREATE TABLE IF NOT EXISTS edc_federated_catalog
(
    id      VARCHAR PRIMARY KEY NOT NULL,
    catalog TEXT,
    marked  BOOLEAN DEFAULT FALSE
);

-- 11. 目标节点目录
CREATE TABLE IF NOT EXISTS edc_target_node_directory
(
    id                  VARCHAR PRIMARY KEY NOT NULL,
    name                VARCHAR NOT NULL,
    target_url          VARCHAR NOT NULL,
    supported_protocols TEXT
);

-- 12. JTI 验证
CREATE TABLE IF NOT EXISTS edc_jti_validation
(
    token_id   VARCHAR NOT NULL PRIMARY KEY,
    expires_at BIGINT
);

-- 13. 策略监控
CREATE TABLE IF NOT EXISTS edc_policy_monitor
(
    entry_id         VARCHAR NOT NULL PRIMARY KEY,
    state            INTEGER NOT NULL,
    created_at       BIGINT  NOT NULL,
    updated_at       BIGINT  NOT NULL,
    state_count      INTEGER DEFAULT 0 NOT NULL,
    state_timestamp  BIGINT,
    trace_context    TEXT,
    error_detail     VARCHAR,
    properties       TEXT,
    contract_id      VARCHAR
);

CREATE INDEX IF NOT EXISTS policy_monitor_state ON edc_policy_monitor (state, state_timestamp);
