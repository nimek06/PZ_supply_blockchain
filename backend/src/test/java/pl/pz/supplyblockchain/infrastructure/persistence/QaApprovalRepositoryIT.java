package pl.pz.supplyblockchain.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import pl.pz.supplyblockchain.application.ports.QaApprovalRepository;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.QaApproval;
import pl.pz.supplyblockchain.domain.QaApprovalStatus;
import pl.pz.supplyblockchain.domain.StageCommand;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class QaApprovalRepositoryIT {

    private static final String CONTRACT = "0x5fbdb2315678afecb367f032d93f642f64180aa3";
    private static final String STATION = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final String QA = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private static final String OTHER_QA = "0x0000000000000000000000000000000000000001";
    private static final long NOW = 1800000000L;
    private static final long DEADLINE = 1800000600L;

    @Autowired
    private QaApprovalRepository repository;

    @Autowired
    private ChainProperties chainProperties;

    @Autowired
    private JdbcTemplate jdbc;

    private ExecutorService executor;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM qa_approvals");
        jdbc.update("DELETE FROM transaction_attempts");
        jdbc.update("DELETE FROM commands");
    }

    @AfterEach
    void stopExecutor() throws InterruptedException {
        if (executor != null) {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void approvalAndReadyTransitionAreAtomicAndRetryStaysIdempotentAfterProgress() {
        UUID commandId = insertWaitingCommand();
        QaApproval approval = approval(commandId, QA, DEADLINE, "0x01");

        StageCommand ready = repository.savePendingAndMarkReady(
                approval, chainProperties.deploymentId(), NOW);

        assertThat(ready.status()).isEqualTo(CommandStatus.READY_TO_SUBMIT);
        assertThat(count("qa_approvals")).isOne();
        jdbc.update("UPDATE commands SET status = 'SUBMITTED' WHERE id = ?", commandId);

        StageCommand replay = repository.savePendingAndMarkReady(
                approval, chainProperties.deploymentId(), NOW);

        assertThat(replay.status()).isEqualTo(CommandStatus.SUBMITTED);
        assertThat(count("qa_approvals")).isOne();
        assertThat(jdbc.queryForObject(
                "SELECT operator_address FROM qa_approvals WHERE command_id = ?",
                String.class, commandId)).isEqualTo(QA);
    }

    @Test
    void differentOperatorCannotReplaceValidApproval() {
        UUID commandId = insertWaitingCommand();
        repository.savePendingAndMarkReady(
                approval(commandId, QA, DEADLINE, "0x01"), chainProperties.deploymentId(), NOW);

        assertThatThrownBy(() -> repository.savePendingAndMarkReady(
                approval(commandId, OTHER_QA, DEADLINE, "0x02"),
                chainProperties.deploymentId(), NOW))
                .isInstanceOf(DomainException.class)
                .satisfies(exception -> assertThat(((DomainException) exception).code())
                        .isEqualTo(ErrorCode.APPROVAL_CONFLICT));

        assertThat(count("qa_approvals")).isOne();
        assertThat(status(commandId)).isEqualTo("READY_TO_SUBMIT");
    }

    @Test
    void concurrentDifferentOperatorsHaveOneWinnerAndOneConflict() throws Exception {
        UUID commandId = insertWaitingCommand();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        executor = Executors.newFixedThreadPool(2);

        Future<Object> first = executor.submit(() -> approveConcurrently(
                commandId, QA, "0x01", ready, start));
        Future<Object> second = executor.submit(() -> approveConcurrently(
                commandId, OTHER_QA, "0x02", ready, start));
        ready.await(10, TimeUnit.SECONDS);
        start.countDown();
        List<Object> results = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));

        assertThat(results).filteredOn(StageCommand.class::isInstance).hasSize(1);
        assertThat(results).filteredOn(DomainException.class::isInstance)
                .singleElement()
                .satisfies(exception -> assertThat(((DomainException) exception).code())
                        .isEqualTo(ErrorCode.APPROVAL_CONFLICT));
        assertThat(count("qa_approvals")).isOne();
        assertThat(status(commandId)).isEqualTo("READY_TO_SUBMIT");
    }

    @Test
    void concurrentIdenticalRetriesCreateOneApproval() throws Exception {
        UUID commandId = insertWaitingCommand();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        executor = Executors.newFixedThreadPool(2);

        Future<Object> first = executor.submit(() -> approveConcurrently(
                commandId, QA, "0x01", ready, start));
        Future<Object> second = executor.submit(() -> approveConcurrently(
                commandId, QA, "0x01", ready, start));
        ready.await(10, TimeUnit.SECONDS);
        start.countDown();
        List<Object> results = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));

        assertThat(results).allMatch(StageCommand.class::isInstance);
        assertThat(count("qa_approvals")).isOne();
        assertThat(status(commandId)).isEqualTo("READY_TO_SUBMIT");
    }

    @Test
    void expiredPendingApprovalRemainsForAuditWhenReplaced() {
        UUID commandId = insertWaitingCommand();
        QaApproval expired = approval(commandId, OTHER_QA, NOW - 1, "0xold");
        repository.save(expired);
        QaApproval replacement = approval(commandId, QA, DEADLINE, "0xnew");

        StageCommand ready = repository.savePendingAndMarkReady(
                replacement, chainProperties.deploymentId(), NOW);

        assertThat(ready.status()).isEqualTo(CommandStatus.READY_TO_SUBMIT);
        assertThat(count("qa_approvals")).isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT status FROM qa_approvals WHERE id = ?", String.class, expired.id()))
                .isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject(
                "SELECT signature FROM qa_approvals WHERE id = ?", String.class, expired.id()))
                .isEqualTo("0xold");
    }

    private Object approveConcurrently(
            UUID commandId, String operator, String signature,
            CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            return repository.savePendingAndMarkReady(
                    approval(commandId, operator, DEADLINE, signature),
                    chainProperties.deploymentId(), NOW);
        } catch (DomainException exception) {
            return exception;
        }
    }

    private UUID insertWaitingCommand() {
        UUID id = UUID.randomUUID();
        Instant created = Instant.ofEpochSecond(NOW);
        jdbc.update("""
                INSERT INTO commands (
                    id, chain_id, contract_address, type, owner_address, batch_id, stage_id,
                    station_address, station_certificate_id, report_hash, report_json,
                    station_signature, signed_payload_digest, deadline, qa_passed, status,
                    cid, version, created_at, updated_at)
                VALUES (?, 31337, ?, 'STAGE', ?, ?, 2, ?, ?, ?, '{}', '0xsig', ?, ?,
                        TRUE, 'WAITING_FOR_QA', 'bafy-test', 0, ?, ?)
                """,
                id,
                CONTRACT,
                STATION,
                "0x" + id.toString().replace("-", "") + "22",
                STATION,
                "0xcert",
                "0x" + id.toString().replace("-", "") + "11",
                "0x" + id.toString().replace("-", "") + "33",
                DEADLINE,
                Timestamp.from(created),
                Timestamp.from(created));
        return id;
    }

    private static QaApproval approval(
            UUID commandId, String operator, long deadline, String signature) {
        return new QaApproval(
                UUID.randomUUID(), commandId, operator, deadline, signature,
                QaApprovalStatus.PENDING, Instant.ofEpochSecond(NOW));
    }

    private int count(String table) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
        return count == null ? 0 : count;
    }

    private String status(UUID commandId) {
        return jdbc.queryForObject(
                "SELECT status FROM commands WHERE id = ?", String.class, commandId);
    }
}
