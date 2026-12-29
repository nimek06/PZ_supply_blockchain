package pl.pz.supplyblockchain.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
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
import pl.pz.supplyblockchain.application.batch.BatchGenealogyPageView;
import pl.pz.supplyblockchain.application.batch.BatchHistoryPageView;
import pl.pz.supplyblockchain.application.batch.BatchImpactView;
import pl.pz.supplyblockchain.application.batch.BatchRecallStatusView;
import pl.pz.supplyblockchain.application.batch.BatchView;
import pl.pz.supplyblockchain.application.ports.BatchProjectionRepository;
import pl.pz.supplyblockchain.application.ports.ChainEvent;
import pl.pz.supplyblockchain.application.ports.ChainEventStore;
import pl.pz.supplyblockchain.application.ports.IndexerCheckpoint;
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
    private static final String UNCONFIRMED_BATCH_ID = "0x" + "88".repeat(32);
    private static final String UNKNOWN_BATCH_ID = "0x" + "99".repeat(32);
    private static final String REPORT_HASH_0_REJECT = "0x" + "21".repeat(32);
    private static final String REPORT_HASH_0_EXPIRED = "0x" + "20".repeat(32);
    private static final String REPORT_HASH_0_OK = "0x" + "22".repeat(32);
    private static final String REPORT_HASH_1_OK = "0x" + "23".repeat(32);
    private static final String REPORT_HASH_2_REJECT = "0x" + "24".repeat(32);
    private static final String REPORT_HASH_2_WAITING = "0x" + "25".repeat(32);
    private static final String REPORT_HASH_2_OK = "0x" + "26".repeat(32);
    private static final String REPORT_HASH_3_OK = "0x" + "27".repeat(32);
    private static final String BLOCK_HASH_1 = "0x" + "a1".repeat(32);
    private static final String BLOCK_HASH_2 = "0x" + "a2".repeat(32);
    private static final String BLOCK_HASH_3 = "0x" + "a3".repeat(32);
    private static final String BLOCK_HASH_4 = "0x" + "a4".repeat(32);
    private static final String BLOCK_HASH_5 = "0x" + "a5".repeat(32);
    private static final String BLOCK_HASH_6 = "0x" + "a6".repeat(32);
    private static final String BLOCK_HASH_7 = "0x" + "a7".repeat(32);
    private static final String TX_HASH_CREATE = "0x" + "c1".repeat(32);
    private static final String TX_HASH_REJECT_1 = "0x" + "c2".repeat(32);
    private static final String TX_HASH_REJECT_2 = "0x" + "c3".repeat(32);
    private static final String TX_HASH_EXPIRED_REVERT = "0x" + "c4".repeat(32);
    private static final String TX_HASH_STAGE_0 = "0x" + "c5".repeat(32);
    private static final String TX_HASH_STAGE_1 = "0x" + "c6".repeat(32);
    private static final String TX_HASH_STAGE_2_REJ = "0x" + "c7".repeat(32);
    private static final String TX_HASH_STAGE_2_OK = "0x" + "c8".repeat(32);
    private static final String TX_HASH_STAGE_3_OK = "0x" + "c9".repeat(32);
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
        jdbc.update("DELETE FROM qa_approvals");
        jdbc.update("DELETE FROM chain_events");
        jdbc.update("DELETE FROM indexer_block_anchors");
        jdbc.update("DELETE FROM indexer_checkpoints");
        jdbc.update("DELETE FROM stage_projections");
        jdbc.update("DELETE FROM batch_components");
        jdbc.update("DELETE FROM batch_projections");
        jdbc.update("DELETE FROM transaction_attempts");
        jdbc.update("DELETE FROM commands");
        jdbc.update("DELETE FROM station_certificates");
    }

    @Test
    void appliesAndDeduplicatesStages0And1AndRejectionWithTimestampsThenRewindsAtomically()
            throws Exception {
        UUID createCommand = insertCommand("CREATE_BATCH", null, null, null, BATCH_ID, "B-2026-0001", "SUBMITTED");
        UUID rejectCommand = insertCommand("STAGE", 0, STATION, REPORT_HASH_0_REJECT, BATCH_ID, null, "SUBMITTED");
        insertAttempt(createCommand, TX_HASH_CREATE, 0);
        insertAttempt(rejectCommand, TX_HASH_REJECT_1, 1);

        ChainEvent created = indexerPayloadEvent("BatchCreated", 1, BLOCK_HASH_1, 1_800_000_100L, 0, 0,
                TX_HASH_CREATE, "B-2026-0001", null, null, null, null, null);
        ChainEvent rejected = indexerPayloadEvent("StageRejected", 2, BLOCK_HASH_2, 1_800_000_200L, 0, 1,
                TX_HASH_REJECT_1, null, 0, STATION, REPORT_HASH_0_REJECT, "bafy-rejected", null);

        apply(List.of(created, rejected), 2, BLOCK_HASH_2, 1_800_000_200L);
        assertThat(commandStatus(rejectCommand)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(rejectCommand)).isEqualTo("REJECTED");
        assertThat(projectionRepository.findByBatchId(DEPLOYMENT, BATCH_ID).orElseThrow().nextStage())
                .isZero();

        UUID stage0Command = insertCommand("STAGE", 0, STATION, REPORT_HASH_0_OK, BATCH_ID, null, "SUBMITTED");
        UUID stage1Command = insertCommand("STAGE", 1, STATION, REPORT_HASH_1_OK, BATCH_ID, null, "SUBMITTED");
        insertAttempt(stage0Command, TX_HASH_STAGE_0, 2);
        insertAttempt(stage1Command, TX_HASH_STAGE_1, 3);

        ChainEvent stage0 = indexerPayloadEvent("StageCompleted", 3, BLOCK_HASH_3, 1_800_000_300L, 0, 2,
                TX_HASH_STAGE_0, null, 0, STATION, REPORT_HASH_0_OK, "bafy-stage-0", null);
        ChainEvent stage1 = indexerPayloadEvent("StageCompleted", 4, BLOCK_HASH_4, 1_800_000_400L, 0, 0,
                TX_HASH_STAGE_1, null, 1, STATION, REPORT_HASH_1_OK, "bafy-stage-1", null);

        apply(List.of(stage0, stage1), 4, BLOCK_HASH_4, 1_800_000_400L);
        apply(List.of(created, rejected, stage0, stage1), 4, BLOCK_HASH_4, 1_800_000_400L);

        IndexerCheckpoint checkpoint = eventStore.findCheckpoint(DEPLOYMENT).orElseThrow();
        assertThat(checkpoint.blockTimestamp()).isEqualTo(1_800_000_400L);

        BatchHistoryPageView beforeRewind = batchQueryService.findHistory(BATCH_ID, 10, null);
        assertThat(beforeRewind.items()).extracting(BatchHistoryPageView.HistoryEntryView::blockTimestamp)
                .containsExactly(1_800_000_200L, 1_800_000_300L, 1_800_000_400L);

        // Partial rewind to block 3 restores exact blockTimestamps on surviving projections!
        eventStore.rewind(DEPLOYMENT, 3, BLOCK_HASH_3, 1_800_000_300L);

        var afterPartialRewind = projectionRepository.findByBatchId(DEPLOYMENT, BATCH_ID).orElseThrow();
        assertThat(afterPartialRewind.nextStage()).isEqualTo(1);
        assertThat(eventStore.findCheckpoint(DEPLOYMENT).orElseThrow().blockTimestamp())
                .isEqualTo(1_800_000_300L);
        assertThat(commandStatus(stage0Command)).isEqualTo("CONFIRMED");
        assertThat(commandStatus(stage1Command)).isEqualTo("FAILED");
        assertThat(commandFailureCode(stage1Command)).isEqualTo("CHAIN_REORG");

        BatchHistoryPageView partialHistory = batchQueryService.findHistory(BATCH_ID, 10, null);
        assertThat(partialHistory.items()).extracting(BatchHistoryPageView.HistoryEntryView::blockTimestamp)
                .containsExactly(1_800_000_200L, 1_800_000_300L);

        // Full rewind to block 1 leaves only BatchCreated.
        eventStore.rewind(DEPLOYMENT, 1, BLOCK_HASH_1, 1_800_000_100L);

        var rewound = projectionRepository.findByBatchId(DEPLOYMENT, BATCH_ID).orElseThrow();
        assertThat(rewound.nextStage()).isZero();
        assertThat(commandStatus(createCommand)).isEqualTo("CONFIRMED");
        assertThat(commandStatus(rejectCommand)).isEqualTo("FAILED");
        assertThat(commandFailureCode(rejectCommand)).isEqualTo("CHAIN_REORG");
        assertThat(commandStatus(stage0Command)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_projections", Integer.class))
                .isZero();
    }

    @Test
    void historySupportsEmptyMultiPageOrderingRejectionDeploymentIsolationAndReorgCursorStaleness()
            throws Exception {
        assertThatThrownBy(() -> batchQueryService.findHistory(UNKNOWN_BATCH_ID, 10, null))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);

        ChainEvent created = indexerPayloadEvent("BatchCreated", 1, BLOCK_HASH_1, 1_800_000_010L, 0, 0,
                TX_HASH_CREATE, "B-2026-0001", null, null, null, null, null);
        apply(List.of(created), 1, BLOCK_HASH_1, 1_800_000_010L);

        BatchHistoryPageView emptyPage = batchQueryService.findHistory(BATCH_ID, 10, null);
        assertThat(emptyPage.items()).isEmpty();
        assertThat(emptyPage.nextCursor()).isNull();

        ChainEvent rejected = indexerPayloadEvent("StageRejected", 2, BLOCK_HASH_2, 1_800_000_020L, 0, 1,
                TX_HASH_REJECT_1, null, 0, STATION, REPORT_HASH_0_REJECT, "bafy-rejected", null);
        ChainEvent stage0 = indexerPayloadEvent("StageCompleted", 2, BLOCK_HASH_2, 1_800_000_020L, 1, 0,
                TX_HASH_STAGE_0, null, 0, STATION, REPORT_HASH_0_OK, "bafy-stage-0", null);
        ChainEvent stage1 = indexerPayloadEvent("StageCompleted", 3, BLOCK_HASH_3, 1_800_000_030L, 0, 0,
                TX_HASH_STAGE_1, null, 1, STATION, REPORT_HASH_1_OK, "bafy-stage-1", null);
        ChainEvent stage2 = indexerPayloadEvent("StageCompleted", 4, BLOCK_HASH_4, 1_800_000_040L, 0, 0,
                TX_HASH_STAGE_2_OK, null, 2, STATION, REPORT_HASH_2_OK, "bafy-stage-2", QA_OPERATOR);
        apply(List.of(rejected, stage0, stage1, stage2), 4, BLOCK_HASH_4, 1_800_000_040L);

        eventStore.applyRange(
                OTHER_DEPLOYMENT,
                List.of(
                        indexerPayloadEvent("BatchCreated", 1, BLOCK_HASH_1, 1_800_000_010L, 0, 0,
                                TX_HASH_CREATE, "B-2026-0001", null, null, null, null, null),
                        indexerPayloadEvent("StageCompleted", 2, BLOCK_HASH_2, 1_800_000_020L, 0, 0,
                                TX_HASH_STAGE_0, null, 3, STATION, REPORT_HASH_0_OK, "bafy-other", null)),
                2,
                BLOCK_HASH_2,
                1_800_000_020L,
                List.of());

        BatchHistoryPageView page1 = batchQueryService.findHistory(BATCH_ID, 2, null);
        assertThat(page1.items()).hasSize(2);
        assertThat(page1.items().get(0).outcome()).isEqualTo("REJECTED");
        assertThat(page1.items().get(0).blockTimestamp()).isEqualTo(1_800_000_020L);
        assertThat(page1.items().get(1).outcome()).isEqualTo("COMPLETED");
        assertThat(page1.items().get(1).blockTimestamp()).isEqualTo(1_800_000_020L);
        assertThat(page1.nextCursor()).isNotNull();

        BatchHistoryPageView page2 = batchQueryService.findHistory(BATCH_ID, 1, page1.nextCursor());
        assertThat(page2.items()).hasSize(1);
        assertThat(page2.items().getFirst().stageId()).isEqualTo(1);
        assertThat(page2.items().getFirst().blockTimestamp()).isEqualTo(1_800_000_030L);

        BatchHistoryPageView page3 = batchQueryService.findHistory(BATCH_ID, 2, page2.nextCursor());
        assertThat(page3.items()).hasSize(1);
        assertThat(page3.items().getFirst().stageId()).isEqualTo(2);
        assertThat(page3.items().getFirst().qaOperator()).isEqualTo(QA_OPERATOR);
        assertThat(page3.items().getFirst().blockTimestamp()).isEqualTo(1_800_000_040L);
        assertThat(page3.nextCursor()).isNull();

        eventStore.rewind(DEPLOYMENT, 2, BLOCK_HASH_2, 1_800_000_020L);

        assertThatThrownBy(() -> batchQueryService.findHistory(BATCH_ID, 2, page2.nextCursor()))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.CURSOR_STALE);

        BatchHistoryPageView afterReorg = batchQueryService.findHistory(BATCH_ID, 10, null);
        assertThat(afterReorg.items()).hasSize(2);
        assertThat(afterReorg.items()).extracting(BatchHistoryPageView.HistoryEntryView::blockTimestamp)
                .containsExactly(1_800_000_020L, 1_800_000_020L);
    }

    @Test
    void fullPassportReadCoversStages0To3MultipleRejectionsExpiredRetryPrivacyAndSelectiveRewind()
            throws Exception {
        // Seed private data: station certificate, unconfirmed CREATE_BATCH, FAILED expired stage 0,
        // WAITING_FOR_QA candidate with qa_approval, and raw signed transaction attempts.
        jdbc.update(
                """
                INSERT INTO station_certificates (certificate_id, station_address, certificate_json, created_at)
                VALUES ('0x' || repeat('77', 32), ?, '{"secret":"cert"}', ?)
                """,
                STATION,
                Timestamp.from(CREATED_AT));

        insertCommand("CREATE_BATCH", null, null, null, UNCONFIRMED_BATCH_ID, "B-2026-0999", "ACCEPTED");
        assertThatThrownBy(() -> batchQueryService.findByBatchNumber("B-2026-0999"))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThatThrownBy(() -> batchQueryService.findHistory(UNCONFIRMED_BATCH_ID, 10, null))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);

        // Batch B-2026-0001 created on-chain at block 1.
        ChainEvent created = indexerPayloadEvent("BatchCreated", 1, BLOCK_HASH_1, 1_800_001_000L, 0, 0,
                TX_HASH_CREATE, "B-2026-0001", null, null, null, null, null);
        // Two StageRejected events for stage 0 with the SAME reportHash (different deadline/tx)
        ChainEvent rej0First = indexerPayloadEvent("StageRejected", 2, BLOCK_HASH_2, 1_800_001_012L, 0, 0,
                TX_HASH_REJECT_1, null, 0, STATION, REPORT_HASH_0_REJECT, "bafy-0-rej-a", null);
        ChainEvent rej0Second = indexerPayloadEvent("StageRejected", 2, BLOCK_HASH_2, 1_800_001_012L, 1, 1,
                TX_HASH_REJECT_2, null, 0, STATION, REPORT_HASH_0_REJECT, "bafy-0-rej-a", null);
        apply(List.of(created, rej0First, rej0Second), 2, BLOCK_HASH_2, 1_800_001_012L);

        // Expired stage-0 attempt that reverted on-chain in block 3 (no log emitted, command FAILED):
        UUID expiredCmd = insertCommand(
                "STAGE", 0, STATION, REPORT_HASH_0_EXPIRED, BATCH_ID, null, "FAILED");
        insertAttempt(expiredCmd, TX_HASH_EXPIRED_REVERT, 99);
        apply(List.of(), 3, BLOCK_HASH_3, 1_800_001_700L);
        assertThat(batchQueryService.findByBatchNumber("B-2026-0001").nextStage()).isZero();
        assertThat(batchQueryService.findHistory(BATCH_ID, 10, null).items()).hasSize(2);

        // Fresh resubmission of stage 0 succeeds in block 4, followed by stage 1 in block 5.
        UUID stage0Cmd = insertCommand("STAGE", 0, STATION, REPORT_HASH_0_OK, BATCH_ID, null, "SUBMITTED");
        UUID stage1Cmd = insertCommand("STAGE", 1, STATION, REPORT_HASH_1_OK, BATCH_ID, null, "SUBMITTED");
        insertAttempt(stage0Cmd, TX_HASH_STAGE_0, 2);
        insertAttempt(stage1Cmd, TX_HASH_STAGE_1, 3);
        ChainEvent stage0Ok = indexerPayloadEvent("StageCompleted", 4, BLOCK_HASH_4, 1_800_001_800L, 0, 0,
                TX_HASH_STAGE_0, null, 0, STATION, REPORT_HASH_0_OK, "bafy-0-ok", null);
        ChainEvent stage1Ok = indexerPayloadEvent("StageCompleted", 5, BLOCK_HASH_5, 1_800_001_900L, 0, 0,
                TX_HASH_STAGE_1, null, 1, STATION, REPORT_HASH_1_OK, "bafy-1-ok", null);
        apply(List.of(stage0Ok, stage1Ok), 5, BLOCK_HASH_5, 1_800_001_900L);

        // Stage 2: one StageRejected on-chain, then a WAITING_FOR_QA candidate in DB (must NOT leak!).
        ChainEvent stage2Rej = indexerPayloadEvent("StageRejected", 5, BLOCK_HASH_5, 1_800_001_900L, 1, 1,
                TX_HASH_STAGE_2_REJ, null, 2, STATION, REPORT_HASH_2_REJECT, "bafy-2-rej", null);
        apply(List.of(stage2Rej), 5, BLOCK_HASH_5, 1_800_001_900L);

        UUID waitingQaCmd = insertCommand(
                "STAGE", 2, STATION, REPORT_HASH_2_WAITING, BATCH_ID, null, "WAITING_FOR_QA");
        jdbc.update(
                """
                INSERT INTO qa_approvals (
                    id, command_id, operator_address, approval_deadline,
                    signature, status, created_at)
                VALUES (?, ?, ?, 1800003000, '0xdeadbeef', 'PENDING', ?)
                """,
                UUID.randomUUID(),
                waitingQaCmd,
                QA_OPERATOR,
                Timestamp.from(CREATED_AT));

        // Before stage 2 completes on-chain, WAITING_FOR_QA candidate + approval must be invisible publicly.
        assertThat(batchQueryService.findByBatchNumber("B-2026-0001").nextStage()).isEqualTo(2);
        assertThat(batchQueryService.findHistory(BATCH_ID, 10, null).items())
                .extracting(BatchHistoryPageView.HistoryEntryView::reportHash)
                .doesNotContain(REPORT_HASH_0_EXPIRED, REPORT_HASH_2_WAITING);

        // Now move waiting command out of active slot (simulating completion of stage 2 + stage 3).
        jdbc.update("DELETE FROM qa_approvals WHERE command_id = ?", waitingQaCmd);
        jdbc.update("DELETE FROM commands WHERE id = ?", waitingQaCmd);
        UUID stage2Cmd = insertCommand("STAGE", 2, STATION, REPORT_HASH_2_OK, BATCH_ID, null, "SUBMITTED");
        UUID stage3Cmd = insertCommand("STAGE", 3, STATION, REPORT_HASH_3_OK, BATCH_ID, null, "SUBMITTED");
        insertAttempt(stage2Cmd, TX_HASH_STAGE_2_OK, 4);
        insertAttempt(stage3Cmd, TX_HASH_STAGE_3_OK, 5);

        ChainEvent stage2Ok = indexerPayloadEvent("StageCompleted", 6, BLOCK_HASH_6, 1_800_002_000L, 0, 0,
                TX_HASH_STAGE_2_OK, null, 2, STATION, REPORT_HASH_2_OK, "bafy-2-ok", QA_OPERATOR);
        ChainEvent stage3Ok = indexerPayloadEvent("StageCompleted", 7, BLOCK_HASH_7, 1_800_002_100L, 0, 0,
                TX_HASH_STAGE_3_OK, null, 3, STATION, REPORT_HASH_3_OK, "bafy-3-ok", null);
        apply(List.of(stage2Ok, stage3Ok), 7, BLOCK_HASH_7, 1_800_002_100L);

        // Batch summary by number and by id shows nextStage=4 (DELIVERY) and completed=false after stage 3.
        BatchView summaryByNumber = batchQueryService.findByBatchNumber("B-2026-0001");
        BatchView summaryById = batchQueryService.findByBatchId(BATCH_ID);
        assertThat(summaryByNumber.completed()).isFalse();
        assertThat(summaryByNumber.nextStage()).isEqualTo(4);
        assertThat(summaryById).isEqualTo(summaryByNumber);

        // Paginate through all 7 canonical history entries with limit=2 (4 pages, no gaps or duplicates).
        List<BatchHistoryPageView.HistoryEntryView> collected = new ArrayList<>();
        String cursor = null;
        do {
            BatchHistoryPageView page = batchQueryService.findHistory(BATCH_ID, 2, cursor);
            collected.addAll(page.items());
            cursor = page.nextCursor();
        } while (cursor != null);

        assertThat(collected).hasSize(7);
        assertThat(collected).extracting(BatchHistoryPageView.HistoryEntryView::stageId)
                .containsExactly(0, 0, 0, 1, 2, 2, 3);
        assertThat(collected).extracting(BatchHistoryPageView.HistoryEntryView::outcome)
                .containsExactly(
                        "REJECTED", "REJECTED", "COMPLETED", "COMPLETED", "REJECTED", "COMPLETED", "COMPLETED");
        assertThat(collected).extracting(BatchHistoryPageView.HistoryEntryView::qaOperator)
                .containsExactly(null, null, null, null, null, QA_OPERATOR, null);
        assertThat(collected).extracting(BatchHistoryPageView.HistoryEntryView::blockTimestamp)
                .containsExactly(
                        1_800_001_012L,
                        1_800_001_012L,
                        1_800_001_800L,
                        1_800_001_900L,
                        1_800_001_900L,
                        1_800_002_000L,
                        1_800_002_100L);

        // Selective rewind of block 7 rewinds ONLY stage 3, keeping stages 0..2 and their timestamps intact!
        eventStore.rewind(DEPLOYMENT, 6, BLOCK_HASH_6, 1_800_002_000L);

        BatchView afterStage3Rewind = batchQueryService.findByBatchNumber("B-2026-0001");
        assertThat(afterStage3Rewind.completed()).isFalse();
        assertThat(afterStage3Rewind.nextStage()).isEqualTo(3);
        assertThat(commandStatus(stage2Cmd)).isEqualTo("CONFIRMED");
        assertThat(commandStatus(stage3Cmd)).isEqualTo("FAILED");
        assertThat(commandFailureCode(stage3Cmd)).isEqualTo("CHAIN_REORG");

        BatchHistoryPageView remainingHistory = batchQueryService.findHistory(BATCH_ID, 10, null);
        assertThat(remainingHistory.items()).hasSize(6);
        assertThat(remainingHistory.items().getLast().stageId()).isEqualTo(2);
        assertThat(remainingHistory.items().getLast().outcome()).isEqualTo("COMPLETED");
        assertThat(remainingHistory.items().getLast().qaOperator()).isEqualTo(QA_OPERATOR);
        assertThat(remainingHistory.items().getLast().blockTimestamp()).isEqualTo(1_800_002_000L);
    }

    @Test
    void dec18GenealogyDeliveryCheckpointsDppInstantRecallAndAtomicRewind() throws Exception {
        String screwsId = "0x" + "01".repeat(32);
        String cellsId = "0x" + "02".repeat(32);
        String batteryId = "0x" + "03".repeat(32);
        String ebikeId = "0x" + "04".repeat(32);
        String dppBatteryHash = "0x" + "d1".repeat(32);
        String dppEbikeHash = "0x" + "d2".repeat(32);
        String recallHash = "0x" + "e1".repeat(32);

        // Block 1: Level 0 parts (SCREWS, CELLS) + Level 1 BATTERY (linked to SCREWS + CELLS) + DPP
        apply(
                List.of(
                        dec18Event("BatchCreated", 1, BLOCK_HASH_1, 1_800_000_100L, 0, 0,
                                "0x" + "f1".repeat(32), screwsId, "B-2026-0001", null, null, null, null, null,
                                null, null, null, null, null, null),
                        dec18Event("BatchMetadataSet", 1, BLOCK_HASH_1, 1_800_000_100L, 0, 1,
                                "0x" + "f1".repeat(32), screwsId, null, null, null, null, null, null,
                                "SCREWS", null, null, null, null, null),
                        dec18Event("BatchCreated", 1, BLOCK_HASH_1, 1_800_000_100L, 1, 2,
                                "0x" + "f2".repeat(32), cellsId, "B-2026-0002", null, null, null, null, null,
                                null, null, null, null, null, null),
                        dec18Event("BatchMetadataSet", 1, BLOCK_HASH_1, 1_800_000_100L, 1, 3,
                                "0x" + "f2".repeat(32), cellsId, null, null, null, null, null, null,
                                "CELLS", null, null, null, null, null),
                        dec18Event("BatchCreated", 1, BLOCK_HASH_1, 1_800_000_100L, 2, 4,
                                "0x" + "f3".repeat(32), batteryId, "B-2026-0005", null, null, null, null, null,
                                null, null, null, null, null, null),
                        dec18Event("BatchMetadataSet", 1, BLOCK_HASH_1, 1_800_000_100L, 2, 5,
                                "0x" + "f3".repeat(32), batteryId, null, null, null, null, null, null,
                                "BATTERY", dppBatteryHash, "bafy-dpp-battery-lmt", null, null, null),
                        dec18Event("BatchComponentLinked", 1, BLOCK_HASH_1, 1_800_000_100L, 2, 6,
                                "0x" + "f3".repeat(32), batteryId, null, null, null, null, null, null,
                                null, null, null, screwsId, null, null),
                        dec18Event("BatchComponentLinked", 1, BLOCK_HASH_1, 1_800_000_100L, 2, 7,
                                "0x" + "f3".repeat(32), batteryId, null, null, null, null, null, null,
                                null, null, null, cellsId, null, null)),
                1,
                BLOCK_HASH_1,
                1_800_000_100L);

        // Block 2: EBIKE linked to BATTERY and SCREWS + inter-factory IN_TRANSIT + final DELIVERY stage 4
        apply(
                List.of(
                        dec18Event("BatchCreated", 2, BLOCK_HASH_2, 1_800_000_200L, 0, 0,
                                "0x" + "f4".repeat(32), ebikeId, "B-2026-0006", null, null, null, null, null,
                                null, null, null, null, null, null),
                        dec18Event("BatchMetadataSet", 2, BLOCK_HASH_2, 1_800_000_200L, 0, 1,
                                "0x" + "f4".repeat(32), ebikeId, null, null, null, null, null, null,
                                "EBIKE", dppEbikeHash, "bafy-dpp-ebike-espr", null, null, null),
                        dec18Event("BatchComponentLinked", 2, BLOCK_HASH_2, 1_800_000_200L, 0, 2,
                                "0x" + "f4".repeat(32), ebikeId, null, null, null, null, null, null,
                                null, null, null, batteryId, null, null),
                        dec18Event("BatchComponentLinked", 2, BLOCK_HASH_2, 1_800_000_200L, 1, 3,
                                "0x" + "f5".repeat(32), ebikeId, null, null, null, null, null, null,
                                null, null, null, screwsId, null, null),
                        dec18Event("TransitCheckpointRecorded", 2, BLOCK_HASH_2, 1_800_000_200L, 2, 4,
                                "0x" + "f6".repeat(32), ebikeId, null, 4, STATION, null,
                                "0x" + "b1".repeat(32), "bafy-rotterdam-port",
                                null, null, null, null, null, null),
                        dec18Event("StageCompleted", 2, BLOCK_HASH_2, 1_800_000_200L, 3, 5,
                                "0x" + "f7".repeat(32), ebikeId, null, 4, STATION, null,
                                "0x" + "b2".repeat(32), "bafy-warsaw-shop-delivered",
                                null, null, null, null, null, null)),
                2,
                BLOCK_HASH_2,
                1_800_000_200L);

        // Verify BatchView fields (EU DPP + counts + completed after stage 4 DELIVERY)
        BatchView ebikeView = batchQueryService.findByBatchNumber("B-2026-0006");
        assertThat(ebikeView.productType()).isEqualTo("EBIKE");
        assertThat(ebikeView.dppMetadataHash()).isEqualTo(dppEbikeHash);
        assertThat(ebikeView.dppIpfsCid()).isEqualTo("bafy-dpp-ebike-espr");
        assertThat(ebikeView.componentCount()).isEqualTo(2);
        assertThat(ebikeView.usedInCount()).isZero();
        assertThat(ebikeView.completed()).isTrue();
        assertThat(ebikeView.nextStage()).isNull();

        // Verify DELIVERY history with IN_TRANSIT followed by COMPLETED
        BatchHistoryPageView ebikeHistory = batchQueryService.findHistory(ebikeId, 10, null);
        assertThat(ebikeHistory.items()).extracting(
                        BatchHistoryPageView.HistoryEntryView::stageCode,
                        BatchHistoryPageView.HistoryEntryView::outcome)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("DELIVERY", "IN_TRANSIT"),
                        org.assertj.core.groups.Tuple.tuple("DELIVERY", "COMPLETED"));

        // Verify paginated /components + productType filter + /used-in (many-to-many SCREWS)
        BatchGenealogyPageView compPage1 = batchQueryService.findComponents(ebikeId, 1, null, null);
        assertThat(compPage1.items()).hasSize(1);
        assertThat(compPage1.items().getFirst().batchNumber()).isEqualTo("B-2026-0005");
        assertThat(compPage1.nextCursor()).isNotNull();

        BatchGenealogyPageView compPage2 =
                batchQueryService.findComponents(ebikeId, 1, compPage1.nextCursor(), null);
        assertThat(compPage2.items()).hasSize(1);
        assertThat(compPage2.items().getFirst().batchNumber()).isEqualTo("B-2026-0001");
        assertThat(compPage2.nextCursor()).isNull();

        BatchGenealogyPageView screwsOnly = batchQueryService.findComponents(ebikeId, 10, null, "SCREWS");
        assertThat(screwsOnly.items()).extracting(BatchGenealogyPageView.Item::batchNumber)
                .containsExactly("B-2026-0001");

        BatchGenealogyPageView screwsUsedIn = batchQueryService.findUsedIn(screwsId, 10, null, null);
        assertThat(screwsUsedIn.items()).extracting(BatchGenealogyPageView.Item::batchNumber)
                .containsExactly("B-2026-0005", "B-2026-0006");

        // Block 3: Instant Recall on CELLS (B-2026-0002)
        apply(
                List.of(dec18Event("BatchRecalled", 3, BLOCK_HASH_3, 1_800_000_300L, 0, 0,
                        "0x" + "f8".repeat(32), cellsId, null, null, null, null, null, null,
                        null, null, null, null, recallHash, "bafy-cells-overheat")),
                3,
                BLOCK_HASH_3,
                1_800_000_300L);

        // Impact Analysis upward (CELLS -> BATTERY depth 1 -> EBIKE depth 2 with last DELIVERY checkpoint)
        BatchImpactView impact = batchQueryService.findImpact(cellsId);
        assertThat(impact.sourceRecalled()).isTrue();
        assertThat(impact.impactedBatches()).extracting(
                        BatchImpactView.ImpactedBatch::depth,
                        BatchImpactView.ImpactedBatch::batchNumber,
                        BatchImpactView.ImpactedBatch::lastStageCode,
                        BatchImpactView.ImpactedBatch::lastOutcome)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(1, "B-2026-0005", null, null),
                        org.assertj.core.groups.Tuple.tuple(2, "B-2026-0006", "DELIVERY", "COMPLETED"));

        // Recall status downward on EBIKE (not directly recalled, but component CELLS at depth 2 IS recalled!)
        BatchRecallStatusView ebikeRecall = batchQueryService.findRecallStatus(ebikeId);
        assertThat(ebikeRecall.directlyRecalled()).isFalse();
        assertThat(ebikeRecall.anyComponentRecalled()).isTrue();
        assertThat(ebikeRecall.recalledComponents()).extracting(
                        BatchRecallStatusView.RecalledComponent::depth,
                        BatchRecallStatusView.RecalledComponent::batchNumber,
                        BatchRecallStatusView.RecalledComponent::recallReasonCid)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(2, "B-2026-0002", "bafy-cells-overheat"));

        // Atomic rewind to block 1 rolls back recall (block 3), ebike + its component links + delivery (block 2)!
        eventStore.rewind(DEPLOYMENT, 1, BLOCK_HASH_1, 1_800_000_100L);

        assertThat(batchQueryService.findByBatchNumber("B-2026-0002").recalled()).isFalse();
        assertThat(batchQueryService.findRecallStatus(batteryId).anyComponentRecalled()).isFalse();
        assertThat(batchQueryService.findUsedIn(screwsId, 10, null, null).items())
                .extracting(BatchGenealogyPageView.Item::batchNumber)
                .containsExactly("B-2026-0005");
        assertThatThrownBy(() -> batchQueryService.findComponents(ebikeId, 1, compPage1.nextCursor(), null))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void correlatesLinkRecallAndTransitEventsAndStoresNullOutcomeForTransit() throws Exception {
        String componentId = "0x" + "31".repeat(32);
        String reasonHash = "0x" + "32".repeat(32);
        String reasonCid = "bafy-recall-reason";
        String transitHash = "0x" + "33".repeat(32);
        String transitCid = "bafy-transit";
        String linkTx = "0x" + "f1".repeat(32);
        String recallTx = "0x" + "f2".repeat(32);
        String transitTx = "0x" + "f3".repeat(32);
        UUID linkCommand = insertCommand(
                "LINK_COMPONENTS", null, null, null, BATCH_ID, null, "SUBMITTED");
        jdbc.update("UPDATE commands SET report_json = ? WHERE id = ?",
                "{\"componentBatchIds\":[\"" + componentId + "\"]}", linkCommand);
        UUID recallCommand = insertCommand(
                "RECALL_BATCH", null, null, reasonHash, BATCH_ID, null, "SUBMITTED");
        jdbc.update("UPDATE commands SET cid = ?, report_json = ? WHERE id = ?",
                reasonCid,
                "{\"reasonHash\":\"" + reasonHash + "\",\"reasonCid\":\"" + reasonCid + "\"}",
                recallCommand);
        UUID transitCommand = insertCommand(
                "STAGE", 1, STATION, transitHash, BATCH_ID, null, "SUBMITTED");
        jdbc.update("UPDATE commands SET cid = ? WHERE id = ?", transitCid, transitCommand);
        insertAttempt(linkCommand, linkTx, 0);
        insertAttempt(recallCommand, recallTx, 1);
        insertAttempt(transitCommand, transitTx, 2);

        apply(
                List.of(
                        dec18Event("BatchComponentLinked", 1, BLOCK_HASH_1, 1_800_000_100L, 0, 0,
                                linkTx, BATCH_ID, null, null, null, null, null, null,
                                null, null, null, componentId, null, null),
                        dec18Event("BatchRecalled", 1, BLOCK_HASH_1, 1_800_000_100L, 1, 1,
                                recallTx, BATCH_ID, null, null, null, null, null, null,
                                null, null, null, null, reasonHash, reasonCid),
                        dec18Event("TransitCheckpointRecorded", 1, BLOCK_HASH_1, 1_800_000_100L, 2, 2,
                                transitTx, BATCH_ID, null, 1, STATION, null, transitHash, transitCid,
                                null, null, null, null, null, null)),
                1,
                BLOCK_HASH_1,
                1_800_000_100L);

        assertThat(commandStatus(linkCommand)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(linkCommand)).isEqualTo("ACCEPTED");
        assertThat(commandStatus(recallCommand)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(recallCommand)).isEqualTo("ACCEPTED");
        assertThat(commandStatus(transitCommand)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(transitCommand)).isNull();
    }

    private ChainEvent dec18Event(
            String type,
            long block,
            String blockHash,
            long blockTimestamp,
            long txIndex,
            long logIndex,
            String txHash,
            String batchId,
            String batchNumber,
            Integer stage,
            String station,
            String qaOperator,
            String reportHash,
            String cid,
            String productType,
            String dppMetadataHash,
            String dppIpfsCid,
            String componentBatchId,
            String recallReasonHash,
            String recallReasonCid) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("eventType", type);
        payload.put("batchId", batchId);
        payload.put("batchNumber", batchNumber);
        payload.put("stageId", stage);
        payload.put("stationAddress", station);
        payload.put("qaOperator", qaOperator);
        payload.put("reportHash", reportHash);
        payload.put("cid", cid);
        payload.put("productType", productType);
        payload.put("dppMetadataHash", dppMetadataHash);
        payload.put("dppIpfsCid", dppIpfsCid);
        payload.put("componentBatchId", componentBatchId);
        payload.put("recallReasonHash", recallReasonHash);
        payload.put("recallReasonCid", recallReasonCid);
        return new ChainEvent(
                type,
                block,
                blockHash,
                blockTimestamp,
                txIndex,
                logIndex,
                txHash,
                batchId,
                batchNumber,
                stage,
                station,
                qaOperator,
                reportHash,
                cid,
                productType,
                dppMetadataHash,
                dppIpfsCid,
                componentBatchId,
                recallReasonHash,
                recallReasonCid,
                objectMapper.writeValueAsString(payload));
    }

    private void apply(List<ChainEvent> events, long block, String hash, long timestamp) {
        eventStore.applyRange(DEPLOYMENT, events, block, hash, timestamp, List.of());
    }

    private UUID insertCommand(
            String type,
            Integer stageId,
            String station,
            String reportHash,
            String batchId,
            String batchNumber,
            String status) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO commands (
                    id, chain_id, contract_address, type, owner_address, batch_id, batch_number,
                    stage_id, station_address, station_certificate_id, report_hash,
                    station_signature, signed_payload_digest, deadline, qa_passed,
                    status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, '0x1234', ?, 1800000000, FALSE,
                        ?, ?, ?)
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
                stageId == null ? null : "0x" + "77".repeat(32),
                reportHash,
                stageId == null ? null : "0x" + id.toString().replace("-", "").repeat(2),
                status,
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
                VALUES (?, ?, ?, ?, ?, '0x02f8', ?, 1, 2, 21000, ?)
                """,
                UUID.randomUUID(),
                commandId,
                OWNER,
                nonce,
                txHash,
                "0x" + "33".repeat(32),
                Timestamp.from(CREATED_AT));
    }

    private ChainEvent indexerPayloadEvent(
            String type,
            long block,
            String blockHash,
            long blockTimestamp,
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
                blockTimestamp,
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
