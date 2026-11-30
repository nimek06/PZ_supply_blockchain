-- Week 5: retry budget for transient worker failures and QA candidate lookup.

ALTER TABLE commands ADD COLUMN retry_count INTEGER NOT NULL DEFAULT 0;

ALTER TABLE commands ADD CONSTRAINT commands_retry_count_check CHECK (retry_count >= 0);

CREATE INDEX idx_commands_qa_waiting
    ON commands (chain_id, contract_address, created_at, id)
    WHERE type = 'STAGE' AND status = 'WAITING_FOR_QA';

CREATE INDEX idx_commands_create_batch_batch
    ON commands (chain_id, contract_address, batch_id)
    WHERE type = 'CREATE_BATCH';
