CREATE TABLE IF NOT EXISTS user_profile (
    user_id VARCHAR(40) PRIMARY KEY,
    skin_type VARCHAR(80) NOT NULL
);

CREATE TABLE IF NOT EXISTS app_account (
    user_id VARCHAR(40) PRIMARY KEY,
    username VARCHAR(40) UNIQUE NOT NULL,
    password_hash VARCHAR(100) NOT NULL
);

CREATE TABLE IF NOT EXISTS user_allergen (
    user_id VARCHAR(40) NOT NULL,
    allergen VARCHAR(80) NOT NULL,
    PRIMARY KEY (user_id, allergen),
    FOREIGN KEY (user_id) REFERENCES user_profile(user_id)
);

CREATE TABLE IF NOT EXISTS user_product_ingredients (
    user_id VARCHAR(40) NOT NULL,
    product_key VARCHAR(120) NOT NULL,
    product_name VARCHAR(120) NOT NULL,
    ingredients_text VARCHAR(6000) NOT NULL,
    source_label VARCHAR(40) NOT NULL,
    source_url VARCHAR(2048),
    saved_at TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (user_id, product_key)
);


CREATE TABLE IF NOT EXISTS conversation_turn (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id VARCHAR(40) NOT NULL,
    session_id VARCHAR(64) NOT NULL,
    kind VARCHAR(20) NOT NULL,
    question LONGTEXT NOT NULL,
    response_json LONGTEXT NOT NULL,
    product_name VARCHAR(120),
    created_at TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
    INDEX idx_conversation_turn(user_id, session_id, id)
);

CREATE TABLE IF NOT EXISTS conversation_photo (
    turn_id BIGINT PRIMARY KEY,
    image_bytes LONGBLOB NOT NULL,
    media_type VARCHAR(20) NOT NULL,
    FOREIGN KEY (turn_id) REFERENCES conversation_turn(id)
);

CREATE TABLE IF NOT EXISTS consultation_state (
    user_id VARCHAR(40) NOT NULL,
    session_id VARCHAR(64) NOT NULL,
    state_json LONGTEXT NOT NULL,
    PRIMARY KEY (user_id, session_id)
);

CREATE TABLE IF NOT EXISTS book_page_index (
    relative_path VARCHAR(700) PRIMARY KEY,
    text_sha256 VARCHAR(64) NOT NULL,
    page_text LONGTEXT NOT NULL,
    vector_json LONGTEXT NOT NULL
);


-- OBF 产品事实与演示商业资料分表，模拟字段不写回真实产品事实。
CREATE TABLE IF NOT EXISTS catalog_product (
 product_id VARCHAR(60) PRIMARY KEY, source_code VARCHAR(40) UNIQUE NOT NULL,
 product_name VARCHAR(1000) NOT NULL, brands VARCHAR(1000), categories LONGTEXT,
 derived_category VARCHAR(80), quantity VARCHAR(1000), specification_key VARCHAR(64) NOT NULL,
 ingredients_raw LONGTEXT, source_url VARCHAR(2048), source_updated_at VARCHAR(80), imported_at VARCHAR(80),
 countries_raw LONGTEXT, formula_version VARCHAR(120), quality VARCHAR(80), snapshot VARCHAR(64), raw_fields LONGTEXT
);
CREATE TABLE IF NOT EXISTS catalog_ingredient (
 product_id VARCHAR(60) NOT NULL, position INT NOT NULL, raw_name LONGTEXT, normalized_name LONGTEXT,
 parse_status VARCHAR(40), PRIMARY KEY(product_id, position),
 FOREIGN KEY(product_id) REFERENCES catalog_product(product_id)
);
CREATE TABLE IF NOT EXISTS catalog_import (
 import_id VARCHAR(100) PRIMARY KEY, snapshot VARCHAR(64), source_url VARCHAR(2048), license VARCHAR(200),
 created_at VARCHAR(80), report_json LONGTEXT
);
CREATE TABLE IF NOT EXISTS demo_warehouse (
 warehouse_id VARCHAR(40) PRIMARY KEY, region VARCHAR(40) NOT NULL,
 simulated BOOLEAN NOT NULL CHECK(simulated=TRUE), generation_version VARCHAR(40) NOT NULL
);
CREATE TABLE IF NOT EXISTS demo_offer (
 offer_id VARCHAR(160) PRIMARY KEY, product_id VARCHAR(60) NOT NULL, specification_key VARCHAR(64) NOT NULL,
 seller_name VARCHAR(100) NOT NULL, warehouse_id VARCHAR(40) NOT NULL,
 unit_price DECIMAL(12,2) NOT NULL CHECK(unit_price>=0), discount_rate DECIMAL(8,4) NOT NULL,
 currency VARCHAR(8) NOT NULL CHECK(currency='CNY'), stock INT NOT NULL CHECK(stock>=0),
 simulated_logistics_weight_g INT NOT NULL CHECK(simulated_logistics_weight_g>0),
 simulated BOOLEAN NOT NULL CHECK(simulated=TRUE), generation_version VARCHAR(40) NOT NULL,
 FOREIGN KEY(product_id) REFERENCES catalog_product(product_id), FOREIGN KEY(warehouse_id) REFERENCES demo_warehouse(warehouse_id)
);
CREATE TABLE IF NOT EXISTS demo_shipping_rule (
 rule_id VARCHAR(80) PRIMARY KEY, from_region VARCHAR(40), to_region VARCHAR(40),
 first_weight_g INT, first_fee DECIMAL(12,2), extra_weight_g INT, extra_fee DECIMAL(12,2),
 free_threshold DECIMAL(12,2), threshold_basis VARCHAR(30), deliverable BOOLEAN,
 simulated BOOLEAN NOT NULL CHECK(simulated=TRUE), generation_version VARCHAR(40) NOT NULL
);
CREATE TABLE IF NOT EXISTS demo_tax_rule (
 region VARCHAR(40) PRIMARY KEY, tax_rate DECIMAL(8,4), tax_basis VARCHAR(40),
 simulated BOOLEAN NOT NULL CHECK(simulated=TRUE), generation_version VARCHAR(40) NOT NULL
);

