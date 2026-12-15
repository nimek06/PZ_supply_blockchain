package pl.pz.supplyblockchain.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class Dec18CommandIT {

    private static final String CONTRACT = "0x5fbdb2315678afecb367f032d93f642f64180aa3";
    private static final String OWNER = "0x90f79bf6eb2c4f870365e785982e1f101e93b906";
    private static final String PARENT = "0x" + "aa".repeat(32);
    private static final String COMPONENT = "0x" + "bb".repeat(32);
    private static final String PARENT_NUMBER = "B-2026-0101";
    private static final String COMPONENT_NUMBER = "B-2026-0102";
    private static final String REASON_HASH = "0x" + "ab".repeat(32);
    private static final String REASON_CID =
            "bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi";
    private static final Instant NOW = Instant.ofEpochSecond(1800000000L);

    @Autowired
    private LinkComponentsService linkService;

    @Autowired
    private RecallBatchService recallService;

    @Autowired
    private CommandRepository commands;

    @Autowired
    private ChainProperties chainProperties;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private RoleService roles;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM qa_approvals");
        jdbc.update("DELETE FROM transaction_attempts");
        jdbc.update("DELETE FROM commands");
        jdbc.update("DELETE FROM batch_components");
        jdbc.update("DELETE FROM batch_projections");
        insertProjection(PARENT, PARENT_NUMBER, false, false);
        insertProjection(COMPONENT, COMPONENT_NUMBER, true, false);
    }

    @Test
    void concurrentLinkWithSameKeyAndBodyCreatesOneCommandAndReplayIsStable() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Callable<StageCommand>> calls = List.of(
                    () -> {
                        start.await();
                        return linkService.link(OWNER, "link-key-0001", PARENT, List.of(COMPONENT));
                    },
                    () -> {
                        start.await();
                        return linkService.link(OWNER, "link-key-0001", PARENT, List.of(COMPONENT));
                    });
            List<Future<StageCommand>> results = calls.stream()
                    .map(call -> executor.submit(call))
                    .toList();
            start.countDown();

            UUID first = results.get(0).get().id();
            UUID second = results.get(1).get().id();
            assertThat(first).isEqualTo(second);
        } finally {
            executor.shutdownNow();
        }

        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM commands WHERE type = 'LINK_COMPONENTS'", Integer.class);
        assertThat(count).isEqualTo(1);
        StageCommand saved = commands.findByIdempotency(
                chainProperties.deploymentId(), OWNER, "link-key-0001").orElseThrow().command();
        assertThat(saved.type()).isEqualTo(CommandType.LINK_COMPONENTS);
        assertThat(saved.status()).isEqualTo(CommandStatus.ACCEPTED);
        assertThat(saved.batchId()).isEqualTo(PARENT);
        assertThat(saved.batchNumber()).isEqualTo(PARENT_NUMBER);
        assertThat(jdbc.queryForObject(
                "SELECT report_json FROM commands WHERE id = ?", String.class, saved.id()))
                .contains(COMPONENT);

        assertThatThrownBy(() -> linkService.link(
                OWNER, "link-key-0001", PARENT, List.of("0x" + "cc".repeat(32))))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));
    }

    @Test
    void recallPersistsReasonAndIdempotencyAndRejectsSecondRecallOfRecalledBatch() {
        jdbc.update("UPDATE batch_projections SET completed = TRUE, next_stage = 5 WHERE batch_id = ?", PARENT);

        StageCommand command = recallService.recall(
                OWNER, "recall-key-0001", PARENT, REASON_HASH, REASON_CID);

        assertThat(command.type()).isEqualTo(CommandType.RECALL_BATCH);
        assertThat(command.status()).isEqualTo(CommandStatus.ACCEPTED);
        assertThat(command.reportHash()).isEqualTo(REASON_HASH);
        assertThat(command.cid()).isEqualTo(REASON_CID);
        assertThat(recallService.recall(
                OWNER, "recall-key-0001", PARENT, REASON_HASH, REASON_CID).id())
                .isEqualTo(command.id());
        assertThatThrownBy(() -> recallService.recall(
                OWNER, "recall-key-0002", PARENT, REASON_HASH, REASON_CID))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));

        jdbc.update("UPDATE batch_projections SET recalled = TRUE WHERE batch_id = ?", PARENT);
        assertThatThrownBy(() -> recallService.recall(
                OWNER, "recall-key-0003", PARENT, REASON_HASH, REASON_CID))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));

        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM commands WHERE type = 'RECALL_BATCH'", Integer.class);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void concurrentRecallWithSameKeyAndBodyCreatesOneCommand() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Callable<StageCommand>> calls = List.of(
                    () -> {
                        start.await();
                        return recallService.recall(
                                OWNER, "recall-key-0001", PARENT, REASON_HASH, REASON_CID);
                    },
                    () -> {
                        start.await();
                        return recallService.recall(
                                OWNER, "recall-key-0001", PARENT, REASON_HASH, REASON_CID);
                    });
            List<Future<StageCommand>> results = calls.stream()
                    .map(call -> executor.submit(call))
                    .toList();
            start.countDown();

            assertThat(results.get(0).get().id()).isEqualTo(results.get(1).get().id());
        } finally {
            executor.shutdownNow();
        }
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM commands WHERE type = 'RECALL_BATCH'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void failedRecallDoesNotBlockCorrectedRecallRequest() {
        StageCommand failed = recallService.recall(
                OWNER, "recall-key-0001", PARENT, REASON_HASH, REASON_CID);
        jdbc.update(
                "UPDATE commands SET status = 'FAILED', failure_code = 'REASON_HASH_MISMATCH' WHERE id = ?",
                failed.id());

        StageCommand retried = recallService.recall(
                OWNER, "recall-key-0002", PARENT, REASON_HASH, REASON_CID);

        assertThat(retried.id()).isNotEqualTo(failed.id());
        assertThat(retried.status()).isEqualTo(CommandStatus.ACCEPTED);
    }

    @Test
    void concurrentOppositeLinksAcceptAtMostOneDirection() throws Exception {
        jdbc.update(
                "UPDATE batch_projections SET completed = FALSE, next_stage = 0 WHERE batch_id = ?",
                COMPONENT);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Callable<StageCommand>> calls = List.of(
                    () -> {
                        start.await();
                        return linkService.link(OWNER, "link-key-a", PARENT, List.of(COMPONENT));
                    },
                    () -> {
                        start.await();
                        return linkService.link(OWNER, "link-key-b", COMPONENT, List.of(PARENT));
                    });
            List<Future<StageCommand>> results = calls.stream()
                    .map(call -> executor.submit(call))
                    .toList();
            start.countDown();

            int accepted = 0;
            int rejected = 0;
            for (Future<StageCommand> result : results) {
                try {
                    assertThat(result.get().type()).isEqualTo(CommandType.LINK_COMPONENTS);
                    accepted++;
                } catch (java.util.concurrent.ExecutionException exception) {
                    assertThat(exception.getCause()).isInstanceOf(DomainException.class);
                    assertThat(((DomainException) exception.getCause()).code())
                            .isEqualTo(ErrorCode.SCHEMA_VIOLATION);
                    rejected++;
                }
            }
            assertThat(accepted).isEqualTo(1);
            assertThat(rejected).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM commands WHERE type = 'LINK_COMPONENTS'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void linkRejectsDuplicateAndCyclesUsingRealBatchComponents() {
        jdbc.update("""
                INSERT INTO batch_components (
                    chain_id, contract_address, parent_batch_id, component_batch_id,
                    block_number, block_timestamp, transaction_index, log_index,
                    transaction_hash, block_hash)
                VALUES (31337, ?, ?, ?, 1, 1800000000, 0, 0, ?, ?)
                """,
                CONTRACT,
                PARENT,
                COMPONENT,
                "0x" + "11".repeat(32),
                "0x" + "22".repeat(32));

        assertThatThrownBy(() -> linkService.link(
                OWNER, "link-key-0001", PARENT, List.of(COMPONENT)))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));

        jdbc.update("DELETE FROM batch_components");
        jdbc.update("""
                INSERT INTO batch_components (
                    chain_id, contract_address, parent_batch_id, component_batch_id,
                    block_number, block_timestamp, transaction_index, log_index,
                    transaction_hash, block_hash)
                VALUES (31337, ?, ?, ?, 1, 1800000000, 0, 0, ?, ?)
                """,
                CONTRACT,
                COMPONENT,
                PARENT,
                "0x" + "11".repeat(32),
                "0x" + "22".repeat(32));
        assertThatThrownBy(() -> linkService.link(
                OWNER, "link-key-0002", PARENT, List.of(COMPONENT)))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code())
                        .isEqualTo(ErrorCode.SCHEMA_VIOLATION));
    }

    @Test
    void recallUnknownBatchAndLinkUnknownComponentReturn404() {
        assertThatThrownBy(() -> recallService.recall(
                OWNER, "recall-key-0001", "0x" + "dd".repeat(32), REASON_HASH, REASON_CID))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.NOT_FOUND));

        assertThatThrownBy(() -> linkService.link(
                OWNER, "link-key-0001", PARENT, List.of("0x" + "ee".repeat(32))))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    private void insertProjection(
            String batchId, String batchNumber, boolean nextStageCompleted, boolean recalled) {
        jdbc.update("""
                INSERT INTO batch_projections (
                    chain_id, contract_address, batch_id, batch_number, next_stage, completed,
                    last_event_block, last_event_hash, product_type, recalled)
                VALUES (?, ?, ?, ?, ?, ?, 1, ?, 'EBIKE', ?)
                """,
                31337,
                CONTRACT,
                batchId,
                batchNumber,
                nextStageCompleted ? 5 : 0,
                nextStageCompleted,
                "0x" + "11".repeat(32),
                recalled);
    }
}
