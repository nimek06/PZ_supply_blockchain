package pl.pz.supplyblockchain.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import pl.pz.supplyblockchain.application.ports.QaCandidateRecord;
import pl.pz.supplyblockchain.application.ports.QaCandidateRepository;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.DeploymentId;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class QaCandidateRepositoryIT {

    private static final String CONTRACT = "0x5fbdb2315678afecb367f032d93f642f64180aa3";
    private static final String STATION = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final String REPORT_TEMPLATE = """
            {"schemaVersion":1,"batchId":"%s","stageId":2,
             "stationAddress":"%s","timestamp":1800000000,
             "measurements":{"inspectedUnits":1,"defectsFound":0,
                             "checklistItemsTotal":5,"checklistItemsPassed":5},
             "qaPassed":true}
            """;

    @Autowired
    private QaCandidateRepository repository;

    @Autowired
    private ChainProperties chainProperties;

    @Autowired
    private JdbcTemplate jdbc;

    private int sequence;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM qa_approvals");
        jdbc.update("DELETE FROM transaction_attempts");
        jdbc.update("DELETE FROM commands");
        sequence = 0;
    }

    @Test
    void waitingCandidatesAreOrderedFilteredAndCarryTheDerivedBatchNumber() {
        Candidate first = insertStage(2, "WAITING_FOR_QA", true, "2026-01-01T12:00:00Z");
        Candidate second = insertStage(2, "WAITING_FOR_QA", true, "2026-01-01T12:01:00Z");
        insertStage(2, "WAITING_FOR_QA", false, "2026-01-01T12:02:00Z");
        insertStage(1, "WAITING_FOR_QA", true, "2026-01-01T12:03:00Z");
        insertStage(2, "READY_TO_SUBMIT", true, "2026-01-01T12:04:00Z");

        List<QaCandidateRecord> rows = repository.findWaiting(
                chainProperties.deploymentId(), null, null, 50);

        assertThat(rows).extracting(record -> record.command().id())
                .containsExactly(first.id(), second.id());
        assertThat(rows.get(0).batchNumber()).isEqualTo(first.batchNumber());
        assertThat(rows.get(1).batchNumber()).isEqualTo(second.batchNumber());
        assertThat(rows).allSatisfy(
                record -> assertThat(record.reportJson()).contains("\"stageId\":2"));
    }

    @Test
    void keysetPaginationUsesCreatedAtAndIdWithoutSkippingRows() {
        Candidate first = insertStage(2, "WAITING_FOR_QA", true, "2026-01-01T12:00:00Z");
        Candidate second = insertStage(2, "WAITING_FOR_QA", true, "2026-01-01T12:01:00Z");
        Candidate third = insertStage(2, "WAITING_FOR_QA", true, "2026-01-01T12:02:00Z");

        List<QaCandidateRecord> page = repository.findWaiting(
                chainProperties.deploymentId(), null, null, 2);
        assertThat(page).extracting(record -> record.command().id())
                .containsExactly(first.id(), second.id());

        QaCandidateRecord last = page.getLast();
        List<QaCandidateRecord> next = repository.findWaiting(
                chainProperties.deploymentId(),
                last.command().createdAt(),
                last.command().id(),
                2);
        assertThat(next).extracting(record -> record.command().id())
                .containsExactly(third.id());
    }

    @Test
    void detailReturnsTheStoredReportAndIsDeploymentScoped() {
        Candidate candidate = insertStage(2, "WAITING_FOR_QA", true, "2026-01-01T12:00:00Z");

        QaCandidateRecord record = repository
                .findWaitingById(chainProperties.deploymentId(), candidate.id())
                .orElseThrow();

        assertThat(record.command().id()).isEqualTo(candidate.id());
        assertThat(record.batchNumber()).isEqualTo(candidate.batchNumber());
        assertThat(record.reportJson()).isEqualTo(candidate.report());

        assertThat(repository.findWaitingById(
                        new DeploymentId(80002, "0x0000000000000000000000000000000000000001"),
                        candidate.id()))
                .isEmpty();
    }

    @Test
    void candidateWithoutCreateBatchRowIsExcludedInsteadOfFailingThePage() {
        Candidate valid = insertStage(2, "WAITING_FOR_QA", true, "2026-01-01T12:00:00Z");
        Candidate orphan = insertStage(
                2, "WAITING_FOR_QA", true, "2026-01-01T12:01:00Z", false);

        List<QaCandidateRecord> rows = repository.findWaiting(
                chainProperties.deploymentId(), null, null, 50);

        assertThat(rows).extracting(record -> record.command().id())
                .containsExactly(valid.id());
        assertThat(repository.findWaitingById(
                        chainProperties.deploymentId(), orphan.id()))
                .isEmpty();
    }

    private Candidate insertStage(
            int stageId, String status, boolean qaPassed, String createdAt) {
        return insertStage(stageId, status, qaPassed, createdAt, true);
    }

    private Candidate insertStage(
            int stageId, String status, boolean qaPassed, String createdAt,
            boolean withCreateBatch) {
        sequence++;
        String batchId = "0x" + String.format("%064x", sequence);
        String batchNumber = "B-2026-%04d".formatted(sequence);
        String report = REPORT_TEMPLATE.formatted(batchId, STATION);
        if (withCreateBatch) {
            insertCreateBatch(batchId, batchNumber);
        }

        UUID id = UUID.randomUUID();
        Instant created = Instant.parse(createdAt);
        jdbc.update("""
                INSERT INTO commands (
                    id, chain_id, contract_address, type, owner_address, batch_id, stage_id,
                    station_address, station_certificate_id, report_hash, report_json,
                    station_signature, signed_payload_digest, deadline, qa_passed, status,
                    cid, version, created_at, updated_at)
                VALUES (?, 31337, ?, 'STAGE', ?, ?, ?, ?, ?, ?, ?, '0xsig', ?, 1800000600,
                        ?, ?, 'bafy-test', 0, ?, ?)
                """,
                id,
                CONTRACT,
                STATION,
                batchId,
                stageId,
                STATION,
                "0xd6337752b30f2464c72077439190dafc2d68d9f20fe3bdf436d6e9b2c1c3fd3e",
                "0x" + id.toString().replace("-", "") + "22",
                report,
                "0x" + id.toString().replace("-", "") + "11",
                qaPassed,
                status,
                Timestamp.from(created),
                Timestamp.from(created));
        return new Candidate(id, batchNumber, report);
    }

    private void insertCreateBatch(String batchId, String batchNumber) {
        jdbc.update("""
                INSERT INTO commands (
                    id, chain_id, contract_address, type, owner_address, batch_id, batch_number,
                    qa_passed, status, version, created_at, updated_at)
                VALUES (?, 31337, ?, 'CREATE_BATCH', ?, ?, ?, FALSE, 'CONFIRMED', 0, ?, ?)
                """,
                UUID.randomUUID(),
                CONTRACT,
                STATION,
                batchId,
                batchNumber,
                Timestamp.from(Instant.parse("2026-01-01T11:00:00Z")),
                Timestamp.from(Instant.parse("2026-01-01T11:00:00Z")));
    }

    private record Candidate(UUID id, String batchNumber, String report) {
    }
}
