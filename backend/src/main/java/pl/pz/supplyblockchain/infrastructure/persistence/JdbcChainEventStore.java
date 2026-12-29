package pl.pz.supplyblockchain.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pl.pz.supplyblockchain.application.ports.BatchProjection;
import pl.pz.supplyblockchain.application.ports.BatchProjectionRepository;
import pl.pz.supplyblockchain.application.ports.BlockAnchor;
import pl.pz.supplyblockchain.application.ports.ChainEvent;
import pl.pz.supplyblockchain.application.ports.ChainEventStore;
import pl.pz.supplyblockchain.application.ports.IndexerCheckpoint;
import pl.pz.supplyblockchain.config.ChainIndexerProperties;
import pl.pz.supplyblockchain.domain.DeploymentId;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
public class JdbcChainEventStore implements ChainEventStore, BatchProjectionRepository {

    private static final Logger LOG = LoggerFactory.getLogger(JdbcChainEventStore.class);
    private static final String STREAM = "chain-events";
    private static final String ZERO_ADDRESS = "0x0000000000000000000000000000000000000000";

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final ChainIndexerProperties properties;
    private final Clock clock;

    public JdbcChainEventStore(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            ChainIndexerProperties properties,
            Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<IndexerCheckpoint> findCheckpoint(DeploymentId deploymentId) {
        List<IndexerCheckpoint> rows = jdbcTemplate.query(
                """
                SELECT scanned_block_number, scanned_block_hash, scanned_block_timestamp, updated_at
                  FROM indexer_checkpoints
                 WHERE chain_id = ? AND contract_address = ? AND stream = ?
                """,
                (rs, rowNum) -> new IndexerCheckpoint(
                        rs.getLong("scanned_block_number"),
                        rs.getString("scanned_block_hash"),
                        rs.getLong("scanned_block_timestamp"),
                        rs.getTimestamp("updated_at").toInstant()),
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                STREAM);
        return rows.stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BlockAnchor> findRecentAnchors(DeploymentId deploymentId, int limit) {
        return jdbcTemplate.query(
                """
                SELECT block_number, block_hash
                  FROM indexer_block_anchors
                 WHERE chain_id = ? AND contract_address = ?
                 ORDER BY block_number DESC
                 LIMIT ?
                """,
                (rs, rowNum) -> new BlockAnchor(rs.getLong("block_number"), rs.getString("block_hash")),
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                limit);
    }

    @Override
    @Transactional
    public void rewind(DeploymentId deploymentId, long blockNumber, String blockHash, long blockTimestamp) {
        Instant now = clock.instant();
        jdbcTemplate.update(
                """
                WITH reverted AS (
                    UPDATE chain_events
                       SET canonical = FALSE
                     WHERE chain_id = ? AND contract_address = ?
                       AND canonical AND block_number > ?
                    RETURNING command_id
                )
                UPDATE commands c
                   SET status = 'FAILED',
                       outcome = NULL,
                       failure_code = 'CHAIN_REORG',
                       retry_allowed_after = NULL,
                       retry_at = NULL,
                       lease_owner = NULL,
                       lease_until = NULL,
                       updated_at = ?,
                       version = version + 1
                 WHERE c.id IN (SELECT command_id FROM reverted WHERE command_id IS NOT NULL)
                   AND c.status = 'CONFIRMED'
                   AND NOT EXISTS (
                       SELECT 1 FROM chain_events e
                        WHERE e.command_id = c.id
                          AND e.chain_id = ? AND e.contract_address = ?
                          AND e.canonical AND e.block_number <= ?)
                """,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                blockNumber,
                Timestamp.from(now),
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                blockNumber);

        jdbcTemplate.update(
                "DELETE FROM batch_components WHERE chain_id = ? AND contract_address = ?",
                deploymentId.chainId(),
                deploymentId.contractAddress());
        jdbcTemplate.update(
                "DELETE FROM batch_projections WHERE chain_id = ? AND contract_address = ?",
                deploymentId.chainId(),
                deploymentId.contractAddress());
        jdbcTemplate.update(
                "DELETE FROM stage_projections WHERE chain_id = ? AND contract_address = ?",
                deploymentId.chainId(),
                deploymentId.contractAddress());

        // Pozycja i czas bloku pochodzą z kolumn chain_events, nie z payloadu JSON.
        List<ChainEvent> canonicalEvents = jdbcTemplate.query(
                """
                SELECT event_type, block_number, block_hash, block_timestamp, transaction_index,
                       log_index, transaction_hash, batch_id, payload::text AS payload
                  FROM chain_events
                 WHERE chain_id = ? AND contract_address = ? AND canonical
                 ORDER BY block_number, transaction_index, log_index
                """,
                (rs, rowNum) -> storedEvent(rs),
                deploymentId.chainId(),
                deploymentId.contractAddress());
        for (ChainEvent event : canonicalEvents) {
            updateProjection(deploymentId, event);
        }

        long resolvedBlockTimestamp = blockTimestamp;
        if (resolvedBlockTimestamp == 0L && !canonicalEvents.isEmpty()) {
            ChainEvent lastCanonical = canonicalEvents.getLast();
            if (lastCanonical.blockNumber() == blockNumber) {
                resolvedBlockTimestamp = lastCanonical.blockTimestamp();
            }
        }

        jdbcTemplate.update(
                """
                DELETE FROM indexer_block_anchors
                 WHERE chain_id = ? AND contract_address = ? AND block_number > ?
                """,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                blockNumber);
        jdbcTemplate.update(
                """
                INSERT INTO indexer_checkpoints (
                    chain_id, contract_address, stream, scanned_block_number,
                    scanned_block_hash, scanned_block_timestamp, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (chain_id, contract_address, stream) DO UPDATE
                    SET scanned_block_number = EXCLUDED.scanned_block_number,
                        scanned_block_hash = EXCLUDED.scanned_block_hash,
                        scanned_block_timestamp = EXCLUDED.scanned_block_timestamp,
                        updated_at = EXCLUDED.updated_at
                """,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                STREAM,
                blockNumber,
                blockHash.toLowerCase(Locale.ROOT),
                resolvedBlockTimestamp,
                Timestamp.from(now));
        jdbcTemplate.update(
                """
                INSERT INTO indexer_block_anchors (chain_id, contract_address, block_number, block_hash)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (chain_id, contract_address, block_number) DO UPDATE
                    SET block_hash = EXCLUDED.block_hash
                """,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                blockNumber,
                blockHash.toLowerCase(Locale.ROOT));
    }

    @Override
    @Transactional
    public void applyRange(
            DeploymentId deploymentId,
            List<ChainEvent> events,
            long scannedBlockNumber,
            String scannedBlockHash,
            long scannedBlockTimestamp,
            List<BlockAnchor> anchors) {
        for (ChainEvent event : events) {
            UUID commandId = correlateCommand(deploymentId, event);
            jdbcTemplate.update(
                    """
                    INSERT INTO chain_events (
                        chain_id, contract_address, block_hash, log_index, block_number,
                        block_timestamp, transaction_index, transaction_hash, event_type,
                        batch_id, command_id, payload, canonical)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS JSONB), TRUE)
                    ON CONFLICT (chain_id, contract_address, block_hash, log_index) DO UPDATE
                        SET block_number = EXCLUDED.block_number,
                            block_timestamp = EXCLUDED.block_timestamp,
                            transaction_index = EXCLUDED.transaction_index,
                            transaction_hash = EXCLUDED.transaction_hash,
                            event_type = EXCLUDED.event_type,
                            batch_id = EXCLUDED.batch_id,
                            command_id = EXCLUDED.command_id,
                            payload = EXCLUDED.payload,
                            canonical = TRUE
                    """,
                    deploymentId.chainId(),
                    deploymentId.contractAddress(),
                    event.blockHash().toLowerCase(Locale.ROOT),
                    event.logIndex(),
                    event.blockNumber(),
                    event.blockTimestamp(),
                    event.transactionIndex(),
                    event.transactionHash().toLowerCase(Locale.ROOT),
                    event.eventType(),
                    event.batchId().toLowerCase(Locale.ROOT),
                    commandId,
                    event.payloadJson());
            updateCommandStatus(commandId, event);
            updateProjection(deploymentId, event);
        }

        Instant now = clock.instant();
        jdbcTemplate.update(
                """
                INSERT INTO indexer_checkpoints (
                    chain_id, contract_address, stream, scanned_block_number,
                    scanned_block_hash, scanned_block_timestamp, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (chain_id, contract_address, stream) DO UPDATE
                    SET scanned_block_number = EXCLUDED.scanned_block_number,
                        scanned_block_hash = EXCLUDED.scanned_block_hash,
                        scanned_block_timestamp = EXCLUDED.scanned_block_timestamp,
                        updated_at = EXCLUDED.updated_at
                """,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                STREAM,
                scannedBlockNumber,
                scannedBlockHash.toLowerCase(Locale.ROOT),
                scannedBlockTimestamp,
                Timestamp.from(now));
        for (BlockAnchor anchor : anchors) {
            jdbcTemplate.update(
                    """
                    INSERT INTO indexer_block_anchors (chain_id, contract_address, block_number, block_hash)
                    VALUES (?, ?, ?, ?)
                    ON CONFLICT (chain_id, contract_address, block_number) DO UPDATE
                        SET block_hash = EXCLUDED.block_hash
                    """,
                    deploymentId.chainId(),
                    deploymentId.contractAddress(),
                    anchor.blockNumber(),
                    anchor.blockHash().toLowerCase(Locale.ROOT));
        }
        jdbcTemplate.update(
                """
                DELETE FROM indexer_block_anchors
                 WHERE chain_id = ? AND contract_address = ?
                   AND block_number < ?
                """,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                Math.max(0, scannedBlockNumber - properties.reorgWindowBlocks() + 1));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BatchProjection> findByBatchId(DeploymentId deploymentId, String batchId) {
        return findProjection(deploymentId, "p.batch_id = ?", batchId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BatchProjection> findByBatchNumber(DeploymentId deploymentId, String batchNumber) {
        return findProjection(deploymentId, "p.batch_number = ?", batchNumber);
    }

    private Optional<BatchProjection> findProjection(
            DeploymentId deploymentId, String predicate, String value) {
        List<BatchProjection> rows = jdbcTemplate.query(
                """
                SELECT p.batch_id, p.batch_number, p.next_stage, p.completed,
                       p.product_type, p.dpp_metadata_hash, p.dpp_ipfs_cid,
                       p.recalled, p.recall_reason_hash, p.recall_reason_cid,
                       p.recall_block_number, p.recall_block_timestamp, p.recall_tx_hash,
                       (SELECT COUNT(*)
                          FROM batch_components bc
                         WHERE bc.chain_id = p.chain_id
                           AND bc.contract_address = p.contract_address
                           AND bc.parent_batch_id = p.batch_id) AS component_count,
                       (SELECT COUNT(*)
                          FROM batch_components bc
                         WHERE bc.chain_id = p.chain_id
                           AND bc.contract_address = p.contract_address
                           AND bc.component_batch_id = p.batch_id) AS used_in_count,
                       COALESCE(c.scanned_block_number, 0) AS last_indexed_block,
                       c.updated_at
                  FROM batch_projections p
                  LEFT JOIN indexer_checkpoints c
                    ON c.chain_id = p.chain_id
                   AND c.contract_address = p.contract_address
                   AND c.stream = ?
                 WHERE p.chain_id = ? AND p.contract_address = ? AND %s
                """.formatted(predicate),
                (rs, rowNum) -> mapProjection(rs),
                STREAM,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                value);
        return rows.stream().findFirst();
    }

    private BatchProjection mapProjection(ResultSet rs) throws SQLException {
        Timestamp updatedAt = rs.getTimestamp("updated_at");
        boolean stale = updatedAt == null
                || updatedAt.toInstant().isBefore(clock.instant().minusSeconds(properties.staleAfterSeconds()));
        return new BatchProjection(
                rs.getString("batch_id"),
                rs.getString("batch_number"),
                rs.getInt("next_stage"),
                rs.getBoolean("completed"),
                rs.getString("product_type"),
                rs.getString("dpp_metadata_hash"),
                rs.getString("dpp_ipfs_cid"),
                rs.getInt("component_count"),
                rs.getInt("used_in_count"),
                rs.getBoolean("recalled"),
                rs.getString("recall_reason_hash"),
                rs.getString("recall_reason_cid"),
                (Long) rs.getObject("recall_block_number"),
                (Long) rs.getObject("recall_block_timestamp"),
                rs.getString("recall_tx_hash"),
                rs.getLong("last_indexed_block"),
                stale);
    }

    private UUID correlateCommand(DeploymentId deploymentId, ChainEvent event) {
        List<CommandCandidate> candidates = jdbcTemplate.query(
                """
                SELECT c.id, c.type, c.batch_id, c.batch_number, c.stage_id,
                       c.station_address, c.report_hash, c.cid, c.report_json
                  FROM transaction_attempts ta
                  JOIN commands c ON c.id = ta.command_id
                 WHERE lower(ta.tx_hash) = ?
                   AND c.chain_id = ? AND c.contract_address = ?
                """,
                (rs, rowNum) -> new CommandCandidate(
                        rs.getObject("id", UUID.class),
                        rs.getString("type"),
                        rs.getString("batch_id"),
                        rs.getString("batch_number"),
                        (Integer) rs.getObject("stage_id"),
                        rs.getString("station_address"),
                        rs.getString("report_hash"),
                        rs.getString("cid"),
                        rs.getString("report_json")),
                event.transactionHash().toLowerCase(Locale.ROOT),
                deploymentId.chainId(),
                deploymentId.contractAddress());
        for (CommandCandidate candidate : candidates) {
            if (matches(candidate, event)) {
                return candidate.id();
            }
        }
        if (!candidates.isEmpty()) {
            LOG.warn(
                    "chain event {} did not match command payload for tx {}",
                    event.eventType(),
                    event.transactionHash());
        }
        return null;
    }

    private boolean matches(CommandCandidate command, ChainEvent event) {
        if ("BatchCreated".equals(event.eventType())) {
            return "CREATE_BATCH".equals(command.type())
                    && equalHex(command.batchId(), event.batchId())
                    && command.batchNumber() != null
                    && command.batchNumber().equals(event.batchNumber());
        }
        if ("BatchComponentLinked".equals(event.eventType())) {
            return "LINK_COMPONENTS".equals(command.type())
                    && equalHex(command.batchId(), event.batchId())
                    && containsComponent(command.reportJson(), event.componentBatchId());
        }
        if ("BatchRecalled".equals(event.eventType())) {
            return "RECALL_BATCH".equals(command.type())
                    && equalHex(command.batchId(), event.batchId())
                    && equalHex(command.reportHash(), event.recallReasonHash())
                    && command.cid() != null
                    && command.cid().equals(event.recallReasonCid());
        }
        if (!"STAGE".equals(command.type())
                || !equalHex(command.batchId(), event.batchId())
                || command.stageId() == null
                || !command.stageId().equals(event.stageId())
                || !equalAddress(command.stationAddress(), event.stationAddress())
                || !equalHex(command.reportHash(), event.reportHash())) {
            return false;
        }
        return command.cid() == null || command.cid().equals(event.cid());
    }

    private boolean containsComponent(String reportJson, String componentBatchId) {
        if (reportJson == null || reportJson.isBlank() || componentBatchId == null) {
            return false;
        }
        try {
            JsonNode components = objectMapper.readTree(reportJson).path("componentBatchIds");
            if (!components.isArray()) {
                return false;
            }
            for (JsonNode item : components) {
                if (item.isString() && item.asString().equalsIgnoreCase(componentBatchId)) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private void updateCommandStatus(UUID commandId, ChainEvent event) {
        if (commandId == null) {
            return;
        }
        String outcome = switch (event.eventType()) {
            case "StageRejected" -> "REJECTED";
            case "TransitCheckpointRecorded" -> null;
            default -> "ACCEPTED";
        };
        jdbcTemplate.update(
                """
                UPDATE commands
                   SET status = 'CONFIRMED',
                       outcome = CAST(? AS VARCHAR),
                       failure_code = NULL,
                       retry_allowed_after = NULL,
                       retry_at = NULL,
                       lease_owner = NULL,
                       lease_until = NULL,
                       updated_at = ?,
                       version = version + 1
                 WHERE id = ?
                """,
                outcome,
                Timestamp.from(clock.instant()),
                commandId);
    }

    private void updateProjection(DeploymentId deploymentId, ChainEvent event) {
        String normalizedBatchId = event.batchId().toLowerCase(Locale.ROOT);
        String normalizedBlockHash = event.blockHash().toLowerCase(Locale.ROOT);
        if ("BatchCreated".equals(event.eventType())) {
            jdbcTemplate.update(
                    """
                    INSERT INTO batch_projections (
                        chain_id, contract_address, batch_id, batch_number,
                        next_stage, completed, last_event_block, last_event_hash)
                    VALUES (?, ?, ?, ?, 0, FALSE, ?, ?)
                    ON CONFLICT (chain_id, contract_address, batch_id) DO UPDATE
                        SET batch_number = EXCLUDED.batch_number,
                            last_event_block = EXCLUDED.last_event_block,
                            last_event_hash = EXCLUDED.last_event_hash
                    """,
                    deploymentId.chainId(),
                    deploymentId.contractAddress(),
                    normalizedBatchId,
                    event.batchNumber(),
                    event.blockNumber(),
                    normalizedBlockHash);
            return;
        }
        if ("BatchMetadataSet".equals(event.eventType())) {
            jdbcTemplate.update(
                    """
                    UPDATE batch_projections
                       SET product_type = ?,
                           dpp_metadata_hash = ?,
                           dpp_ipfs_cid = ?,
                           last_event_block = ?,
                           last_event_hash = ?
                     WHERE chain_id = ? AND contract_address = ? AND batch_id = ?
                    """,
                    event.productType(),
                    event.dppMetadataHash() == null ? null : event.dppMetadataHash().toLowerCase(Locale.ROOT),
                    event.dppIpfsCid(),
                    event.blockNumber(),
                    normalizedBlockHash,
                    deploymentId.chainId(),
                    deploymentId.contractAddress(),
                    normalizedBatchId);
            return;
        }
        if ("BatchComponentLinked".equals(event.eventType())) {
            String normalizedComponentId = event.componentBatchId().toLowerCase(Locale.ROOT);
            jdbcTemplate.update(
                    """
                    INSERT INTO batch_components (
                        chain_id, contract_address, parent_batch_id, component_batch_id,
                        block_number, block_timestamp, transaction_index, log_index,
                        transaction_hash, block_hash)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (chain_id, contract_address, parent_batch_id, component_batch_id) DO UPDATE
                        SET block_number = EXCLUDED.block_number,
                            block_timestamp = EXCLUDED.block_timestamp,
                            transaction_index = EXCLUDED.transaction_index,
                            log_index = EXCLUDED.log_index,
                            transaction_hash = EXCLUDED.transaction_hash,
                            block_hash = EXCLUDED.block_hash
                    """,
                    deploymentId.chainId(),
                    deploymentId.contractAddress(),
                    normalizedBatchId,
                    normalizedComponentId,
                    event.blockNumber(),
                    event.blockTimestamp(),
                    event.transactionIndex(),
                    event.logIndex(),
                    event.transactionHash().toLowerCase(Locale.ROOT),
                    normalizedBlockHash);
            jdbcTemplate.update(
                    """
                    UPDATE batch_projections
                       SET last_event_block = ?, last_event_hash = ?
                     WHERE chain_id = ? AND contract_address = ? AND batch_id = ?
                    """,
                    event.blockNumber(),
                    normalizedBlockHash,
                    deploymentId.chainId(),
                    deploymentId.contractAddress(),
                    normalizedBatchId);
            return;
        }
        if ("BatchRecalled".equals(event.eventType())) {
            jdbcTemplate.update(
                    """
                    UPDATE batch_projections
                       SET recalled = TRUE,
                           recall_reason_hash = ?,
                           recall_reason_cid = ?,
                           recall_block_number = ?,
                           recall_block_timestamp = ?,
                           recall_tx_hash = ?,
                           last_event_block = ?,
                           last_event_hash = ?
                     WHERE chain_id = ? AND contract_address = ? AND batch_id = ?
                    """,
                    event.recallReasonHash().toLowerCase(Locale.ROOT),
                    event.recallReasonCid(),
                    event.blockNumber(),
                    event.blockTimestamp(),
                    event.transactionHash().toLowerCase(Locale.ROOT),
                    event.blockNumber(),
                    normalizedBlockHash,
                    deploymentId.chainId(),
                    deploymentId.contractAddress(),
                    normalizedBatchId);
            return;
        }
        String outcome = switch (event.eventType()) {
            case "StageCompleted" -> "COMPLETED";
            case "StageRejected" -> "REJECTED";
            case "TransitCheckpointRecorded" -> "IN_TRANSIT";
            default -> null;
        };
        if (outcome != null) {
            String normalizedQaOperator = null;
            if ("COMPLETED".equals(outcome)
                    && event.qaOperator() != null
                    && !ZERO_ADDRESS.equalsIgnoreCase(event.qaOperator())) {
                normalizedQaOperator = event.qaOperator().toLowerCase(Locale.ROOT);
            }
            jdbcTemplate.update(
                    """
                    INSERT INTO stage_projections (
                        chain_id, contract_address, batch_id, stage_id, report_hash, outcome,
                        station_address, qa_operator, cid, transaction_hash, transaction_index,
                        log_index, block_number, block_timestamp, block_hash)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (chain_id, contract_address, block_hash, log_index)
                    DO UPDATE SET batch_id = EXCLUDED.batch_id,
                                  stage_id = EXCLUDED.stage_id,
                                  report_hash = EXCLUDED.report_hash,
                                  outcome = EXCLUDED.outcome,
                                  station_address = EXCLUDED.station_address,
                                  qa_operator = EXCLUDED.qa_operator,
                                  cid = EXCLUDED.cid,
                                  transaction_hash = EXCLUDED.transaction_hash,
                                  transaction_index = EXCLUDED.transaction_index,
                                  block_number = EXCLUDED.block_number,
                                  block_timestamp = EXCLUDED.block_timestamp
                    """,
                    deploymentId.chainId(),
                    deploymentId.contractAddress(),
                    normalizedBatchId,
                    event.stageId(),
                    event.reportHash().toLowerCase(Locale.ROOT),
                    outcome,
                    event.stationAddress().toLowerCase(Locale.ROOT),
                    normalizedQaOperator,
                    event.cid(),
                    event.transactionHash().toLowerCase(Locale.ROOT),
                    event.transactionIndex(),
                    event.logIndex(),
                    event.blockNumber(),
                    event.blockTimestamp(),
                    normalizedBlockHash);
        }
        if ("StageCompleted".equals(event.eventType())) {
            int nextStage = event.stageId() + 1;
            jdbcTemplate.update(
                    """
                    UPDATE batch_projections
                       SET next_stage = GREATEST(next_stage, ?),
                           completed = GREATEST(next_stage, ?) >= 5,
                           last_event_block = ?,
                           last_event_hash = ?
                     WHERE chain_id = ? AND contract_address = ? AND batch_id = ?
                    """,
                    nextStage,
                    nextStage,
                    event.blockNumber(),
                    normalizedBlockHash,
                    deploymentId.chainId(),
                    deploymentId.contractAddress(),
                    normalizedBatchId);
        } else if ("StageRejected".equals(event.eventType())
                || "TransitCheckpointRecorded".equals(event.eventType())) {
            jdbcTemplate.update(
                    """
                    UPDATE batch_projections
                       SET last_event_block = ?, last_event_hash = ?
                     WHERE chain_id = ? AND contract_address = ? AND batch_id = ?
                    """,
                    event.blockNumber(),
                    normalizedBlockHash,
                    deploymentId.chainId(),
                    deploymentId.contractAddress(),
                    normalizedBatchId);
        }
    }

    private ChainEvent storedEvent(ResultSet rs) throws SQLException {
        String payload = rs.getString("payload");
        JsonNode fields;
        try {
            fields = objectMapper.readTree(payload);
        } catch (JacksonException exception) {
            throw new IllegalStateException("stored chain event payload is invalid", exception);
        }
        JsonNode stage = fields.path("stageId");
        return new ChainEvent(
                rs.getString("event_type"),
                rs.getLong("block_number"),
                rs.getString("block_hash"),
                rs.getLong("block_timestamp"),
                rs.getLong("transaction_index"),
                rs.getLong("log_index"),
                rs.getString("transaction_hash"),
                rs.getString("batch_id"),
                text(fields, "batchNumber"),
                stage.isNumber() ? stage.intValue() : null,
                text(fields, "stationAddress"),
                text(fields, "qaOperator"),
                text(fields, "reportHash"),
                text(fields, "cid"),
                text(fields, "productType"),
                text(fields, "dppMetadataHash"),
                text(fields, "dppIpfsCid"),
                text(fields, "componentBatchId"),
                text(fields, "recallReasonHash"),
                text(fields, "recallReasonCid"),
                payload);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isString() ? value.asString() : null;
    }

    private static boolean equalHex(String left, String right) {
        return left != null && right != null && left.equalsIgnoreCase(right);
    }

    private static boolean equalAddress(String left, String right) {
        return left != null && right != null && left.equalsIgnoreCase(right);
    }

    private record CommandCandidate(
            UUID id,
            String type,
            String batchId,
            String batchNumber,
            Integer stageId,
            String stationAddress,
            String reportHash,
            String cid,
            String reportJson) {
    }
}
