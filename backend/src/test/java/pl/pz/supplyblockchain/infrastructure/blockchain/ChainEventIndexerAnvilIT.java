package pl.pz.supplyblockchain.infrastructure.blockchain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.ECKeyPair;
import org.web3j.crypto.Hash;
import org.web3j.crypto.Sign;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameter;
import org.web3j.protocol.core.DefaultBlockParameterName;
import org.web3j.protocol.core.Request;
import org.web3j.protocol.core.Response;
import org.web3j.protocol.core.methods.response.EthBlock;
import org.web3j.protocol.core.methods.response.EthSendTransaction;
import org.web3j.protocol.core.methods.response.TransactionReceipt;
import org.web3j.protocol.http.HttpService;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.BatchQueryService;
import pl.pz.supplyblockchain.application.batch.BatchHistoryPageView;
import pl.pz.supplyblockchain.application.batch.BatchView;
import pl.pz.supplyblockchain.application.ports.ChainEventStore;
import pl.pz.supplyblockchain.application.ports.CompleteStageCall;
import pl.pz.supplyblockchain.application.ports.Eip1559Transaction;
import pl.pz.supplyblockchain.application.ports.SignedTransaction;
import pl.pz.supplyblockchain.config.ChainIndexerProperties;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import tools.jackson.databind.ObjectMapper;

