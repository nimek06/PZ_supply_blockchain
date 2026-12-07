package pl.pz.supplyblockchain.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import pl.pz.supplyblockchain.application.ports.BatchHistoryRepository;
import pl.pz.supplyblockchain.application.ports.BatchProjection;
import pl.pz.supplyblockchain.application.ports.BatchProjectionRepository;
import pl.pz.supplyblockchain.application.ports.HistoryCursorPosition;
import pl.pz.supplyblockchain.application.ports.StageHistoryEntry;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;

class BatchQueryServiceTest {

    private static final String CONTRACT = "0x5fbdb2315678afecb367f032d93f642f64180aa3";
    private static final String BATCH_ID =
            "0xbd23cd342e8d6764ba34c70b9da72967ec708e76f1acf807f196c4557b5e635b";
    private static final String OTHER_BATCH_ID = "0x" + "99".repeat(32);
    private static final String BATCH_NUMBER = "B-2026-0001";
    private static final String STATION = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final String QA_OPERATOR = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private static final String ZERO_ADDRESS = "0x0000000000000000000000000000000000000000";

    private final BatchProjectionRepository projectionRepository = mock(BatchProjectionRepository.class);
    private final BatchHistoryRepository historyRepository = mock(BatchHistoryRepository.class);
    private final BatchQueryService service = new BatchQueryService(
            projectionRepository,
            historyRepository,
            new ChainProperties(31337, CONTRACT, "SupplyChain", "1", 3600));

    @Test
    void batchIdQueryUsesTheIndexedProjectionAndItsFreshness() {
        when(projectionRepository.findByBatchId(serviceDeploymentId(), BATCH_ID))
                .thenReturn(Optional.of(new BatchProjection(BATCH_ID, BATCH_NUMBER, 1, false, 18, false)));

        var view = service.findByBatchId(BATCH_ID);

        assertThat(view.batchNumber()).isEqualTo(BATCH_NUMBER);
        assertThat(view.nextStage()).isEqualTo(1);
        assertThat(view.projection().lastIndexedBlock()).isEqualTo(18);
        assertThat(view.projection().stale()).isFalse();
    }

    @Test
    void completedBatchAfterStage3HasCompletedTrueAndNullNextStageByNumberAndId() {
        BatchProjection completedProjection =
                new BatchProjection(BATCH_ID, BATCH_NUMBER, 4, true, 22, false);
        when(projectionRepository.findByBatchNumber(serviceDeploymentId(), BATCH_NUMBER))
                .thenReturn(Optional.of(completedProjection));
        when(projectionRepository.findByBatchId(serviceDeploymentId(), BATCH_ID))
                .thenReturn(Optional.of(completedProjection));

        var byNumber = service.findByBatchNumber(BATCH_NUMBER);
        var byId = service.findByBatchId(BATCH_ID);

        assertThat(byNumber.completed()).isTrue();
        assertThat(byNumber.nextStage()).isNull();
        assertThat(byId.completed()).isTrue();
        assertThat(byId.nextStage()).isNull();
    }

