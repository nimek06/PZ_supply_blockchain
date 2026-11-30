package pl.pz.supplyblockchain.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pl.pz.supplyblockchain.application.ports.BatchHistoryRepository;
import pl.pz.supplyblockchain.application.ports.HistoryCursorPosition;
import pl.pz.supplyblockchain.application.ports.StageHistoryEntry;
import pl.pz.supplyblockchain.domain.DeploymentId;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Deployment-scoped public read model for canonical stage events of a batch. Reads only
 * confirmed canonical chain events and never touches private commands or signatures.
 */
@Repository
public class JdbcBatchHistoryRepository implements BatchHistoryRepository {

    private static final String ZERO_ADDRESS = "0x0000000000000000000000000000000000000000";

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public JdbcBatchHistoryRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsCanonicalCursor(
            DeploymentId deploymentId, String batchId, HistoryCursorPosition cursor) {
        List<Integer> rows = jdbcTemplate.query(
                """
                SELECT 1
                  FROM chain_events
                 WHERE chain_id = ?
                   AND contract_address = ?
                   AND batch_id = ?
                   AND canonical
                   AND event_type IN ('StageCompleted', 'StageRejected')
                   AND block_number = ?
                   AND transaction_index = ?
                   AND log_index = ?
                   AND lower(block_hash) = ?
                 LIMIT 1
                """,
                (rs, rowNum) -> rs.getInt(1),
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                batchId,
                cursor.blockNumber(),
                cursor.transactionIndex(),
                cursor.logIndex(),
                cursor.blockHash().toLowerCase(Locale.ROOT));
        return !rows.isEmpty();
    }

    @Override
    @Transactional(readOnly = true)
    public List<StageHistoryEntry> findCanonicalStageEvents(
            DeploymentId deploymentId, String batchId, HistoryCursorPosition after, int limit) {
        StringBuilder sql = new StringBuilder(
                """
                SELECT event_type, block_number, block_hash, transaction_index, log_index,
                       transaction_hash, payload::text AS payload
                  FROM chain_events
                 WHERE chain_id = ?
                   AND contract_address = ?
                   AND batch_id = ?
                   AND canonical
                   AND event_type IN ('StageCompleted', 'StageRejected')
                """);
        List<Object> params = new ArrayList<>();
        params.add(deploymentId.chainId());
        params.add(deploymentId.contractAddress());
        params.add(batchId);
        if (after != null) {
            sql.append(" AND (block_number, transaction_index, log_index) > (?, ?, ?)");
            params.add(after.blockNumber());
            params.add(after.transactionIndex());
            params.add(after.logIndex());
        }
        sql.append(" ORDER BY block_number ASC, transaction_index ASC, log_index ASC LIMIT ?");
        params.add(limit);

        return jdbcTemplate.query(sql.toString(), (rs, rowNum) -> mapRow(rs), params.toArray());
    }

    private StageHistoryEntry mapRow(ResultSet rs) throws SQLException {
        String eventType = rs.getString("event_type");
        String outcome = switch (eventType) {
            case "StageCompleted" -> "COMPLETED";
            case "StageRejected" -> "REJECTED";
            default -> throw new IllegalStateException("unexpected stage history event type: " + eventType);
        };
        JsonNode payload = parsePayload(rs.getString("payload"));
        JsonNode stageNode = payload.path("stageId");
        if (!stageNode.isNumber()) {
            throw new IllegalStateException("stored stage event is missing stageId");
        }
        String qaOperator = null;
        if ("COMPLETED".equals(outcome)) {
            String rawQa = optionalText(payload, "qaOperator");
            if (rawQa != null && !ZERO_ADDRESS.equalsIgnoreCase(rawQa)) {
                qaOperator = rawQa.toLowerCase(Locale.ROOT);
            }
        }
        return new StageHistoryEntry(
                stageNode.intValue(),
                outcome,
                requiredText(payload, "reportHash").toLowerCase(Locale.ROOT),
                requiredText(payload, "cid"),
                requiredText(payload, "stationAddress").toLowerCase(Locale.ROOT),
                qaOperator,
                rs.getString("transaction_hash").toLowerCase(Locale.ROOT),
                rs.getLong("block_number"),
                rs.getString("block_hash").toLowerCase(Locale.ROOT),
                rs.getLong("transaction_index"),
                rs.getLong("log_index"));
    }

    private JsonNode parsePayload(String payload) {
        try {
            return objectMapper.readTree(payload);
        } catch (JacksonException exception) {
            throw new IllegalStateException("stored chain event payload is invalid", exception);
        }
    }

    private static String requiredText(JsonNode node, String field) {
        String value = optionalText(node, field);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("stored stage event is missing " + field);
        }
        return value;
    }

    private static String optionalText(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isString() ? value.asString() : null;
    }
}
