package pl.pz.supplyblockchain.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pl.pz.supplyblockchain.application.ports.QaCandidateRecord;
import pl.pz.supplyblockchain.application.ports.QaCandidateRepository;
import pl.pz.supplyblockchain.domain.CommandOutcome;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.StageCommand;

/**
 * Deployment-scoped read model for QA candidates. The batch number is derived from the matching
 * CREATE_BATCH command because STAGE rows do not store it.
 */
@Repository
public class JdbcQaCandidateRepository implements QaCandidateRepository {

    private static final String COLUMNS = """
            SELECT c.id,
                   c.type,
                   c.owner_address,
                   c.batch_id,
                   b.batch_number,
                   c.stage_id,
                   c.station_address,
                   c.station_certificate_id,
                   c.report_hash,
                   c.signed_payload_digest,
                   c.deadline,
                   c.qa_passed,
                   c.status,
                   c.outcome,
                   c.cid,
                   c.failure_code,
                   c.retry_at,
                   c.retry_allowed_after,
                   c.created_at,
                   c.updated_at,
                   c.report_json
              FROM commands c
              CROSS JOIN LATERAL (
                  SELECT COALESCE(c.batch_number, (
                      SELECT cb.batch_number
                        FROM commands cb
                       WHERE cb.chain_id = c.chain_id
                         AND cb.contract_address = c.contract_address
                         AND cb.type = 'CREATE_BATCH'
                         AND cb.batch_id = c.batch_id
                       ORDER BY cb.created_at DESC
                       LIMIT 1)) AS batch_number
              ) b
             WHERE c.chain_id = ?
               AND c.contract_address = ?
               AND c.type = 'STAGE'
               AND c.status = 'WAITING_FOR_QA'
               AND c.stage_id = 2
               AND c.qa_passed = TRUE
               AND b.batch_number IS NOT NULL
               AND b.batch_number <> ''
            """;

    private static final String ORDER_AND_LIMIT = """
             ORDER BY c.created_at, c.id
             LIMIT ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcQaCandidateRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public List<QaCandidateRecord> findWaiting(
            DeploymentId deploymentId, Instant afterCreatedAt, UUID afterId, int limit) {
        List<Object> parameters = new ArrayList<>();
        parameters.add(deploymentId.chainId());
        parameters.add(deploymentId.contractAddress());
        StringBuilder sql = new StringBuilder(COLUMNS);
        if (afterCreatedAt != null && afterId != null) {
            sql.append("   AND (c.created_at, c.id) > (?, ?)\n");
            parameters.add(Timestamp.from(afterCreatedAt));
            parameters.add(afterId);
        }
        sql.append(ORDER_AND_LIMIT);
        parameters.add(limit);
        return jdbcTemplate.query(sql.toString(), this::map, parameters.toArray());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<QaCandidateRecord> findWaitingById(
            DeploymentId deploymentId, UUID commandId) {
        return jdbcTemplate.query(
                        COLUMNS + "   AND c.id = ?\n",
                        this::map,
                        deploymentId.chainId(),
                        deploymentId.contractAddress(),
                        commandId)
                .stream()
                .findFirst();
    }

    private QaCandidateRecord map(ResultSet rs, int rowNumber) throws SQLException {
        StageCommand command = new StageCommand(
                rs.getObject("id", UUID.class),
                CommandType.valueOf(rs.getString("type")),
                rs.getString("owner_address"),
                rs.getString("batch_id"),
                rs.getString("batch_number"),
                rs.getObject("stage_id", Integer.class),
                rs.getString("station_address"),
                rs.getString("station_certificate_id"),
                rs.getString("report_hash"),
                rs.getString("signed_payload_digest"),
                rs.getObject("deadline", Long.class),
                rs.getObject("qa_passed", Boolean.class),
                CommandStatus.valueOf(rs.getString("status")),
                outcome(rs.getString("outcome")),
                rs.getString("cid"),
                rs.getString("failure_code"),
                instant(rs.getTimestamp("retry_at")),
                rs.getObject("retry_allowed_after", Long.class),
                instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("updated_at")));
        return new QaCandidateRecord(command, command.batchNumber(), rs.getString("report_json"));
    }

    private static CommandOutcome outcome(String value) {
        return value == null ? null : CommandOutcome.valueOf(value);
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
