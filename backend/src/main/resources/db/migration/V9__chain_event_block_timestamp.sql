-- Week 6 (W6-01 / W6-02): canonical block timestamps on chain events, stage projections and
-- checkpoints, plus event-level primary key on stage_projections so repeated stage rejections
-- (even with the same report_hash) are preserved in exact (block_number, transaction_index, log_index) order.

ALTER TABLE chain_events
    ADD COLUMN block_timestamp BIGINT NOT NULL DEFAULT 0;
ALTER TABLE chain_events
    ALTER COLUMN block_timestamp DROP DEFAULT;
ALTER TABLE chain_events
    ADD CONSTRAINT chain_events_timestamp_check CHECK (block_timestamp >= 0);

ALTER TABLE indexer_checkpoints
    ADD COLUMN scanned_block_timestamp BIGINT NOT NULL DEFAULT 0;
ALTER TABLE indexer_checkpoints
    ALTER COLUMN scanned_block_timestamp DROP DEFAULT;
ALTER TABLE indexer_checkpoints
    ADD CONSTRAINT indexer_checkpoints_timestamp_check CHECK (scanned_block_timestamp >= 0);

ALTER TABLE stage_projections
    ADD COLUMN transaction_index BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN block_timestamp BIGINT NOT NULL DEFAULT 0;

UPDATE stage_projections sp
   SET transaction_index = ce.transaction_index,
       block_timestamp = ce.block_timestamp
  FROM chain_events ce
 WHERE ce.chain_id = sp.chain_id
   AND ce.contract_address = sp.contract_address
   AND ce.block_hash = sp.block_hash
   AND ce.log_index = sp.log_index;

ALTER TABLE stage_projections
    ALTER COLUMN transaction_index DROP DEFAULT,
    ALTER COLUMN block_timestamp DROP DEFAULT;

ALTER TABLE stage_projections
    DROP CONSTRAINT stage_projections_pkey;

ALTER TABLE stage_projections
    ADD CONSTRAINT stage_projections_pkey
        PRIMARY KEY (chain_id, contract_address, block_hash, log_index),
    ADD CONSTRAINT stage_projections_position_check
        CHECK (block_number >= 0 AND transaction_index >= 0 AND log_index >= 0 AND block_timestamp >= 0);

CREATE UNIQUE INDEX uq_stage_projections_canonical_position
    ON stage_projections (chain_id, contract_address, block_number, transaction_index, log_index);

CREATE INDEX idx_stage_projections_batch_history
    ON stage_projections (chain_id, contract_address, batch_id, block_number, transaction_index, log_index);
