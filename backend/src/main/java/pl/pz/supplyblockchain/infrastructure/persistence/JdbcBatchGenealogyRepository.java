package pl.pz.supplyblockchain.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pl.pz.supplyblockchain.application.ports.BatchGenealogyEntry;
import pl.pz.supplyblockchain.application.ports.BatchGenealogyRepository;
import pl.pz.supplyblockchain.application.ports.ComponentLink;
import pl.pz.supplyblockchain.application.ports.HistoryCursorPosition;
import pl.pz.supplyblockchain.application.ports.ImpactedBatchEntry;
import pl.pz.supplyblockchain.application.ports.RecalledComponentEntry;
import pl.pz.supplyblockchain.domain.DeploymentId;

/**
 * Deployment-scoped public read model for component genealogy ({@code batch_components}) and
 * recursive Instant Recall queries ({@code WITH RECURSIVE}). Never accesses private commands,
 * certificates, approvals, QA candidates or signatures.
 */
@Repository
public class JdbcBatchGenealogyRepository implements BatchGenealogyRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcBatchGenealogyRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsComponentCursor(
            DeploymentId deploymentId, String parentBatchId, HistoryCursorPosition cursor) {
        return existsLinkCursor(deploymentId, "parent_batch_id", parentBatchId, cursor);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsUsedInCursor(
            DeploymentId deploymentId, String componentBatchId, HistoryCursorPosition cursor) {
        return existsLinkCursor(deploymentId, "component_batch_id", componentBatchId, cursor);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BatchGenealogyEntry> findComponents(
            DeploymentId deploymentId,
            String parentBatchId,
            String productTypeFilter,
            HistoryCursorPosition after,
            int limit) {
        return findLinks(
                deploymentId,
                "bc.parent_batch_id",
                "bc.component_batch_id",
                parentBatchId,
                productTypeFilter,
                after,
                limit);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BatchGenealogyEntry> findUsedIn(
            DeploymentId deploymentId,
            String componentBatchId,
            String productTypeFilter,
            HistoryCursorPosition after,
            int limit) {
        return findLinks(
                deploymentId,
                "bc.component_batch_id",
                "bc.parent_batch_id",
                componentBatchId,
                productTypeFilter,
                after,
                limit);
    }

    @Override
    @Transactional(readOnly = true)
    public List<RecalledComponentEntry> findRecalledComponents(
            DeploymentId deploymentId, String batchId) {
        return jdbcTemplate.query(
                """
                WITH RECURSIVE tree AS (
                    SELECT bc.component_batch_id AS batch_id,
                           1 AS depth,
                           ARRAY[bc.parent_batch_id, bc.component_batch_id]::VARCHAR[] AS visited
                      FROM batch_components bc
                     WHERE bc.chain_id = ?
                       AND bc.contract_address = ?
                       AND bc.parent_batch_id = ?
                    UNION ALL
                    SELECT bc.component_batch_id AS batch_id,
                           t.depth + 1 AS depth,
                           t.visited || bc.component_batch_id
                      FROM batch_components bc
                      JOIN tree t ON bc.parent_batch_id = t.batch_id
                     WHERE bc.chain_id = ?
                       AND bc.contract_address = ?
                       AND NOT (bc.component_batch_id = ANY(t.visited))
                       AND t.depth < 32
                ),
                min_depth AS (
                    SELECT batch_id, MIN(depth) AS depth
                      FROM tree
                     GROUP BY batch_id
                )
                SELECT md.depth,
                       p.batch_id,
                       p.batch_number,
                       p.product_type,
                       p.recall_reason_hash,
                       p.recall_reason_cid,
                       p.recall_block_number,
                       p.recall_block_timestamp,
                       p.recall_tx_hash
                  FROM min_depth md
                  JOIN batch_projections p
                    ON p.chain_id = ?
                   AND p.contract_address = ?
                   AND p.batch_id = md.batch_id
                 WHERE p.recalled = TRUE
                 ORDER BY md.depth ASC, p.batch_number ASC
                """,
                (rs, rowNum) -> new RecalledComponentEntry(
                        rs.getInt("depth"),
                        rs.getString("batch_id").toLowerCase(Locale.ROOT),
                        rs.getString("batch_number"),
                        rs.getString("product_type"),
                        rs.getString("recall_reason_hash"),
                        rs.getString("recall_reason_cid"),
                        (Long) rs.getObject("recall_block_number"),
                        (Long) rs.getObject("recall_block_timestamp"),
                        rs.getString("recall_tx_hash")),
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                batchId,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                deploymentId.chainId(),
                deploymentId.contractAddress());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ImpactedBatchEntry> findImpactedBatches(DeploymentId deploymentId, String batchId) {
        return jdbcTemplate.query(
                """
                WITH RECURSIVE ancestors AS (
                    SELECT bc.parent_batch_id AS batch_id,
                           1 AS depth,
                           ARRAY[bc.component_batch_id, bc.parent_batch_id]::VARCHAR[] AS visited
                      FROM batch_components bc
                     WHERE bc.chain_id = ?
                       AND bc.contract_address = ?
                       AND bc.component_batch_id = ?
                    UNION ALL
                    SELECT bc.parent_batch_id AS batch_id,
                           a.depth + 1 AS depth,
                           a.visited || bc.parent_batch_id
                      FROM batch_components bc
                      JOIN ancestors a ON bc.component_batch_id = a.batch_id
                     WHERE bc.chain_id = ?
                       AND bc.contract_address = ?
                       AND NOT (bc.parent_batch_id = ANY(a.visited))
                       AND a.depth < 32
                ),
                min_depth AS (
                    SELECT batch_id, MIN(depth) AS depth
                      FROM ancestors
                     GROUP BY batch_id
                )
                SELECT md.depth,
                       p.batch_id,
                       p.batch_number,
                       p.product_type,
                       p.completed,
                       p.recalled,
                       ls.stage_id AS last_stage_id,
                       ls.outcome AS last_outcome,
                       ls.cid AS last_cid,
                       ls.block_timestamp AS last_block_timestamp
                  FROM min_depth md
                  JOIN batch_projections p
                    ON p.chain_id = ?
                   AND p.contract_address = ?
                   AND p.batch_id = md.batch_id
                  LEFT JOIN LATERAL (
                      SELECT sp.stage_id, sp.outcome, sp.cid, sp.block_timestamp
                        FROM stage_projections sp
                       WHERE sp.chain_id = p.chain_id
                         AND sp.contract_address = p.contract_address
                         AND sp.batch_id = p.batch_id
                       ORDER BY sp.block_number DESC, sp.transaction_index DESC, sp.log_index DESC
                       LIMIT 1
                  ) ls ON TRUE
                 ORDER BY md.depth ASC, p.batch_number ASC
                """,
                (rs, rowNum) -> new ImpactedBatchEntry(
                        rs.getInt("depth"),
                        rs.getString("batch_id").toLowerCase(Locale.ROOT),
                        rs.getString("batch_number"),
                        rs.getString("product_type"),
                        rs.getBoolean("completed"),
                        rs.getBoolean("recalled"),
                        (Integer) rs.getObject("last_stage_id"),
                        rs.getString("last_outcome"),
                        rs.getString("last_cid"),
                        (Long) rs.getObject("last_block_timestamp")),
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                batchId,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                deploymentId.chainId(),
                deploymentId.contractAddress());
    }

    private boolean existsLinkCursor(
            DeploymentId deploymentId, String filterColumn, String batchId, HistoryCursorPosition cursor) {
        List<Integer> rows = jdbcTemplate.query(
                """
                SELECT 1
                  FROM batch_components
                 WHERE chain_id = ?
                   AND contract_address = ?
                   AND %s = ?
                   AND block_number = ?
                   AND transaction_index = ?
                   AND log_index = ?
                   AND lower(block_hash) = ?
                 LIMIT 1
                """.formatted(filterColumn),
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

    private List<BatchGenealogyEntry> findLinks(
            DeploymentId deploymentId,
            String filterColumn,
            String joinColumn,
            String batchId,
            String productTypeFilter,
            HistoryCursorPosition after,
            int limit) {
        StringBuilder sql = new StringBuilder(
                """
                SELECT p.batch_id, p.batch_number, p.product_type, p.completed, p.recalled,
                       bc.transaction_hash, bc.block_number, bc.block_hash, bc.block_timestamp,
                       bc.transaction_index, bc.log_index
                  FROM batch_components bc
                  JOIN batch_projections p
                    ON p.chain_id = bc.chain_id
                   AND p.contract_address = bc.contract_address
                   AND p.batch_id = %s
                 WHERE bc.chain_id = ?
                   AND bc.contract_address = ?
                   AND %s = ?
                """.formatted(joinColumn, filterColumn));
        List<Object> params = new ArrayList<>();
        params.add(deploymentId.chainId());
        params.add(deploymentId.contractAddress());
        params.add(batchId);
        if (productTypeFilter != null && !productTypeFilter.isBlank()) {
            sql.append(" AND p.product_type = ?");
            params.add(productTypeFilter.trim().toUpperCase(Locale.ROOT));
        }
        if (after != null) {
            sql.append(" AND (bc.block_number, bc.transaction_index, bc.log_index) > (?, ?, ?)");
            params.add(after.blockNumber());
            params.add(after.transactionIndex());
            params.add(after.logIndex());
        }
        sql.append(" ORDER BY bc.block_number ASC, bc.transaction_index ASC, bc.log_index ASC LIMIT ?");
        params.add(limit);
        return jdbcTemplate.query(sql.toString(), (rs, rowNum) -> mapEntry(rs), params.toArray());
    }

    private static BatchGenealogyEntry mapEntry(ResultSet rs) throws SQLException {
        return new BatchGenealogyEntry(
                rs.getString("batch_id").toLowerCase(Locale.ROOT),
                rs.getString("batch_number"),
                rs.getString("product_type"),
                rs.getBoolean("completed"),
                rs.getBoolean("recalled"),
                rs.getString("transaction_hash").toLowerCase(Locale.ROOT),
                rs.getLong("block_number"),
                rs.getString("block_hash").toLowerCase(Locale.ROOT),
                rs.getLong("block_timestamp"),
                rs.getLong("transaction_index"),
                rs.getLong("log_index"));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isComponentLinked(
            DeploymentId deploymentId, String parentBatchId, String componentBatchId) {
        Boolean linked = jdbcTemplate.queryForObject(
                """
                SELECT EXISTS (
                    SELECT 1 FROM batch_components
                     WHERE chain_id = ? AND contract_address = ?
                       AND parent_batch_id = ? AND component_batch_id = ?)
                """,
                Boolean.class,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                parentBatchId,
                componentBatchId);
        return Boolean.TRUE.equals(linked);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean wouldCreateCycle(
            DeploymentId deploymentId, String parentBatchId, String componentBatchId) {
        Boolean cycle = jdbcTemplate.queryForObject(
                """
                WITH RECURSIVE reach(batch_id, visited) AS (
                    SELECT bc.component_batch_id,
                           ARRAY[?::VARCHAR, bc.component_batch_id]::VARCHAR[]
                      FROM batch_components bc
                     WHERE bc.chain_id = ? AND bc.contract_address = ?
                       AND bc.parent_batch_id = ?
                    UNION ALL
                    SELECT bc.component_batch_id,
                           r.visited || bc.component_batch_id
                      FROM batch_components bc
                      JOIN reach r ON bc.parent_batch_id = r.batch_id
                     WHERE bc.chain_id = ? AND bc.contract_address = ?
                       AND NOT (bc.component_batch_id = ANY(r.visited))
                )
                SELECT EXISTS (SELECT 1 FROM reach WHERE batch_id = ?)
                """,
                Boolean.class,
                componentBatchId,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                componentBatchId,
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                parentBatchId);
        return Boolean.TRUE.equals(cycle);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ComponentLink> findAllComponentLinks(DeploymentId deploymentId) {
        return jdbcTemplate.query(
                """
                SELECT parent_batch_id, component_batch_id
                  FROM batch_components
                 WHERE chain_id = ? AND contract_address = ?
                """,
                (rs, rowNum) -> new ComponentLink(
                        rs.getString("parent_batch_id").toLowerCase(Locale.ROOT),
                        rs.getString("component_batch_id").toLowerCase(Locale.ROOT)),
                deploymentId.chainId(),
                deploymentId.contractAddress());
    }
}
