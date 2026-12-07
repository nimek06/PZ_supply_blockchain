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

/**
 * Deployment-scoped public read model for canonical stage projections of a batch. Queries only
 * {@code stage_projections} (rebuilt atomically from canonical chain events) and never touches
 * private commands, certificates, approvals, QA candidates or signatures.
 */
@Repository
public class JdbcBatchHistoryRepository implements BatchHistoryRepository {

    private static final String ZERO_ADDRESS = "0x0000000000000000000000000000000000000000";

    private final JdbcTemplate jdbcTemplate;

    public JdbcBatchHistoryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsCanonicalCursor(
            DeploymentId deploymentId, String batchId, HistoryCursorPosition cursor) {
        List<Integer> rows = jdbcTemplate.query(
                """
                SELECT 1
                  FROM stage_projections
                 WHERE chain_id = ?
                   AND contract_address = ?
                   AND batch_id = ?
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
                SELECT stage_id, outcome, report_hash, cid, station_address, qa_operator,
                       transaction_hash, block_number, block_hash, block_timestamp,
                       transaction_index, log_index
                  FROM stage_projections
                 WHERE chain_id = ?
                   AND contract_address = ?
                   AND batch_id = ?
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

    private static StageHistoryEntry mapRow(ResultSet rs) throws SQLException {
        String outcome = rs.getString("outcome");
        String qaOperator = null;
        if ("COMPLETED".equals(outcome)) {
            String rawQa = rs.getString("qa_operator");
            if (rawQa != null && !rawQa.isBlank() && !ZERO_ADDRESS.equalsIgnoreCase(rawQa)) {
                qaOperator = rawQa.toLowerCase(Locale.ROOT);
            }
        }
        return new StageHistoryEntry(
                rs.getInt("stage_id"),
                outcome,
                rs.getString("report_hash").toLowerCase(Locale.ROOT),
                rs.getString("cid"),
                rs.getString("station_address").toLowerCase(Locale.ROOT),
                qaOperator,
                rs.getString("transaction_hash").toLowerCase(Locale.ROOT),
                rs.getLong("block_number"),
                rs.getString("block_hash").toLowerCase(Locale.ROOT),
                rs.getLong("block_timestamp"),
                rs.getLong("transaction_index"),
                rs.getLong("log_index"));
    }
}