    @Test
    void unknownBatchIsNotServedFromPendingCommands() {
        when(projectionRepository.findByBatchId(serviceDeploymentId(), BATCH_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findByBatchId(BATCH_ID))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void historyReturnsEmptyListWithFreshnessForBatchWithoutStages() {
        when(projectionRepository.findByBatchId(serviceDeploymentId(), BATCH_ID))
                .thenReturn(Optional.of(new BatchProjection(BATCH_ID, BATCH_NUMBER, 0, false, 10, false)));
        when(historyRepository.findCanonicalStageEvents(serviceDeploymentId(), BATCH_ID, null, 51))
                .thenReturn(List.of());

        var page = service.findHistory(BATCH_ID, null, null);

        assertThat(page.items()).isEmpty();
        assertThat(page.nextCursor()).isNull();
        assertThat(page.projection().lastIndexedBlock()).isEqualTo(10);
        assertThat(page.projection().requiredConfirmations()).isEqualTo(1);
        assertThat(page.projection().stale()).isFalse();
    }

    @Test
    void historyMapsStageCodesBlockTimestampsConfirmationsNullQaOperatorAndPaginationCursor() {
        when(projectionRepository.findByBatchId(serviceDeploymentId(), BATCH_ID))
                .thenReturn(Optional.of(new BatchProjection(BATCH_ID, BATCH_NUMBER, 4, true, 16, true)));
        StageHistoryEntry first = entry(0, "COMPLETED", ZERO_ADDRESS, 11, 1_800_000_110L, 0, 1, "a1");
        StageHistoryEntry second = entry(1, "REJECTED", QA_OPERATOR, 12, 1_800_000_120L, 1, 2, "a2");
        StageHistoryEntry third = entry(1, "COMPLETED", ZERO_ADDRESS, 13, 1_800_000_130L, 0, 0, "a3");
        StageHistoryEntry fourth = entry(2, "COMPLETED", QA_OPERATOR, 15, 1_800_000_150L, 0, 0, "a4");
        StageHistoryEntry fifth = entry(3, "COMPLETED", ZERO_ADDRESS, 16, 1_800_000_160L, 0, 0, "a5");
        when(historyRepository.findCanonicalStageEvents(serviceDeploymentId(), BATCH_ID, null, 3))
                .thenReturn(List.of(first, second, third));

        var page = service.findHistory(BATCH_ID, 2, null);

        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(0).stageCode()).isEqualTo("PREPARATION");
        assertThat(page.items().get(0).blockTimestamp()).isEqualTo(1_800_000_110L);
        assertThat(page.items().get(0).qaOperator()).isNull();
        assertThat(page.items().get(0).confirmations()).isEqualTo(6);
        assertThat(page.items().get(0).confirmed()).isTrue();
        assertThat(page.items().get(1).stageCode()).isEqualTo("ASSEMBLY");
        assertThat(page.items().get(1).outcome()).isEqualTo("REJECTED");
        assertThat(page.items().get(1).blockTimestamp()).isEqualTo(1_800_000_120L);
        assertThat(page.items().get(1).qaOperator()).isNull();
        assertThat(page.items().get(1).confirmations()).isEqualTo(5);
        assertThat(page.nextCursor()).isNotBlank();
        assertThat(page.projection().stale()).isTrue();

        HistoryCursorPosition expectedCursor = new HistoryCursorPosition(12, 1, 2, "0x" + "a2".repeat(32));
        when(historyRepository.existsCanonicalCursor(serviceDeploymentId(), BATCH_ID, expectedCursor))
                .thenReturn(true);
        when(historyRepository.findCanonicalStageEvents(serviceDeploymentId(), BATCH_ID, expectedCursor, 4))
                .thenReturn(List.of(third, fourth, fifth));

        var nextPage = service.findHistory(BATCH_ID, 3, page.nextCursor());

        assertThat(nextPage.items()).hasSize(3);
        assertThat(nextPage.items().get(0).stageCode()).isEqualTo("ASSEMBLY");
        assertThat(nextPage.items().get(0).outcome()).isEqualTo("COMPLETED");
        assertThat(nextPage.items().get(0).blockTimestamp()).isEqualTo(1_800_000_130L);
        assertThat(nextPage.items().get(1).stageCode()).isEqualTo("QUALITY_CONTROL");
        assertThat(nextPage.items().get(1).qaOperator()).isEqualTo(QA_OPERATOR);
        assertThat(nextPage.items().get(1).blockTimestamp()).isEqualTo(1_800_000_150L);
        assertThat(nextPage.items().get(2).stageCode()).isEqualTo("PACKAGING");
        assertThat(nextPage.items().get(2).qaOperator()).isNull();
        assertThat(nextPage.items().get(2).blockTimestamp()).isEqualTo(1_800_000_160L);
        assertThat(nextPage.items().get(2).confirmations()).isEqualTo(1);
        assertThat(nextPage.items().get(2).confirmed()).isTrue();
        assertThat(nextPage.nextCursor()).isNull();
    }

    @Test
    void historyRejectsStaleCursorAfterReorg() {
        when(projectionRepository.findByBatchId(serviceDeploymentId(), BATCH_ID))
                .thenReturn(Optional.of(new BatchProjection(BATCH_ID, BATCH_NUMBER, 1, false, 15, false)));
        HistoryCursorPosition cursor = new HistoryCursorPosition(12, 0, 1, "0x" + "bb".repeat(32));
        when(historyRepository.existsCanonicalCursor(serviceDeploymentId(), BATCH_ID, cursor))
                .thenReturn(false);

        String encoded = encodeCursor(31337, CONTRACT, BATCH_ID, 12, 0, 1, "0x" + "bb".repeat(32));

        assertThatThrownBy(() -> service.findHistory(BATCH_ID, 10, encoded))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.CURSOR_STALE);
    }

    @Test
    void historyRejectsInvalidLimitInvalidCursorAndUnknownBatch() {
        assertThatThrownBy(() -> service.findHistory(BATCH_ID, 0, null))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThatThrownBy(() -> service.findHistory(BATCH_ID, 101, null))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThatThrownBy(() -> service.findHistory(BATCH_ID, 10, "not-valid-cursor"))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_REQUEST);

        String wrongBatchCursor = encodeCursor(31337, CONTRACT, OTHER_BATCH_ID, 12, 0, 1, "0x" + "bb".repeat(32));
        assertThatThrownBy(() -> service.findHistory(BATCH_ID, 10, wrongBatchCursor))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_REQUEST);

        when(projectionRepository.findByBatchId(serviceDeploymentId(), BATCH_ID))
                .thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.findHistory(BATCH_ID, 10, null))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    private static StageHistoryEntry entry(
            int stageId,
            String outcome,
            String qaOperator,
            long blockNumber,
            long blockTimestamp,
            long txIndex,
            long logIndex,
            String hashByte) {
        return new StageHistoryEntry(
                stageId,
                outcome,
                "0x" + hashByte.repeat(32),
                "bafy-stage-" + stageId,
                STATION,
                qaOperator,
                "0x" + hashByte.repeat(32),
                blockNumber,
                "0x" + hashByte.repeat(32),
                blockTimestamp,
                txIndex,
                logIndex);
    }

    private static String encodeCursor(
            long chainId,
            String contract,
            String batchId,
            long blockNumber,
            long txIndex,
            long logIndex,
            String blockHash) {
        String raw = String.join(
                "|",
                "v1",
                Long.toString(chainId),
                contract,
                batchId,
                Long.toString(blockNumber),
                Long.toString(txIndex),
                Long.toString(logIndex),
                blockHash);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private DeploymentId serviceDeploymentId() {
        return new DeploymentId(31337, CONTRACT);
    }
}