/**
 * End-to-end W6-01..W6-03 verification on a live local Anvil (chainId 31337, prepared by
 * {@code contracts/script/deploy-local.sh}) and PostgreSQL:
 * <ul>
 *   <li>expired signature reverts on Anvil after {@code evm_setNextBlockTimestamp} and the indexer
 *       creates no completion projection for the reverted transaction;</li>
 *   <li>resubmission after {@code StageRejected} and after deadline expiry produces canonical
 *       ordered history across stages {@code 0..3} (including two-key QA approval on stage 2)
 *       with exact on-chain {@code blockTimestamp}s;</li>
 *   <li>Anvil {@code evm_revert} + alternate block triggers selective {@code rewind} of only the
 *       reverted stage while keeping earlier stages and timestamps intact.</li>
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "TEST_RPC_URL", matches = ".+")
class ChainEventIndexerAnvilIT {

    private static final long CHAIN_ID = 31337L;
    private static final String CONTRACT = "0x5fbdb2315678afecb367f032d93f642f64180aa3";

    // Public Anvil development keys (chainId 31337 only): #1 station, #2 QA, #3 relayer/operator.
    private static final Credentials STATION_CREDENTIALS =
            Credentials.create("0x59c6995e998f97a5a0044966f0945389dc9e86dae88c7a8412f4603b6b78690d");
    private static final Credentials QA_CREDENTIALS =
            Credentials.create("0x5de4111afa1a4b94908f83103eb1f1706367c2e68ca870fc3fb9a804cdab365a");
    private static final Credentials RELAYER_CREDENTIALS =
            Credentials.create("0x7c852118294e51e653712a81e05800f419141751be58f605c371e15141b007a6");

    private static final String DOMAIN_TYPE =
            "EIP712Domain(string name,string version,uint256 chainId,address verifyingContract)";
    private static final String STAGE_COMPLETION_TYPE =
            "StageCompletion(bytes32 batchId,uint32 stageId,bytes32 reportHash,bool qaPassed,uint256 deadline)";
    private static final String STAGE_APPROVAL_TYPE =
            "StageApproval(bytes32 batchId,uint32 stageId,bytes32 reportHash,uint256 deadline)";

    @Autowired
    private ChainEventStore eventStore;

    @Autowired
    private BatchQueryService batchQueryService;

    @Autowired
    private ChainProperties chainProperties;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    private final Eip1559TransactionSigner txSigner = new Eip1559TransactionSigner();
    private final CreateBatchCallEncoder createBatchEncoder = new CreateBatchCallEncoder();
    private final CompleteStageCallEncoder completeStageEncoder = new CompleteStageCallEncoder();

    private HttpService httpService;
    private Web3j web3j;
    private String initialSnapshotId;

    @BeforeEach
    void setUp() throws Exception {
        cleanDb();
        httpService = new HttpService(System.getenv("TEST_RPC_URL"));
        web3j = Web3j.build(httpService);
        long actualChainId = web3j.ethChainId().send().getChainId().longValueExact();
        assertThat(actualChainId).isEqualTo(CHAIN_ID);
        String code = web3j.ethGetCode(CONTRACT, DefaultBlockParameterName.LATEST).send().getCode();
        Assumptions.assumeFalse(
                code == null || "0x".equalsIgnoreCase(code) || "0x0".equalsIgnoreCase(code),
                "SupplyChain must be deployed on Anvil at " + CONTRACT + " via deploy-local.sh");
        initialSnapshotId = rpcString("evm_snapshot", List.of());
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            if (httpService != null && initialSnapshotId != null) {
                rpcBoolean("evm_revert", List.of(initialSnapshotId));
            }
        } finally {
            if (web3j != null) {
                web3j.shutdown();
            }
        }
    }

    @Test
    void expiredSignatureRevertsOnAnvilWithoutCompletionAndResubmissionBuildsFullHistoryAndRewindsSelectively()
            throws Exception {
        long startBlock = web3j.ethBlockNumber().send().getBlockNumber().longValueExact() + 1L;
        ChainEventIndexer indexer = new ChainEventIndexer(
                web3j,
                chainProperties,
                new ChainIndexerProperties(true, Math.max(1L, startBlock), 2000, 10000, 64, 3600),
                eventStore,
                objectMapper);

        String batchNumber = "B-2026-0603";
        String batchId = Numeric.toHexString(Hash.sha3(batchNumber.getBytes(StandardCharsets.UTF_8)))
                .toLowerCase(Locale.ROOT);
        String stationAddr = STATION_CREDENTIALS.getAddress().toLowerCase(Locale.ROOT);
        String qaAddr = QA_CREDENTIALS.getAddress().toLowerCase(Locale.ROOT);

        // 1. Create batch on Anvil.
        SignedTransaction createTx = sendContractTx(createBatchEncoder.encode(batchNumber), 150_000L);
        TransactionReceipt createReceipt = awaitReceipt(createTx.transactionHash());
        assertThat(createReceipt.isStatusOK()).isTrue();
        UUID createCmd = insertCommand("CREATE_BATCH", null, null, null, batchId, batchNumber);
        insertAttempt(createCmd, createTx.transactionHash(), 0);

        indexer.pollOnce();
        BatchView createdView = batchQueryService.findByBatchNumber(batchNumber);
        assertThat(createdView.nextStage()).isZero();
        assertThat(createdView.completed()).isFalse();

        // 2. Stage 0 rejected (qaPassed = false) -> CONFIRMED / REJECTED, nextStage remains 0.
        long nowTs = latestBlockTimestamp();
        String rejHash = keccakHex("anvil-stage0-rejected");
        long rejDeadline = nowTs + 300L;
        String rejSig = signStageCompletion(batchId, 0, rejHash, false, rejDeadline, STATION_CREDENTIALS);
        SignedTransaction rejTx = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId, 0, rejHash, false, rejDeadline, "bafy-anvil-0-rej", rejSig, 0L, null)),
                250_000L);
        TransactionReceipt rejReceipt = awaitReceipt(rejTx.transactionHash());
        assertThat(rejReceipt.isStatusOK()).isTrue();
        long rejBlockTs = blockTimestamp(rejReceipt.getBlockNumber().longValueExact());
        UUID rejCmd = insertCommand("STAGE", 0, stationAddr, rejHash, batchId, null);
        insertAttempt(rejCmd, rejTx.transactionHash(), 1);

        indexer.pollOnce();
        assertThat(commandStatus(rejCmd)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(rejCmd)).isEqualTo("REJECTED");
        assertThat(batchQueryService.findByBatchNumber(batchNumber).nextStage()).isZero();

        // 3. Stage 0 positive report signed with deadline, then time advanced past deadline via
        //    evm_setNextBlockTimestamp -> mined transaction reverts on Anvil and emits no completion!
        String expiredHash = keccakHex("anvil-stage0-expired");
        long expiredDeadline = latestBlockTimestamp() + 120L;
        String expiredSig = signStageCompletion(
                batchId, 0, expiredHash, true, expiredDeadline, STATION_CREDENTIALS);
        rpcVoid("evm_setNextBlockTimestamp", List.of(expiredDeadline + 15L));

        SignedTransaction expiredTx = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        0,
                        expiredHash,
                        true,
                        expiredDeadline,
                        "bafy-anvil-0-expired",
                        expiredSig,
                        0L,
                        null)),
                250_000L);
        TransactionReceipt expiredReceipt = awaitReceipt(expiredTx.transactionHash());
        assertThat(expiredReceipt.isStatusOK()).isFalse();
        UUID expiredCmd = insertCommand("STAGE", 0, stationAddr, expiredHash, batchId, null);
        insertAttempt(expiredCmd, expiredTx.transactionHash(), 2);

        indexer.pollOnce();
        // Indexer scanned the reverted block without creating a StageCompleted projection or confirming the command!
        assertThat(commandStatus(expiredCmd)).isEqualTo("SUBMITTED");
        jdbc.update("UPDATE commands SET status = 'FAILED', failure_code = 'TX_REVERTED' WHERE id = ?", expiredCmd);
        assertThat(batchQueryService.findByBatchNumber(batchNumber).nextStage()).isZero();
        assertThat(batchQueryService.findHistory(batchId, 10, null).items()).hasSize(1);

        // 4. Fresh resubmission of stage 0 with a new reportHash & valid deadline succeeds,
        //    followed by stage 1 and two-key QA stage 2.
        long afterExpiryTs = latestBlockTimestamp();
        String ok0Hash = keccakHex("anvil-stage0-resubmitted");
        long d0 = afterExpiryTs + 600L;
        SignedTransaction tx0 = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        0,
                        ok0Hash,
                        true,
                        d0,
                        "bafy-anvil-0-ok",
                        signStageCompletion(batchId, 0, ok0Hash, true, d0, STATION_CREDENTIALS),
                        0L,
                        null)),
                250_000L);
        TransactionReceipt r0 = awaitReceipt(tx0.transactionHash());
        assertThat(r0.isStatusOK()).isTrue();
        long ts0 = blockTimestamp(r0.getBlockNumber().longValueExact());

        String ok1Hash = keccakHex("anvil-stage1-ok");
        long d1 = latestBlockTimestamp() + 600L;
        SignedTransaction tx1 = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        1,
                        ok1Hash,
                        true,
                        d1,
                        "bafy-anvil-1-ok",
                        signStageCompletion(batchId, 1, ok1Hash, true, d1, STATION_CREDENTIALS),
                        0L,
                        null)),
                250_000L);
        TransactionReceipt r1 = awaitReceipt(tx1.transactionHash());
        assertThat(r1.isStatusOK()).isTrue();
        long ts1 = blockTimestamp(r1.getBlockNumber().longValueExact());

        String ok2Hash = keccakHex("anvil-stage2-ok");
        long d2 = latestBlockTimestamp() + 600L;
        long approvalD2 = d2 - 30L;
        SignedTransaction tx2 = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        2,
                        ok2Hash,
                        true,
                        d2,
                        "bafy-anvil-2-ok",
                        signStageCompletion(batchId, 2, ok2Hash, true, d2, STATION_CREDENTIALS),
                        approvalD2,
                        signStageApproval(batchId, 2, ok2Hash, approvalD2, QA_CREDENTIALS))),
                300_000L);
        TransactionReceipt r2 = awaitReceipt(tx2.transactionHash());
        assertThat(r2.isStatusOK()).isTrue();
        long ts2 = blockTimestamp(r2.getBlockNumber().longValueExact());

        indexer.pollOnce();
        String snapshotBeforeStage3 = rpcString("evm_snapshot", List.of());

        // 5. Complete stage 3 -> full batch 0..3 completed!
        String ok3Hash = keccakHex("anvil-stage3-ok");
        long d3 = latestBlockTimestamp() + 600L;
        SignedTransaction tx3 = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        3,
                        ok3Hash,
                        true,
                        d3,
                        "bafy-anvil-3-ok",
                        signStageCompletion(batchId, 3, ok3Hash, true, d3, STATION_CREDENTIALS),
                        0L,
                        null)),
                250_000L);
        TransactionReceipt r3 = awaitReceipt(tx3.transactionHash());
        assertThat(r3.isStatusOK()).isTrue();
        long ts3 = blockTimestamp(r3.getBlockNumber().longValueExact());
        UUID stage3Cmd = insertCommand("STAGE", 3, stationAddr, ok3Hash, batchId, null);
        insertAttempt(stage3Cmd, tx3.transactionHash(), 6);

        indexer.pollOnce();

        BatchView afterStage3 = batchQueryService.findByBatchNumber(batchNumber);
        assertThat(afterStage3.completed()).isFalse();
        assertThat(afterStage3.nextStage()).isEqualTo(4);
        assertThat(commandStatus(stage3Cmd)).isEqualTo("CONFIRMED");

        BatchHistoryPageView fullHistory = batchQueryService.findHistory(batchId, 10, null);
        assertThat(fullHistory.items()).hasSize(5);
        assertThat(fullHistory.items()).extracting(BatchHistoryPageView.HistoryEntryView::stageId)
                .containsExactly(0, 0, 1, 2, 3);
        assertThat(fullHistory.items()).extracting(BatchHistoryPageView.HistoryEntryView::outcome)
                .containsExactly("REJECTED", "COMPLETED", "COMPLETED", "COMPLETED", "COMPLETED");
        assertThat(fullHistory.items()).extracting(BatchHistoryPageView.HistoryEntryView::qaOperator)
                .containsExactly(null, null, null, qaAddr, null);
        assertThat(fullHistory.items()).extracting(BatchHistoryPageView.HistoryEntryView::blockTimestamp)
                .containsExactly(rejBlockTs, ts0, ts1, ts2, ts3);

        // 6. Reorg stage 3 via evm_revert + evm_mine -> indexer rewinds ONLY stage 3!
        assertThat(rpcBoolean("evm_revert", List.of(snapshotBeforeStage3))).isTrue();
        rpcVoid("evm_setNextBlockTimestamp", List.of(ts3 + 30L));
        rpcVoid("evm_mine", List.of());

        indexer.pollOnce();

        BatchView afterReorg = batchQueryService.findByBatchNumber(batchNumber);
        assertThat(afterReorg.completed()).isFalse();
        assertThat(afterReorg.nextStage()).isEqualTo(3);
        assertThat(commandStatus(stage3Cmd)).isEqualTo("FAILED");
        assertThat(commandFailureCode(stage3Cmd)).isEqualTo("CHAIN_REORG");

        BatchHistoryPageView historyAfterReorg = batchQueryService.findHistory(batchId, 10, null);
        assertThat(historyAfterReorg.items()).hasSize(4);
        assertThat(historyAfterReorg.items()).extracting(BatchHistoryPageView.HistoryEntryView::stageId)
                .containsExactly(0, 0, 1, 2);
        assertThat(historyAfterReorg.items()).extracting(BatchHistoryPageView.HistoryEntryView::blockTimestamp)
                .containsExactly(rejBlockTs, ts0, ts1, ts2);
    }

    @Test
    void reorgMatrixCoversStageRejectedStage2QaOperatorDeepReorgOutsideAnchorWindowAndCursorStale()
            throws Exception {
        long startBlock = web3j.ethBlockNumber().send().getBlockNumber().longValueExact() + 1L;
        // Small reorgWindowBlocks=2 so we can exercise deep reorg beyond the anchor window on Anvil.
        ChainEventIndexer indexer = new ChainEventIndexer(
                web3j,
                chainProperties,
                new ChainIndexerProperties(true, Math.max(1L, startBlock), 2000, 10000, 2, 3600),
                eventStore,
                objectMapper);

        String batchNumber = "B-2026-0701";
        String batchId = Numeric.toHexString(Hash.sha3(batchNumber.getBytes(StandardCharsets.UTF_8)))
                .toLowerCase(Locale.ROOT);
        String stationAddr = STATION_CREDENTIALS.getAddress().toLowerCase(Locale.ROOT);
        String qaAddr = QA_CREDENTIALS.getAddress().toLowerCase(Locale.ROOT);

        // 1. Create batch and take snapshot before StageRejected.
        SignedTransaction createTx = sendContractTx(createBatchEncoder.encode(batchNumber), 150_000L);
        assertThat(awaitReceipt(createTx.transactionHash()).isStatusOK()).isTrue();
        indexer.pollOnce();

        String snapshotBeforeRejection = rpcString("evm_snapshot", List.of());

        // 2. Reorg of StageRejected: record rejection, index, revert, mine empty block -> rolled back.
        String rejHash = keccakHex("w7-stage0-rejected-reorg");
        long dRej = latestBlockTimestamp() + 300L;
        SignedTransaction rejTx = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        0,
                        rejHash,
                        false,
                        dRej,
                        "bafy-w7-rej",
                        signStageCompletion(batchId, 0, rejHash, false, dRej, STATION_CREDENTIALS),
                        0L,
                        null)),
                250_000L);
        assertThat(awaitReceipt(rejTx.transactionHash()).isStatusOK()).isTrue();
        UUID rejCmd = insertCommand("STAGE", 0, stationAddr, rejHash, batchId, null);
        insertAttempt(rejCmd, rejTx.transactionHash(), 1);

        indexer.pollOnce();
        assertThat(commandStatus(rejCmd)).isEqualTo("CONFIRMED");
        assertThat(commandOutcome(rejCmd)).isEqualTo("REJECTED");
        assertThat(batchQueryService.findHistory(batchId, 10, null).items()).hasSize(1);

        assertThat(rpcBoolean("evm_revert", List.of(snapshotBeforeRejection))).isTrue();
        rpcVoid("evm_mine", List.of());
        indexer.pollOnce();

        assertThat(commandStatus(rejCmd)).isEqualTo("FAILED");
        assertThat(commandFailureCode(rejCmd)).isEqualTo("CHAIN_REORG");
        assertThat(batchQueryService.findHistory(batchId, 10, null).items()).isEmpty();

        // 3. Reorg of Stage 1 + Stage 2 (two-key QA with qaOperator) + CURSOR_STALE + alternate branch.
        String h0 = keccakHex("w7-stage-0");
        long d0 = latestBlockTimestamp() + 600L;
        SignedTransaction tx0 = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        0,
                        h0,
                        true,
                        d0,
                        "bafy-w7-0",
                        signStageCompletion(batchId, 0, h0, true, d0, STATION_CREDENTIALS),
                        0L,
                        null)),
                250_000L);
        assertThat(awaitReceipt(tx0.transactionHash()).isStatusOK()).isTrue();
        indexer.pollOnce();

        String snapshotBeforeStage1 = rpcString("evm_snapshot", List.of());

        String h1Old = keccakHex("w7-stage-1-old");
        long d1Old = latestBlockTimestamp() + 600L;
        SignedTransaction tx1Old = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        1,
                        h1Old,
                        true,
                        d1Old,
                        "bafy-w7-1-old",
                        signStageCompletion(batchId, 1, h1Old, true, d1Old, STATION_CREDENTIALS),
                        0L,
                        null)),
                250_000L);
        assertThat(awaitReceipt(tx1Old.transactionHash()).isStatusOK()).isTrue();

        String stage2OldHash = keccakHex("w7-stage2-old-branch");
        long d2Old = latestBlockTimestamp() + 600L;
        SignedTransaction tx2Old = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        2,
                        stage2OldHash,
                        true,
                        d2Old,
                        "bafy-w7-2-old",
                        signStageCompletion(batchId, 2, stage2OldHash, true, d2Old, STATION_CREDENTIALS),
                        d2Old - 30L,
                        signStageApproval(batchId, 2, stage2OldHash, d2Old - 30L, QA_CREDENTIALS))),
                300_000L);
        assertThat(awaitReceipt(tx2Old.transactionHash()).isStatusOK()).isTrue();
        UUID stage2OldCmd = insertCommand("STAGE", 2, stationAddr, stage2OldHash, batchId, null);
        insertAttempt(stage2OldCmd, tx2Old.transactionHash(), 4);

        indexer.pollOnce();
        assertThat(batchQueryService.findByBatchNumber(batchNumber).nextStage()).isEqualTo(3);
        // Page 1 (limit=2) ends at stage 1 -> nextCursor is anchored to stage 1's block hash.
        BatchHistoryPageView page1BeforeReorg = batchQueryService.findHistory(batchId, 2, null);
        String staleCursor = page1BeforeReorg.nextCursor();
        assertThat(staleCursor).isNotNull();

        // Revert stage 1 + stage 2 -> indexer marks stage2OldCmd FAILED/CHAIN_REORG and invalidates cursor!
        assertThat(rpcBoolean("evm_revert", List.of(snapshotBeforeStage1))).isTrue();
        rpcVoid("evm_setNextBlockTimestamp", List.of(latestBlockTimestamp() + 25L));
        rpcVoid("evm_mine", List.of());
        indexer.pollOnce();

        assertThat(commandStatus(stage2OldCmd)).isEqualTo("FAILED");
        assertThat(commandFailureCode(stage2OldCmd)).isEqualTo("CHAIN_REORG");
        assertThat(batchQueryService.findByBatchNumber(batchNumber).nextStage()).isEqualTo(1);
        assertThatThrownBy(() -> batchQueryService.findHistory(batchId, 2, staleCursor))
                .isInstanceOf(DomainException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.CURSOR_STALE);

        // Now submit an alternate branch for stage 1 and stage 2 (with two-key QA)!
        String h1Alt = keccakHex("w7-stage-1-alt");
        long d1Alt = latestBlockTimestamp() + 600L;
        SignedTransaction tx1Alt = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        1,
                        h1Alt,
                        true,
                        d1Alt,
                        "bafy-w7-1-alt",
                        signStageCompletion(batchId, 1, h1Alt, true, d1Alt, STATION_CREDENTIALS),
                        0L,
                        null)),
                250_000L);
        assertThat(awaitReceipt(tx1Alt.transactionHash()).isStatusOK()).isTrue();

        String stage2AltHash = keccakHex("w7-stage2-alt-branch");
        long d2Alt = latestBlockTimestamp() + 600L;
        SignedTransaction tx2Alt = sendContractTx(
                completeStageEncoder.encode(new CompleteStageCall(
                        batchId,
                        2,
                        stage2AltHash,
                        true,
                        d2Alt,
                        "bafy-w7-2-alt",
                        signStageCompletion(batchId, 2, stage2AltHash, true, d2Alt, STATION_CREDENTIALS),
                        d2Alt - 30L,
                        signStageApproval(batchId, 2, stage2AltHash, d2Alt - 30L, QA_CREDENTIALS))),
                300_000L);
        assertThat(awaitReceipt(tx2Alt.transactionHash()).isStatusOK()).isTrue();
        UUID stage2AltCmd = insertCommand("STAGE", 2, stationAddr, stage2AltHash, batchId, null);
        insertAttempt(stage2AltCmd, tx2Alt.transactionHash(), 5);

        indexer.pollOnce();

        assertThat(commandStatus(stage2AltCmd)).isEqualTo("CONFIRMED");

        BatchHistoryPageView altHistory = batchQueryService.findHistory(batchId, 10, null);
        assertThat(altHistory.items()).hasSize(3);
        assertThat(altHistory.items().get(2).reportHash()).isEqualTo(stage2AltHash);
        assertThat(altHistory.items().get(2).qaOperator()).isEqualTo(qaAddr);

        // 4. Deep reorg beyond anchor window (reorgWindowBlocks = 2): mine 4 blocks, index, revert
        //    all 4 blocks and mine an alternate chain -> full rescan from deploymentBlock!
        String deepSnapshot = rpcString("evm_snapshot", List.of());
        for (int i = 0; i < 4; i++) {
            rpcVoid("evm_mine", List.of());
        }
        indexer.pollOnce();

        assertThat(rpcBoolean("evm_revert", List.of(deepSnapshot))).isTrue();
        for (int i = 0; i < 4; i++) {
            rpcVoid("evm_setNextBlockTimestamp", List.of(latestBlockTimestamp() + 25L));
            rpcVoid("evm_mine", List.of());
        }
        indexer.pollOnce();

        BatchView afterDeepReorg = batchQueryService.findByBatchNumber(batchNumber);
        assertThat(afterDeepReorg.nextStage()).isEqualTo(3);
        assertThat(batchQueryService.findHistory(batchId, 10, null).items()).hasSize(3);
    }

    private SignedTransaction sendContractTx(String calldata, long gasLimit) throws Exception {
        BigInteger nonce = web3j
                .ethGetTransactionCount(RELAYER_CREDENTIALS.getAddress(), DefaultBlockParameterName.PENDING)
                .send()
                .getTransactionCount();
        BigInteger baseFee = web3j.ethGetBlockByNumber(DefaultBlockParameterName.LATEST, false)
                .send()
                .getBlock()
                .getBaseFeePerGas();
        BigInteger priorityFee = BigInteger.valueOf(1_000_000_000L);
        BigInteger maxFee = baseFee.multiply(BigInteger.TWO).add(priorityFee);

        SignedTransaction signed = txSigner.sign(
                new Eip1559Transaction(
                        CHAIN_ID,
                        nonce,
                        BigInteger.valueOf(gasLimit),
                        priorityFee,
                        maxFee,
                        CONTRACT,
                        BigInteger.ZERO,
                        calldata),
                RELAYER_CREDENTIALS);
        EthSendTransaction sent = web3j.ethSendRawTransaction(signed.rawTransaction()).send();
        assertThat(sent.hasError()).as("eth_sendRawTransaction error: %s", sent.getError()).isFalse();
        return signed;
    }

    private TransactionReceipt awaitReceipt(String txHash) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        while (Instant.now().isBefore(deadline)) {
            var response = web3j.ethGetTransactionReceipt(txHash).send();
            if (response.getTransactionReceipt().isPresent()) {
                return response.getTransactionReceipt().orElseThrow();
            }
            Thread.sleep(100);
        }
        throw new AssertionError("transaction " + txHash + " was not mined in time");
    }

    private long latestBlockTimestamp() throws IOException {
        EthBlock block = web3j.ethGetBlockByNumber(DefaultBlockParameterName.LATEST, false).send();
        return block.getBlock().getTimestamp().longValueExact();
    }

    private long blockTimestamp(long blockNumber) throws IOException {
        EthBlock block = web3j
                .ethGetBlockByNumber(DefaultBlockParameter.valueOf(BigInteger.valueOf(blockNumber)), false)
                .send();
        return block.getBlock().getTimestamp().longValueExact();
    }

    private String signStageCompletion(
            String batchId,
            int stageId,
            String reportHash,
            boolean qaPassed,
            long deadline,
            Credentials signer) {
        byte[] structHash = Hash.sha3(concat(
                Hash.sha3(STAGE_COMPLETION_TYPE.getBytes(StandardCharsets.UTF_8)),
                Numeric.hexStringToByteArray(batchId),
                word(BigInteger.valueOf(stageId)),
                Numeric.hexStringToByteArray(reportHash),
                word(qaPassed ? BigInteger.ONE : BigInteger.ZERO),
                word(BigInteger.valueOf(deadline))));
        return signEip712Struct(structHash, signer.getEcKeyPair());
    }

    private String signStageApproval(
            String batchId, int stageId, String reportHash, long deadline, Credentials signer) {
        byte[] structHash = Hash.sha3(concat(
                Hash.sha3(STAGE_APPROVAL_TYPE.getBytes(StandardCharsets.UTF_8)),
                Numeric.hexStringToByteArray(batchId),
                word(BigInteger.valueOf(stageId)),
                Numeric.hexStringToByteArray(reportHash),
                word(BigInteger.valueOf(deadline))));
        return signEip712Struct(structHash, signer.getEcKeyPair());
    }

    private static String signEip712Struct(byte[] structHash, ECKeyPair keyPair) {
        byte[] domainSeparator = Hash.sha3(concat(
                Hash.sha3(DOMAIN_TYPE.getBytes(StandardCharsets.UTF_8)),
                Hash.sha3("SupplyChain".getBytes(StandardCharsets.UTF_8)),
                Hash.sha3("1".getBytes(StandardCharsets.UTF_8)),
                word(BigInteger.valueOf(CHAIN_ID)),
                Numeric.toBytesPadded(Numeric.toBigInt(CONTRACT), 32)));
        byte[] digest = Hash.sha3(concat(new byte[]{0x19, 0x01}, domainSeparator, structHash));
        Sign.SignatureData sig = Sign.signMessage(digest, keyPair, false);
        return Numeric.toHexString(concat(sig.getR(), sig.getS(), sig.getV()));
    }

    private String rpcString(String method, List<?> params) throws IOException {
        StringResponse res = new Request<>(method, params, httpService, StringResponse.class).send();
        if (res.hasError()) {
            throw new IOException(method + " failed: " + res.getError().getMessage());
        }
        return res.getResult();
    }

    private boolean rpcBoolean(String method, List<?> params) throws IOException {
        BooleanResponse res = new Request<>(method, params, httpService, BooleanResponse.class).send();
        if (res.hasError()) {
            throw new IOException(method + " failed: " + res.getError().getMessage());
        }
        return Boolean.TRUE.equals(res.getResult());
    }

    private void rpcVoid(String method, List<?> params) throws IOException {
        ObjectResponse res = new Request<>(method, params, httpService, ObjectResponse.class).send();
        if (res.hasError()) {
            throw new IOException(method + " failed: " + res.getError().getMessage());
        }
    }

    private void cleanDb() {
        jdbc.update("DELETE FROM qa_approvals");
        jdbc.update("DELETE FROM chain_events");
        jdbc.update("DELETE FROM indexer_block_anchors");
        jdbc.update("DELETE FROM indexer_checkpoints");
        jdbc.update("DELETE FROM stage_projections");
        jdbc.update("DELETE FROM batch_components");
        jdbc.update("DELETE FROM batch_projections");
        jdbc.update("DELETE FROM transaction_attempts");
        jdbc.update("DELETE FROM commands");
    }

    private UUID insertCommand(
            String type,
            Integer stageId,
            String station,
            String reportHash,
            String batchId,
            String batchNumber) {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));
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
                RELAYER_CREDENTIALS.getAddress().toLowerCase(Locale.ROOT),
                batchId,
                batchNumber,
                stageId,
                station,
                stageId == null ? null : "cert-anvil",
                reportHash,
                now,
                now);
        return id;
    }

    private void insertAttempt(UUID commandId, String txHash, long nonce) {
        Timestamp now = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));
        jdbc.update(
                """
                INSERT INTO transaction_attempts (
                    id, command_id, relayer_address, tx_nonce, tx_hash, signed_tx,
                    calldata_hash, max_priority_fee_per_gas, max_fee_per_gas, gas_limit, created_at)
                VALUES (?, ?, ?, ?, ?, '0x02', ?, 1, 2, 250000, ?)
                """,
                UUID.randomUUID(),
                commandId,
                RELAYER_CREDENTIALS.getAddress().toLowerCase(Locale.ROOT),
                nonce,
                txHash.toLowerCase(Locale.ROOT),
                "0x" + "55".repeat(32),
                now);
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

    private static String keccakHex(String text) {
        return Numeric.toHexString(Hash.sha3(text.getBytes(StandardCharsets.UTF_8)))
                .toLowerCase(Locale.ROOT);
    }

    private static byte[] word(BigInteger value) {
        return Numeric.toBytesPadded(value, 32);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(
                Arrays.stream(parts).mapToInt(part -> part.length).sum());
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    public static class StringResponse extends Response<String> {
    }

    public static class BooleanResponse extends Response<Boolean> {
    }

    public static class ObjectResponse extends Response<Object> {
    }
}
