-- Week 8 (DEC-18): commands queue for LINK_COMPONENTS and RECALL_BATCH without new tables.

ALTER TABLE commands DROP CONSTRAINT commands_type_check;
ALTER TABLE commands ADD CONSTRAINT commands_type_check CHECK (
    type IN ('CREATE_BATCH', 'STAGE', 'LINK_COMPONENTS', 'RECALL_BATCH')
);

ALTER TABLE commands DROP CONSTRAINT commands_stage_id_check;
ALTER TABLE commands ADD CONSTRAINT commands_stage_id_check CHECK (
    stage_id IS NULL OR stage_id BETWEEN 0 AND 4
);

ALTER TABLE commands DROP CONSTRAINT commands_stage_shape_check;
ALTER TABLE commands ADD CONSTRAINT commands_stage_shape_check CHECK (
    (type = 'CREATE_BATCH' AND stage_id IS NULL)
    OR (type = 'STAGE'
        AND batch_id IS NOT NULL
        AND stage_id IS NOT NULL
        AND station_address IS NOT NULL
        AND station_certificate_id IS NOT NULL
        AND report_hash IS NOT NULL)
    OR (type = 'LINK_COMPONENTS'
        AND batch_id IS NOT NULL
        AND stage_id IS NULL)
    OR (type = 'RECALL_BATCH'
        AND batch_id IS NOT NULL
        AND stage_id IS NULL
        AND report_hash IS NOT NULL)
);

DROP INDEX uq_commands_create_idempotency;
CREATE UNIQUE INDEX uq_commands_idempotency
    ON commands (chain_id, contract_address, owner_address, idempotency_key)
    WHERE type IN ('CREATE_BATCH', 'LINK_COMPONENTS', 'RECALL_BATCH')
      AND idempotency_key IS NOT NULL;
