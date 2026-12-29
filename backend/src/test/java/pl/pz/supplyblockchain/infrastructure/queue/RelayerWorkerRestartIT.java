package pl.pz.supplyblockchain.infrastructure.queue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.Hash;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.ports.BatchState;
import pl.pz.supplyblockchain.application.ports.ChainReceipt;
import pl.pz.supplyblockchain.application.ports.ChainUnavailableException;
import pl.pz.supplyblockchain.application.ports.CommandLeaseRepository;
import pl.pz.supplyblockchain.application.ports.CommandLifecycleRepository;
import pl.pz.supplyblockchain.application.ports.CommandPayloadRepository;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.CommandSubmissionRepository;
import pl.pz.supplyblockchain.application.ports.ConfirmedBlockTimeSource;
import pl.pz.supplyblockchain.application.ports.QaApprovalRepository;
import pl.pz.supplyblockchain.application.ports.CompleteStageCall;
import pl.pz.supplyblockchain.application.ports.RelayerChainGateway;
import pl.pz.supplyblockchain.application.ports.ReportStorage;
import pl.pz.supplyblockchain.application.ports.ReportStorageException;
import pl.pz.supplyblockchain.application.ports.RetryCounterRepository;
import pl.pz.supplyblockchain.application.ports.RoleRegistry;
import pl.pz.supplyblockchain.application.ports.StageCompletionVerifier;
import pl.pz.supplyblockchain.application.ports.StationCertificateRepository;
import pl.pz.supplyblockchain.application.ports.StationCertificateVerifier;
import pl.pz.supplyblockchain.application.ports.StoredReport;
import pl.pz.supplyblockchain.application.ports.SubmittedRecoveryRepository;
import pl.pz.supplyblockchain.application.ports.TransactionAttemptRepository;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.config.RelayerProperties;
import pl.pz.supplyblockchain.config.RelayerWorkerProperties;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.Role;
import pl.pz.supplyblockchain.domain.SignatureVerification;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.domain.StationCertificate;
import pl.pz.supplyblockchain.domain.StationIdentityVerification;
import pl.pz.supplyblockchain.domain.TransactionAttempt;
import pl.pz.supplyblockchain.infrastructure.blockchain.CompleteStageCallEncoder;
import pl.pz.supplyblockchain.infrastructure.blockchain.CreateBatchCallEncoder;
import pl.pz.supplyblockchain.infrastructure.blockchain.Eip1559TransactionSigner;
import pl.pz.supplyblockchain.infrastructure.blockchain.RelayerTransactionSender;
import pl.pz.supplyblockchain.infrastructure.json.JcsDocumentCanonicalizer;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class RelayerWorkerRestartIT {

    private static final String CONTRACT = "0x5fbdb2315678afecb367f032d93f642f64180aa3";
    private static final String RELAYER_KEY =
            "0xac0974bec39a17e36ba4a6b4d238ff944bacb478cbed5efcae784d7bf4f2ff80";
    private static final String STATION = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final String QA = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private static final String CERTIFICATE = "0x" + "cc".repeat(32);
    private static final String STATION_SIGNATURE = "0x" + "11".repeat(65);
    private static final String APPROVAL_SIGNATURE = "0x" + "22".repeat(65);
    private static final String CID = "bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi";
    private static final long DEADLINE = 1800000600L;
    private static final long APPROVAL_DEADLINE = 1800000300L;
    private static final Instant NOW = Instant.ofEpochSecond(1800000000L);

    @Autowired
    private CommandLeaseRepository leases;

    @Autowired
    private CommandLifecycleRepository lifecycle;

    @Autowired
    private CommandPayloadRepository payloads;

    @Autowired
    private CommandRepository commands;

    @Autowired
    private SubmittedRecoveryRepository recovery;

    @Autowired
    private TransactionAttemptRepository attempts;

    @Autowired
    private CommandSubmissionRepository submissions;

    @Autowired
    private QaApprovalRepository approvals;

    @Autowired
    private RetryCounterRepository retryCounter;

    @Autowired
    private ChainProperties chainProperties;

    @Autowired
    private RelayerProperties relayerProperties;

    @Autowired
    private RelayerWorkerProperties workerProperties;

    @Autowired
    private CompleteStageCallEncoder stageEncoder;

    @Autowired
    private JdbcTemplate jdbc;

    private final ReportStorage reportStorage = mock(ReportStorage.class);
    private final StationCertificateRepository certificates = mock(StationCertificateRepository.class);
    private final StationCertificateVerifier certificateVerifier = mock(StationCertificateVerifier.class);
    private final StageCompletionVerifier approvalVerifier = mock(StageCompletionVerifier.class);
    private final RoleRegistry roleRegistry = mock(RoleRegistry.class);
    private final RelayerChainGateway gateway = mock(RelayerChainGateway.class);
    private final ConfirmedBlockTimeSource confirmedTime = mock(ConfirmedBlockTimeSource.class);
    private final AtomicInteger pendingNonceCalls = new AtomicInteger();

    private MutableClock clock;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM qa_approvals");
        jdbc.update("DELETE FROM transaction_attempts");
        jdbc.update("DELETE FROM commands");
        clock = new MutableClock(NOW);

        when(reportStorage.store(any())).thenReturn(new StoredReport(CID, "kubo"));
        StationCertificate certificate =
                new StationCertificate(CERTIFICATE, STATION, "{}", NOW);
        when(certificates.findById(anyString())).thenReturn(Optional.of(certificate));
        when(certificateVerifier.verifyForReport(anyString(), anyString(), anyInt()))
                .thenReturn(new StationIdentityVerification(
                        StationIdentityVerification.Reason.OK, "ok", null, null, null));
        when(approvalVerifier.verifyApproval(any(), any()))
                .thenReturn(new SignatureVerification(QA, "0xdigest"));
        when(roleRegistry.rolesOf(QA)).thenReturn(Set.of(Role.QA_INSPECTOR_ROLE));
        when(confirmedTime.confirmedTimestamp()).thenReturn(NOW.getEpochSecond());
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 0, false));
        when(gateway.pendingNonce(anyString())).thenAnswer(invocation -> {
            pendingNonceCalls.incrementAndGet();
            return BigInteger.valueOf(7);
        });
        when(gateway.maxPriorityFeePerGas()).thenReturn(BigInteger.valueOf(2_000_000_000L));
        when(gateway.latestBaseFeePerGas()).thenReturn(BigInteger.valueOf(10_000_000_000L));
        when(gateway.estimateGas(anyString(), anyString(), anyString()))
                .thenReturn(BigInteger.valueOf(100_000L));
        when(gateway.findReceipt(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void restartAfterCidReusesStoredBytesAndNeverPinsAgain() {
        UUID commandId = insertStage(
                "PINNING", 0, false, CID, NOW.minusSeconds(60), null, DEADLINE);
        when(gateway.sendRawTransaction(anyString()))
                .thenAnswer(invocation -> Numeric.toHexString(Hash.sha3(Numeric.hexStringToByteArray(invocation.getArgument(0)))));

        worker(clock, workerProperties.maxRetries()).runOnce();

        verify(reportStorage, never()).store(any());
        StageCommand submitted = commands.findById(commandId).orElseThrow();
        assertThat(submitted.status()).isEqualTo(CommandStatus.SUBMITTED);
        TransactionAttempt attempt = attempts.findByCommandId(commandId).getFirst();
        assertThat(attempt.broadcastAt()).isEqualTo(NOW);

        worker(clock, workerProperties.maxRetries()).runOnce();

        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        assertThat(commands.findById(commandId).orElseThrow().status())
                .isEqualTo(CommandStatus.SUBMITTED);
        assertThat(pendingNonceCalls.get()).isEqualTo(1);
        verify(gateway, times(2)).sendRawTransaction(anyString());
        verify(reportStorage, never()).store(any());
    }

    @Test
    void restartAfterApprovalSendsOneCompleteStageWithBothSignatures() {
        UUID commandId = insertStage(
                "READY_TO_SUBMIT", 2, true, CID, NOW.minusSeconds(60), null, DEADLINE);
        insertApproval(commandId);
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 2, false));
        when(gateway.sendRawTransaction(anyString()))
                .thenAnswer(invocation -> Numeric.toHexString(Hash.sha3(Numeric.hexStringToByteArray(invocation.getArgument(0)))));

        worker(clock, workerProperties.maxRetries()).runOnce();

        StageCommand submitted = commands.findById(commandId).orElseThrow();
        assertThat(submitted.status()).isEqualTo(CommandStatus.SUBMITTED);
        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        TransactionAttempt attempt = attempts.findByCommandId(commandId).getFirst();
        String expectedCalldata = stageEncoder.encode(new CompleteStageCall(
                submitted.batchId(),
                submitted.stageId(),
                submitted.reportHash(),
                true,
                submitted.deadline(),
                submitted.cid(),
                STATION_SIGNATURE,
                APPROVAL_DEADLINE,
                APPROVAL_SIGNATURE));
        assertThat(attempt.calldataHash()).isEqualTo(Hash.sha3(expectedCalldata));

        worker(clock, workerProperties.maxRetries()).runOnce();

        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        assertThat(attempts.findByCommandId(commandId).getFirst().txHash())
                .isEqualTo(attempt.txHash());
        assertThat(pendingNonceCalls.get()).isEqualTo(1);
        verify(approvalVerifier, times(1)).verifyApproval(any(), any());
        verify(gateway, times(2)).sendRawTransaction(anyString());
    }

    @Test
    void signedAttemptPersistedBeforeSendIsRecoveredWithoutNewNonceOrAttempt() {
        String signedTx = "0xdeadbeef";
        String txHash = Numeric.toHexString(Hash.sha3(Numeric.hexStringToByteArray(signedTx)));
        UUID commandId = insertStage(
                "SUBMITTED", 0, false, CID, NOW.minusSeconds(120), null, DEADLINE);
        insertAttempt(commandId, 42, txHash, signedTx, null);
        when(gateway.sendRawTransaction(anyString()))
                .thenAnswer(invocation -> Numeric.toHexString(Hash.sha3(Numeric.hexStringToByteArray(invocation.getArgument(0)))));

        worker(clock, workerProperties.maxRetries()).runOnce();

        assertThat(pendingNonceCalls.get()).isZero();
        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        TransactionAttempt attempt = attempts.findByCommandId(commandId).getFirst();
        assertThat(attempt.txHash()).isEqualTo(txHash);
        assertThat(attempt.signedTx()).isEqualTo(signedTx);
        assertThat(attempt.txNonce()).isEqualByComparingTo("42");
        assertThat(attempt.broadcastAt()).isEqualTo(NOW);
        assertThat(commands.findById(commandId).orElseThrow().status())
                .isEqualTo(CommandStatus.SUBMITTED);

        worker(clock, workerProperties.maxRetries()).runOnce();

        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        assertThat(attempts.findByCommandId(commandId).getFirst().txHash()).isEqualTo(txHash);
        assertThat(pendingNonceCalls.get()).isZero();
        verify(gateway, times(2)).sendRawTransaction(anyString());
    }

    @Test
    void unknownSendResultDoesNotCreateASecondAttemptOrFalseSuccess() {
        UUID commandId = insertStage(
                "READY_TO_SUBMIT", 0, false, CID, NOW.minusSeconds(60), null, DEADLINE);
        when(gateway.sendRawTransaction(anyString()))
                .thenThrow(new ChainUnavailableException("rpc timeout", null))
                .thenAnswer(invocation -> Numeric.toHexString(Hash.sha3(Numeric.hexStringToByteArray(invocation.getArgument(0)))));

        worker(clock, workerProperties.maxRetries()).runOnce();

        StageCommand afterFailure = commands.findById(commandId).orElseThrow();
        assertThat(afterFailure.status()).isEqualTo(CommandStatus.SUBMITTED);
        assertThat(afterFailure.failureCode()).isNull();
        assertThat(afterFailure.retryAt()).isEqualTo(NOW.plusSeconds(5));
        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        String txHash = attempts.findByCommandId(commandId).getFirst().txHash();
        assertThat(pendingNonceCalls.get()).isEqualTo(1);

        clock.advanceSeconds(6);
        worker(clock, workerProperties.maxRetries()).runOnce();

        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        assertThat(attempts.findByCommandId(commandId).getFirst().txHash()).isEqualTo(txHash);
        assertThat(commands.findById(commandId).orElseThrow().status())
                .isEqualTo(CommandStatus.SUBMITTED);
        assertThat(pendingNonceCalls.get()).isEqualTo(1);
    }

    @Test
    void qaRoleRevokedBeforePreflightFailsWithRoleMissingAndNeverSends() {
        UUID commandId = insertStage(
                "READY_TO_SUBMIT", 2, true, CID, NOW.minusSeconds(60), null, DEADLINE);
        insertApproval(commandId);
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 2, false));
        when(roleRegistry.rolesOf(QA)).thenReturn(Set.of());

        worker(clock, workerProperties.maxRetries()).runOnce();

        StageCommand failed = commands.findById(commandId).orElseThrow();
        assertThat(failed.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(failed.failureCode()).isEqualTo("ROLE_MISSING");
        assertThat(attempts.findByCommandId(commandId)).isEmpty();
        assertThat(pendingNonceCalls.get()).isZero();
        verify(gateway, never()).sendRawTransaction(anyString());
    }

    @Test
    void retryableStorageFailureSchedulesBackoffAndNeverCreatesAnAttempt() {
        UUID commandId = insertStage(
                "ACCEPTED", 0, false, null, NOW.minusSeconds(60), null, DEADLINE);
        when(reportStorage.store(any())).thenThrow(new ReportStorageException(
                ReportStorageException.Reason.UNAVAILABLE, "kubo down", null));

        worker(clock, workerProperties.maxRetries()).runOnce();

        StageCommand retried = commands.findById(commandId).orElseThrow();
        assertThat(retried.status()).isEqualTo(CommandStatus.PINNING);
        assertThat(retried.retryAt()).isEqualTo(NOW.plusSeconds(5));
        assertThat(retried.failureCode()).isNull();
        assertThat(attempts.findByCommandId(commandId)).isEmpty();
        assertThat(pendingNonceCalls.get()).isZero();
    }

    @Test
    void permanentStorageFailureFailsWithStableCode() {
        UUID commandId = insertStage(
                "ACCEPTED", 0, false, null, NOW.minusSeconds(60), null, DEADLINE);
        when(reportStorage.store(any())).thenThrow(new ReportStorageException(
                ReportStorageException.Reason.REJECTED, "report too large", null));

        worker(clock, workerProperties.maxRetries()).runOnce();

        StageCommand failed = commands.findById(commandId).orElseThrow();
        assertThat(failed.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(failed.failureCode()).isEqualTo("REPORT_STORAGE_REJECTED");
        assertThat(attempts.findByCommandId(commandId)).isEmpty();
    }

    @Test
    void retryBudgetExhaustionFailsWithRetryLimitExceeded() {
        UUID commandId = insertStage(
                "ACCEPTED", 0, false, null, NOW.minusSeconds(60), null, DEADLINE);
        when(reportStorage.store(any())).thenThrow(new ReportStorageException(
                ReportStorageException.Reason.TIMEOUT, "kubo timeout", null));

        worker(clock, 1).runOnce();
        clock.advanceSeconds(6);
        worker(clock, 1).runOnce();

        StageCommand failed = commands.findById(commandId).orElseThrow();
        assertThat(failed.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(failed.failureCode()).isEqualTo("RETRY_LIMIT_EXCEEDED");
        assertThat(attempts.findByCommandId(commandId)).isEmpty();
    }

    @Test
    void createBatchWithDppPinsOnceAndRecoveryReusesSignedAttempt() {
        byte[] dpp = "{\"dppSchemaVersion\":1}".getBytes(StandardCharsets.UTF_8);
        String hash = Numeric.toHexString(Hash.sha3(dpp));
        UUID commandId = insertCreateBatch(
                "ACCEPTED", "B-2026-0100", "0x" + "ab".repeat(32), hash, dpp,
                "{\"productType\":\"EBIKE\",\"componentBatchIds\":[]}");
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(false, 0, false));
        when(gateway.sendRawTransaction(anyString())).thenAnswer(invocation ->
                Numeric.toHexString(Hash.sha3(Numeric.hexStringToByteArray(invocation.getArgument(0)))));

        worker(clock, workerProperties.maxRetries()).runOnce();

        assertThat(commands.findById(commandId).orElseThrow().status())
                .isEqualTo(CommandStatus.SUBMITTED);
        assertThat(commands.findById(commandId).orElseThrow().cid()).isEqualTo(CID);
        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        String txHash = attempts.findByCommandId(commandId).getFirst().txHash();
        verify(reportStorage, times(1)).store(any());

        worker(clock, workerProperties.maxRetries()).runOnce();

        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        assertThat(attempts.findByCommandId(commandId).getFirst().txHash()).isEqualTo(txHash);
        assertThat(pendingNonceCalls.get()).isEqualTo(1);
        verify(reportStorage, times(1)).store(any());
        verify(gateway, times(2)).sendRawTransaction(anyString());
    }

    @Test
    void recallBatchFetchesAndPinsOnceAndRecoveryReusesSignedAttempt() {
        byte[] canonical = "{\"batchId\":\"x\"}".getBytes(StandardCharsets.UTF_8);
        String hash = Numeric.toHexString(Hash.sha3(canonical));
        String batchId = "0x" + "ac".repeat(32);
        UUID commandId = insertRecallBatch(
                "ACCEPTED", batchId, hash, CID, "{\"reasonCid\":\"" + CID + "\"}");
        when(reportStorage.fetch(CID)).thenReturn(canonical);
        when(gateway.getBatch(batchId)).thenReturn(new BatchState(true, 2, false));
        when(gateway.sendRawTransaction(anyString())).thenAnswer(invocation ->
                Numeric.toHexString(Hash.sha3(Numeric.hexStringToByteArray(invocation.getArgument(0)))));

        worker(clock, workerProperties.maxRetries()).runOnce();

        assertThat(commands.findById(commandId).orElseThrow().status())
                .isEqualTo(CommandStatus.SUBMITTED);
        assertThat(commands.findById(commandId).orElseThrow().cid()).isEqualTo(CID);
        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        String txHash = attempts.findByCommandId(commandId).getFirst().txHash();
        verify(reportStorage, times(1)).fetch(CID);
        verify(reportStorage, times(1)).store(any());
        assertThat(jdbc.queryForObject(
                "SELECT report_jcs IS NOT NULL FROM commands WHERE id = ?", Boolean.class, commandId))
                .isTrue();

        worker(clock, workerProperties.maxRetries()).runOnce();

        assertThat(attempts.findByCommandId(commandId)).hasSize(1);
        assertThat(attempts.findByCommandId(commandId).getFirst().txHash()).isEqualTo(txHash);
        assertThat(pendingNonceCalls.get()).isEqualTo(1);
        verify(reportStorage, times(1)).fetch(CID);
        verify(reportStorage, times(1)).store(any());
        verify(gateway, times(2)).sendRawTransaction(anyString());
    }

    private RelayerWorker worker(Clock workerClock, int maxRetries) {
        RelayerWorkerProperties properties = new RelayerWorkerProperties(
                true, 2000, 30, 5, maxRetries, 120, "restart-worker");
        RelayerTransactionSender sender = new RelayerTransactionSender(
                gateway,
                new Eip1559TransactionSigner(),
                new CreateBatchCallEncoder(),
                stageEncoder,
                submissions,
                attempts,
                chainProperties,
                relayerProperties,
                properties,
                Credentials.create(RELAYER_KEY));
        return new RelayerWorker(
                leases,
                lifecycle,
                payloads,
                commands,
                recovery,
                attempts,
                reportStorage,
                certificates,
                certificateVerifier,
                approvals,
                approvalVerifier,
                roleRegistry,
                gateway,
                confirmedTime,
                sender,
                retryCounter,
                new JcsDocumentCanonicalizer(tools.jackson.databind.json.JsonMapper.builder().build()),
                properties,
                workerClock);
    }

    private UUID insertStage(
            String status,
            int stageId,
            boolean qaPassed,
            String cid,
            Instant createdAt,
            Instant retryAt,
            long deadline) {
        UUID id = UUID.randomUUID();
        String suffix = id.toString().replace("-", "");
        jdbc.update("""
                INSERT INTO commands (
                    id, chain_id, contract_address, type, owner_address, batch_id, stage_id,
                    station_address, station_certificate_id, report_hash, station_signature,
                    signed_payload_digest, deadline, qa_passed, status, cid, retry_at,
                    version, created_at, updated_at, report_jcs)
                VALUES (?, 31337, ?, 'STAGE', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?)
                """,
                id,
                CONTRACT,
                STATION,
                "0x" + suffix + suffix,
                stageId,
                STATION,
                CERTIFICATE,
                "0x" + suffix + suffix,
                STATION_SIGNATURE,
                "0x" + suffix + suffix,
                deadline,
                qaPassed,
                status,
                cid,
                retryAt == null ? null : Timestamp.from(retryAt),
                Timestamp.from(createdAt),
                Timestamp.from(createdAt),
                "{\"measurements\":{}}".getBytes(StandardCharsets.UTF_8));
        return id;
    }

    private void insertApproval(UUID commandId) {
        jdbc.update("""
                INSERT INTO qa_approvals (
                    id, command_id, operator_address, approval_deadline, signature, status, created_at)
                VALUES (?, ?, ?, ?, ?, 'PENDING', ?)
                """,
                UUID.randomUUID(),
                commandId,
                QA,
                APPROVAL_DEADLINE,
                APPROVAL_SIGNATURE,
                Timestamp.from(NOW));
    }

    private void insertAttempt(
            UUID commandId, long nonce, String txHash, String signedTx, Instant broadcastAt) {
        jdbc.update("""
                INSERT INTO transaction_attempts (
                    id, command_id, relayer_address, tx_nonce, tx_hash, signed_tx, calldata_hash,
                    max_priority_fee_per_gas, max_fee_per_gas, gas_limit, broadcast_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0, 0, 100000, ?, ?)
                """,
                UUID.randomUUID(),
                commandId,
                "0x90f79bf6eb2c4f870365e785982e1f101e93b906",
                nonce,
                txHash,
                signedTx,
                "0x" + "33".repeat(32),
                broadcastAt == null ? null : Timestamp.from(broadcastAt),
                Timestamp.from(NOW.minusSeconds(60)));
    }

    private UUID insertCreateBatch(
            String status,
            String batchNumber,
            String batchId,
            String reportHash,
            byte[] reportJcs,
            String reportJson) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO commands (
                    id, chain_id, contract_address, type, owner_address, batch_id, batch_number,
                    report_hash, status, report_json, report_jcs, idempotency_key, request_hash,
                    version, created_at, updated_at)
                VALUES (?, 31337, ?, 'CREATE_BATCH', ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
                """,
                id,
                CONTRACT,
                STATION,
                batchId,
                batchNumber,
                reportHash,
                status,
                reportJson,
                reportJcs,
                "create-" + id,
                "0x" + "44".repeat(32),
                Timestamp.from(NOW),
                Timestamp.from(NOW));
        return id;
    }

    private UUID insertRecallBatch(
            String status, String batchId, String reasonHash, String reasonCid, String reportJson) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO commands (
                    id, chain_id, contract_address, type, owner_address, batch_id,
                    report_hash, cid, status, report_json, idempotency_key, request_hash,
                    version, created_at, updated_at)
                VALUES (?, 31337, ?, 'RECALL_BATCH', ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
                """,
                id,
                CONTRACT,
                STATION,
                batchId,
                reasonHash,
                reasonCid,
                status,
                reportJson,
                "recall-" + id,
                "0x" + "55".repeat(32),
                Timestamp.from(NOW),
                Timestamp.from(NOW));
        return id;
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void advanceSeconds(long seconds) {
            now = now.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
