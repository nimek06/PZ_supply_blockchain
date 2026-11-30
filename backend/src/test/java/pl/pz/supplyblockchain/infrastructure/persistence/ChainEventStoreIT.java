package pl.pz.supplyblockchain.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import pl.pz.supplyblockchain.application.BatchQueryService;
import pl.pz.supplyblockchain.application.batch.BatchHistoryPageView;
import pl.pz.supplyblockchain.application.ports.BatchProjectionRepository;
import pl.pz.supplyblockchain.application.ports.ChainEvent;
import pl.pz.supplyblockchain.application.ports.ChainEventStore;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class ChainEventStoreIT {

    private static final long CHAIN_ID = 31337;
    private static final String CONTRACT = "0x5fbdb2315678afecb367f032d93f642f64180aa3";
    private static final String OTHER_CONTRACT = "0x9fe46736679d2d9a65f0992f2272de9f3c7fa6e0";
    private static final String OWNER = "0xf39fd6e51aad88f6f4ce6ab8827279cfffb92266";
    private static final String STATION = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final String QA_OPERATOR = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private static final String BATCH_ID = "0x" + "11".repeat(32);
    private static final String UNKNOWN_BATCH_ID = "0x" + "99".repeat(32);
    private static final String REPORT_HASH_0_REJECT = "0x" + "21".repeat(32);
    private static final String REPORT_HASH_0_OK = "0x" + "22".repeat(32);
    private static final String REPORT_HASH_1_OK = "0x" + "23".repeat(32);
    private static final String REPORT_HASH_2_OK = "0x" + "24".repeat(32);
    private static final String BLOCK_HASH_1 = "0x" + "a1".repeat(32);
    private static final String BLOCK_HASH_2 = "0x" + "a2".repeat(32);
    private static final String BLOCK_HASH_3 = "0x" + "a3".repeat(32);
    private static final String BLOCK_HASH_4 = "0x" + "a4".repeat(32);
    private static final String TX_HASH_CREATE = "0x" + "c1".repeat(32);
    private static final String TX_HASH_REJECT = "0x" + "c2".repeat(32);
    private static final String TX_HASH_STAGE_0 = "0x" + "c3".repeat(32);
    private static final String TX_HASH_STAGE_1 = "0x" + "c4".repeat(32);
    private static final String TX_HASH_STAGE_2 = "0x" + "c5".repeat(32);
    private static final Instant CREATED_AT = Instant.parse("2026-01-01T00:00:00Z");
    private static final DeploymentId DEPLOYMENT = new DeploymentId(CHAIN_ID, CONTRACT);
    private static final DeploymentId OTHER_DEPLOYMENT = new DeploymentId(CHAIN_ID, OTHER_CONTRACT);

    @Autowired
    private ChainEventStore eventStore;

    @Autowired
    private BatchProjectionRepository projectionRepository;

    @Autowired
    private BatchQueryService batchQueryService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM chain_events");
        jdbc.update("DELETE FROM indexer_block_anchors");
        jdbc.update("DELETE FROM indexer_checkpoints");
        jdbc.update("DELETE FROM stage_projections");
        jdbc.update("DELETE FROM batch_projections");
        jdbc.update("DELETE FROM transaction_attempts");
        jdbc.update("DELETE FROM commands");
    }

    @Test
    void appliesAndDeduplicatesStages0And1AndRejectionThenRewindsAtomically() throws Exception {
        UUID createCommand = insertCommand("CREATE_BATCH", null, null, null, BATCH_ID, "B-2026-0001");
        UUID rejectCommand = insertCommand("STAGE", 0, STATION, REPORT_HASH_0_REJECT, BATCH_ID, null);
        insertAttempt(createCommand, TX_HASH_CREATE, 0);
        insertAttempt(rejectCommand, TX_HASH_REJECT, 1);

        ChainEvent created = indexerPayloadEvent("BatchCreated", 1, BLOCK_HASH_1, 0, 0, TX_HASH_CREATE,
                "B-2026-0001", null, null, null, null, null);
        ChainEvent rejected = indexerPayloadEvent("StageRejected", 2, BLOCK_HASH_2, 0, 1, TX_HASH_REJECT,
                null, 0, STATION, REPORT_HASH_0_REJECT, "bafy-rejected", null);

        // Apply BatchCreated + StageRejected first so rejectCommand transitions SUBMITTED -> CONFIRMED/REJECTED,
        // freeing the active stage-0 slot without advancing nextStage.
        apply(List.of(created, rejected), 2, BLOCK_HASH_2);
        assertThat(commandStatus(rejectCommand)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(rejectCommand)).isEqualTo("REJECTED");
        assertThat(projectionRepository.findByBatchId(DEPLOYMENT, BATCH_ID).orElseThrow().nextStage())
                .isZero();

        UUID stage0Command = insertCommand("STAGE", 0, STATION, REPORT_HASH_0_OK, BATCH_ID, null);
        UUID stage1Command = insertCommand("STAGE", 1, STATION, REPORT_HASH_1_OK, BATCH_ID, null);
        insertAttempt(stage0Command, TX_HASH_STAGE_0, 2);
        insertAttempt(stage1Command, TX_HASH_STAGE_1, 3);

        ChainEvent stage0 = indexerPayloadEvent("StageCompleted", 3, BLOCK_HASH_3, 0, 2, TX_HASH_STAGE_0,
                null, 0, STATION, REPORT_HASH_0_OK, "bafy-stage-0", null);
        ChainEvent stage1 = indexerPayloadEvent("StageCompleted", 4, BLOCK_HASH_4, 0, 0, TX_HASH_STAGE_1,
                null, 1, STATION, REPORT_HASH_1_OK, "bafy-stage-1", null);

        // Apply twice to verify idempotency and deduplication.
        apply(List.of(stage0, stage1), 4, BLOCK_HASH_4);
        apply(List.of(created, rejected, stage0, stage1), 4, BLOCK_HASH_4);

        var projection = projectionRepository.findByBatchId(DEPLOYMENT, BATCH_ID).orElseThrow();
        assertThat(projection.nextStage()).isEqualTo(2);
        assertThat(projection.completed()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chain_events WHERE canonical", Integer.class))
                .isEqualTo(4);
        assertThat(commandStatus(createCommand)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(createCommand)).isEqualTo("ACCEPTED");
        assertThat(commandStatus(rejectCommand)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(rejectCommand)).isEqualTo("REJECTED");
        assertThat(commandStatus(stage0Command)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(stage0Command)).isEqualTo("ACCEPTED");
        assertThat(commandStatus(stage1Command)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(stage1Command)).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_projections", Integer.class))
                .isEqualTo(3);

        // Partial rewind to block 3 keeps BatchCreated, StageRejected, and StageCompleted(0),
        // and removes StageCompleted(1) — verifying rewind replays real indexer-style payloads safely.
        eventStore.rewind(DEPLOYMENT, 3, BLOCK_HASH_3);

        var afterPartialRewind = projectionRepository.findByBatchId(DEPLOYMENT, BATCH_ID).orElseThrow();
        assertThat(afterPartialRewind.nextStage()).isEqualTo(1);
        assertThat(commandStatus(stage0Command)).isEqualTo("CONFIRMED");
        assertThat(commandStatus(stage1Command)).isEqualTo("FAILED");
        assertThat(commandFailureCode(stage1Command)).isEqualTo("CHAIN_REORG");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_projections", Integer.class))
                .isEqualTo(2);

        // Full rewind to block 1 leaves only BatchCreated.
        eventStore.rewind(DEPLOYMENT, 1, BLOCK_HASH_1);

        var rewound = projectionRepository.findByBatchId(DEPLOYMENT, BATCH_ID).orElseThrow();
        assertThat(rewound.nextStage()).isZero();
        assertThat(commandStatus(createCommand)).isEqualTo("CONFIRMED");
        assertThat(commandStatus(rejectCommand)).isEqualTo("FAILED");
        assertThat(commandFailureCode(rejectCommand)).isEqualTo("CHAIN_REORG");
        assertThat(commandStatus(stage0Command)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chain_events WHERE canonical", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_projections", Integer.class))
                .isZero();
    }

    @Test
    void historySupportsEmptyMultiPageOrderingRejectionDeploymentIsolationAndReorgCursorStaleness()
            throws Exception {
        // Unknown batch -> 404 NOT_FOUND
        assertThatThrownBy(() -> batchQueryService.findHistory(UNKNOWN_BATCH_ID, 10, null))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);

        // Newly created batch -> empty history (BatchCreated is not a stage history entry)
        ChainEvent created = indexerPayloadEvent("BatchCreated", 1, BLOCK_HASH_1, 0, 0, TX_HASH_CREATE,
                "B-2026-0001", null, null, null, null, null);
        apply(List.of(created), 1, BLOCK_HASH_1);

        BatchHistoryPageView emptyPage = batchQueryService.findHistory(BATCH_ID, 10, null);
        assertThat(emptyPage.items()).isEmpty();
        assertThat(emptyPage.nextCursor()).isNull();
        assertThat(emptyPage.projection().lastIndexedBlock()).isEqualTo(1);
        assertThat(emptyPage.projection().requiredConfirmations()).isEqualTo(1);

        // Add events across blocks AND within the same block (different txIndex / logIndex),
        // plus an event on a different deployment that must not leak.
        ChainEvent rejected = indexerPayloadEvent("StageRejected", 2, BLOCK_HASH_2, 0, 1, TX_HASH_REJECT,
                null, 0, STATION, REPORT_HASH_0_REJECT, "bafy-rejected", null);
        ChainEvent stage0 = indexerPayloadEvent("StageCompleted", 2, BLOCK_HASH_2, 1, 0, TX_HASH_STAGE_0,
                null, 0, STATION, REPORT_HASH_0_OK, "bafy-stage-0", null);
        ChainEvent stage1 = indexerPayloadEvent("StageCompleted", 3, BLOCK_HASH_3, 0, 0, TX_HASH_STAGE_1,
                null, 1, STATION, REPORT_HASH_1_OK, "bafy-stage-1", null);
        ChainEvent stage2 = indexerPayloadEvent("StageCompleted", 4, BLOCK_HASH_4, 0, 0, TX_HASH_STAGE_2,
                null, 2, STATION, REPORT_HASH_2_OK, "bafy-stage-2", QA_OPERATOR);
        apply(List.of(rejected, stage0, stage1, stage2), 4, BLOCK_HASH_4);

        // Insert a foreign deployment event for the same batchId to verify deployment isolation.
        eventStore.applyRange(
                OTHER_DEPLOYMENT,
                List.of(
                        indexerPayloadEvent("BatchCreated", 1, BLOCK_HASH_1, 0, 0, TX_HASH_CREATE,
                                "B-2026-0001", null, null, null, null, null),
                        indexerPayloadEvent("StageCompleted", 2, BLOCK_HASH_2, 0, 0, TX_HASH_STAGE_0,
                                null, 3, STATION, REPORT_HASH_0_OK, "bafy-other-deployment", null)),
                2,
                BLOCK_HASH_2,
                List.of());

        // Page 1 (limit=2): rejected (block 2, tx 0, log 1) and stage0 (block 2, tx 1, log 0)
        BatchHistoryPageView page1 = batchQueryService.findHistory(BATCH_ID, 2, null);
        assertThat(page1.items()).hasSize(2);
        assertThat(page1.items().get(0).stageId()).isEqualTo(0);
        assertThat(page1.items().get(0).stageCode()).isEqualTo("PREPARATION");
        assertThat(page1.items().get(0).outcome()).isEqualTo("REJECTED");
        assertThat(page1.items().get(0).qaOperator()).isNull();
        assertThat(page1.items().get(0).confirmations()).isEqualTo(3);
        assertThat(page1.items().get(0).confirmed()).isTrue();
        assertThat(page1.items().get(1).stageId()).isEqualTo(0);
        assertThat(page1.items().get(1).outcome()).isEqualTo("COMPLETED");
        assertThat(page1.items().get(1).txIndex()).isEqualTo(1);
        assertThat(page1.items().get(1).qaOperator()).isNull();
        assertThat(page1.nextCursor()).isNotNull();

        // Page 2 (limit=1): stage1 (block 3)
        BatchHistoryPageView page2 = batchQueryService.findHistory(BATCH_ID, 1, page1.nextCursor());
        assertThat(page2.items()).hasSize(1);
        assertThat(page2.items().getFirst().stageId()).isEqualTo(1);
        assertThat(page2.items().getFirst().stageCode()).isEqualTo("ASSEMBLY");
        assertThat(page2.items().getFirst().confirmations()).isEqualTo(2);
        assertThat(page2.nextCursor()).isNotNull();

        // Page 3 (limit=2): stage2 (block 4) with QA operator, no nextCursor
        BatchHistoryPageView page3 = batchQueryService.findHistory(BATCH_ID, 2, page2.nextCursor());
        assertThat(page3.items()).hasSize(1);
        assertThat(page3.items().getFirst().stageId()).isEqualTo(2);
        assertThat(page3.items().getFirst().stageCode()).isEqualTo("QUALITY_CONTROL");
        assertThat(page3.items().getFirst().qaOperator()).isEqualTo(QA_OPERATOR);
        assertThat(page3.items().getFirst().confirmations()).isEqualTo(1);
        assertThat(page3.nextCursor()).isNull();

        // Reorg: rewind to block 2 -> blocks 3 and 4 are reverted.
        eventStore.rewind(DEPLOYMENT, 2, BLOCK_HASH_2);

        // Cursor pointing to reverted block 3 must fail with CURSOR_STALE.
        assertThatThrownBy(() -> batchQueryService.findHistory(BATCH_ID, 2, page2.nextCursor()))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.CURSOR_STALE);

        // Reverted events no longer appear in history; only block 2 events remain.
        BatchHistoryPageView afterReorg = batchQueryService.findHistory(BATCH_ID, 10, null);
        assertThat(afterReorg.items()).hasSize(2);
        assertThat(afterReorg.items()).extracting(BatchHistoryPageView.HistoryEntryView::blockNumber)
                .containsExactly(2L, 2L);
        assertThat(afterReorg.nextCursor()).isNull();
        assertThat(afterReorg.projection().lastIndexedBlock()).isEqualTo(2);
    }

    private void apply(List<ChainEvent> events, long block, String hash) {
        eventStore.applyRange(DEPLOYMENT, events, block, hash, List.of());
    }

    private UUID insertCommand(
            String type,
            Integer stageId,
            String station,
            String reportHash,
            String batchId,
            String batchNumber) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO commands (
                    id, chain_id, contract_address, type, owner_address, batch_id, batch_number,
                    stage_id, station_address, station_certificate_id, report_hash,
                    station_signature, signed_payload_digest, deadline, qa_passed,
                    status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, 1800000000, FALSE,
                        'SUBMITTED', ?, ?)
                """,
                id,
                CHAIN_ID,
                CONTRACT,
                type,
                OWNER,
                batchId,
                batchNumber,
                stageId,
                station,
                stageId == null ? null : "cert-1",
                reportHash,
                Timestamp.from(CREATED_AT),
                Timestamp.from(CREATED_AT));
        return id;
    }

    private void insertAttempt(UUID commandId, String txHash, long nonce) {
        jdbc.update(
                """
                INSERT INTO transaction_attempts (
                    id, command_id, relayer_address, tx_nonce, tx_hash, signed_tx,
                    calldata_hash, max_priority_fee_per_gas, max_fee_per_gas, gas_limit, created_at)
                VALUES (?, ?, ?, ?, ?, '0x01', ?, 1, 2, 21000, ?)
                """,
                UUID.randomUUID(),
                commandId,
                OWNER,
                nonce,
                txHash,
                "0x" + "33".repeat(32),
                Timestamp.from(CREATED_AT));
    }

    /**
     * Produces the exact payload shape stored by ChainEventIndexer.decode (event fields only,
     * with block/tx position stored in chain_events columns).
     */
    private ChainEvent indexerPayloadEvent(
            String type,
            long block,
            String blockHash,
            long txIndex,
            long logIndex,
            String txHash,
            String batchNumber,
            Integer stage,
            String station,
            String reportHash,
            String cid,
            String qaOperator) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("eventType", type);
        payload.put("batchId", BATCH_ID);
        payload.put("batchNumber", batchNumber);
        payload.put("stageId", stage);
        payload.put("stationAddress", station);
        payload.put("qaOperator", qaOperator);
        payload.put("reportHash", reportHash);
        payload.put("cid", cid);
        return new ChainEvent(
                type,
                block,
                blockHash,
                txIndex,
                logIndex,
                txHash,
                BATCH_ID,
                batchNumber,
                stage,
                station,
                qaOperator,
                reportHash,
                cid,
                objectMapper.writeValueAsString(payload));
    }

    private String commandStatus(UUID id) {
        return jdbc.queryForObject("SELECT status FROM commands WHERE id = ?", String.class, id);
    }

    private String commandOutcome(UUID id) {
        return jdbc.queryForObject("SELECT outcome FROM commands WHERE id = ?", String.class, id);
    }

    private String commandFailureCode(UUID id) {
        return jdbc.queryForObject("SELECT failure_code FROM commands WHERE id = ?", String.class, id);
    }
}
