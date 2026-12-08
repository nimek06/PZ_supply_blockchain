-- Week 8 (DEC-18 + Instant Recall):
-- 1) Extend stage_projections to stage_id 0..4 (DELIVERY) and outcome IN_TRANSIT (inter-factory & delivery legs).
-- 2) Extend batch_projections with product_type, optional EU DPP metadata anchor (hash + CID),
--    next_stage 0..5 (STAGE_COUNT = 5), and on-chain recall metadata (BatchRecalled).
-- 3) Add batch_components table for arbitrary many-to-many / multi-level DAG genealogy
--    supporting paginated /components, /used-in, and recursive Instant Recall queries.

ALTER TABLE batch_projections
    DROP CONSTRAINT batch_projections_stage_check;

ALTER TABLE batch_projections
    ADD CONSTRAINT batch_projections_stage_check CHECK (next_stage BETWEEN 0 AND 5),
    ADD COLUMN product_type VARCHAR(32) NOT NULL DEFAULT 'EBIKE',
    ADD COLUMN dpp_metadata_hash VARCHAR(66),
    ADD COLUMN dpp_ipfs_cid VARCHAR(128),
    ADD COLUMN recalled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN recall_reason_hash VARCHAR(66),
    ADD COLUMN recall_reason_cid VARCHAR(128),
    ADD COLUMN recall_block_number BIGINT,
    ADD COLUMN recall_block_timestamp BIGINT,
    ADD COLUMN recall_tx_hash VARCHAR(66);

ALTER TABLE stage_projections
    DROP CONSTRAINT stage_projections_stage_check,
    DROP CONSTRAINT stage_projections_outcome_check;

ALTER TABLE stage_projections
    ADD CONSTRAINT stage_projections_stage_check CHECK (stage_id BETWEEN 0 AND 4),
    ADD CONSTRAINT stage_projections_outcome_check CHECK (outcome IN ('COMPLETED', 'REJECTED', 'IN_TRANSIT'));

CREATE TABLE batch_components (
    chain_id BIGINT NOT NULL,
    contract_address VARCHAR(42) NOT NULL,
    parent_batch_id VARCHAR(66) NOT NULL,
    component_batch_id VARCHAR(66) NOT NULL,
    block_number BIGINT NOT NULL,
    block_timestamp BIGINT NOT NULL,
    transaction_index BIGINT NOT NULL,
    log_index BIGINT NOT NULL,
    transaction_hash VARCHAR(66) NOT NULL,
    block_hash VARCHAR(66) NOT NULL,
    PRIMARY KEY (chain_id, contract_address, parent_batch_id, component_batch_id),
    CONSTRAINT batch_components_no_self_link CHECK (parent_batch_id <> component_batch_id),
    CONSTRAINT batch_components_position_check CHECK (
        block_number >= 0 AND transaction_index >= 0 AND log_index >= 0 AND block_timestamp >= 0)
);

CREATE INDEX idx_batch_components_parent
    ON batch_components (chain_id, contract_address, parent_batch_id, block_number, transaction_index, log_index);

CREATE INDEX idx_batch_components_component
    ON batch_components (chain_id, contract_address, component_batch_id, block_number, transaction_index, log_index);