-- 知识原始元数据与发布任务在关系库；线上chunk正文与向量由Qdrant提供。
CREATE TABLE IF NOT EXISTS knowledge_document (
 document_id VARCHAR(190) PRIMARY KEY, title VARCHAR(1000), source_url VARCHAR(2048), source_type VARCHAR(40),
 content_hash VARCHAR(64) NOT NULL, updated_at VARCHAR(80) NOT NULL
);
CREATE TABLE IF NOT EXISTS knowledge_index_state (
 alias_name VARCHAR(100) PRIMARY KEY, active_collection VARCHAR(150), corpus_hash VARCHAR(64),
 embedding_model VARCHAR(100), dimensions INT, point_count INT, updated_at VARCHAR(80)
);
CREATE TABLE IF NOT EXISTS knowledge_index_job (
 job_id VARCHAR(36) PRIMARY KEY, alias_name VARCHAR(100) NOT NULL, collection_name VARCHAR(150) NOT NULL,
 corpus_hash VARCHAR(64), status VARCHAR(30) NOT NULL, expected_points INT, written_points INT,
 error_code VARCHAR(150), started_at VARCHAR(80), finished_at VARCHAR(80)
);

-- Additive phase-2 context state; complete conversation_turn history is never rewritten.
CREATE TABLE IF NOT EXISTS conversation_summary (
 user_id VARCHAR(40) NOT NULL, session_id VARCHAR(64) NOT NULL,
 version BIGINT NOT NULL, covered_through BIGINT NOT NULL, summary_json LONGTEXT NOT NULL,
 PRIMARY KEY(user_id,session_id)
);

-- Ordinary user preferences are distinct from confirmed clinical/allergen profile facts.
CREATE TABLE IF NOT EXISTS preference_owner (
 user_id VARCHAR(40) PRIMARY KEY, revision BIGINT NOT NULL
);
CREATE TABLE IF NOT EXISTS user_preference (
 fact_id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(40) NOT NULL, kind VARCHAR(32) NOT NULL,
 pref_value VARCHAR(240) NOT NULL, version BIGINT NOT NULL, status VARCHAR(16) NOT NULL,
 confirmed_at BIGINT NOT NULL, source_proposal_id VARCHAR(36) NOT NULL,
 INDEX idx_preference_owner(user_id,status)
);
CREATE TABLE IF NOT EXISTS preference_proposal (
 proposal_id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(40) NOT NULL, kind VARCHAR(32) NOT NULL,
 pref_value VARCHAR(240) NOT NULL, version BIGINT NOT NULL, status VARCHAR(16) NOT NULL,
 target_id VARCHAR(36), expected_target_version BIGINT, expires_at BIGINT NOT NULL,
 source_turn_id BIGINT,
 INDEX idx_preference_proposal_owner(user_id,status)
);
CREATE TABLE IF NOT EXISTS preference_audit (
 audit_id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(40) NOT NULL, fact_id VARCHAR(36) NOT NULL,
 operation VARCHAR(24) NOT NULL, version BIGINT NOT NULL, occurred_at BIGINT NOT NULL
);

-- Layered context metadata and bounded durable tool evidence; existing history/profile tables are unchanged.
CREATE TABLE IF NOT EXISTS context_state (
 state_key VARCHAR(64) PRIMARY KEY, owner_id VARCHAR(40) NOT NULL, session_id VARCHAR(64) NOT NULL,
 context_id VARCHAR(128) NOT NULL, role_name VARCHAR(64) NOT NULL, request_revision VARCHAR(128) NOT NULL,
 state_version BIGINT NOT NULL, context_epoch BIGINT NOT NULL, prefix_version VARCHAR(80) NOT NULL,
 last_success BIGINT NOT NULL, state_json LONGTEXT NOT NULL, INDEX idx_context_owner(owner_id,session_id)
);
CREATE TABLE IF NOT EXISTS context_evidence_set (
 evidence_id VARCHAR(36) PRIMARY KEY, owner_id VARCHAR(40) NOT NULL, session_id VARCHAR(64) NOT NULL,
 context_id VARCHAR(128) NOT NULL, role_name VARCHAR(64) NOT NULL, request_revision VARCHAR(128) NOT NULL,
 kind VARCHAR(32) NOT NULL, semantic_version VARCHAR(128) NOT NULL, expires_at BIGINT NOT NULL,
 raw_text LONGTEXT NOT NULL, INDEX idx_context_evidence_expiry(expires_at), INDEX idx_context_evidence_owner(owner_id,session_id)
);
CREATE TABLE IF NOT EXISTS context_evidence_grant (
 evidence_id VARCHAR(36) NOT NULL, reader_key VARCHAR(64) NOT NULL, request_revision VARCHAR(128) NOT NULL,
 PRIMARY KEY(evidence_id,reader_key)
);
