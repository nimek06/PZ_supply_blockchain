package pl.pz.supplyblockchain.infrastructure.queue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.pz.supplyblockchain.application.ports.BatchGenealogyRepository;
import pl.pz.supplyblockchain.application.ports.BatchState;
import pl.pz.supplyblockchain.application.ports.ChainReceipt;
import pl.pz.supplyblockchain.application.ports.ChainUnavailableException;
import pl.pz.supplyblockchain.application.ports.CommandLeaseRepository;
import pl.pz.supplyblockchain.application.ports.CommandLifecycleRepository;
import pl.pz.supplyblockchain.application.ports.CommandPayloadRepository;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.ComponentLink;
import pl.pz.supplyblockchain.application.ports.CanonicalReport;
import pl.pz.supplyblockchain.application.ports.ConfirmedBlockTimeSource;
import pl.pz.supplyblockchain.application.ports.DocumentCanonicalizer;
import pl.pz.supplyblockchain.application.ports.LeaseLostException;
import pl.pz.supplyblockchain.application.ports.RelayerChainGateway;
import pl.pz.supplyblockchain.application.ports.ReportStorage;
import pl.pz.supplyblockchain.application.ports.ReportStorageException;
import pl.pz.supplyblockchain.application.ports.RetryCounterRepository;
import pl.pz.supplyblockchain.application.ports.RoleRegistry;
import pl.pz.supplyblockchain.application.ports.QaApprovalRepository;
import pl.pz.supplyblockchain.application.ports.StageCompletionVerifier;
import pl.pz.supplyblockchain.application.ports.StationCertificateRepository;
import pl.pz.supplyblockchain.application.ports.StationCertificateVerifier;
import pl.pz.supplyblockchain.application.ports.StoredReport;
import pl.pz.supplyblockchain.application.ports.SubmittedAttempt;
import pl.pz.supplyblockchain.application.ports.SubmittedRecoveryRepository;
import pl.pz.supplyblockchain.application.ports.TransactionAttemptRepository;
import pl.pz.supplyblockchain.application.ports.WorkerCommandPayload;
import pl.pz.supplyblockchain.domain.CommandOutcome;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.config.RelayerWorkerProperties;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.QaApproval;
import pl.pz.supplyblockchain.domain.QaApprovalStatus;
import pl.pz.supplyblockchain.domain.Role;
import pl.pz.supplyblockchain.domain.SignatureVerification;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.domain.StationCertificate;
import pl.pz.supplyblockchain.domain.StationIdentityVerification;
import pl.pz.supplyblockchain.domain.TransactionAttempt;
import pl.pz.supplyblockchain.domain.TransactionReceiptStatus;
import pl.pz.supplyblockchain.infrastructure.blockchain.RelayerTransactionSender;

class RelayerWorkerTest {

    private static final String OWNER = "worker-1";
    private static final String STATION = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final String QA = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private static final String CERTIFICATE = "0xd6337752b30f2464c72077439190dafc2d68d9f20fe3bdf436d6e9b2c1c3fd3e";
    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");
    private static final byte[] JCS = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);

    private final CommandLeaseRepository leases = mock(CommandLeaseRepository.class);
    private final CommandPayloadRepository payloads = mock(CommandPayloadRepository.class);
    private final CommandRepository commands = mock(CommandRepository.class);
    private final SubmittedRecoveryRepository recovery = mock(SubmittedRecoveryRepository.class);
    private final TransactionAttemptRepository attempts = mock(TransactionAttemptRepository.class);
    private final ReportStorage storage = mock(ReportStorage.class);
    private final StationCertificateRepository certificates = mock(StationCertificateRepository.class);
    private final StationCertificateVerifier verifier = mock(StationCertificateVerifier.class);
    private final QaApprovalRepository approvals = mock(QaApprovalRepository.class);
    private final StageCompletionVerifier approvalVerifier = mock(StageCompletionVerifier.class);
    private final RoleRegistry roleRegistry = mock(RoleRegistry.class);
    private final RelayerChainGateway gateway = mock(RelayerChainGateway.class);
    private final ConfirmedBlockTimeSource confirmedTime = mock(ConfirmedBlockTimeSource.class);
    private final RelayerTransactionSender sender = mock(RelayerTransactionSender.class);
    private final RetryCounterRepository retryCounter = mock(RetryCounterRepository.class);
    private final DocumentCanonicalizer documentCanonicalizer = mock(DocumentCanonicalizer.class);
    private final ChainProperties chainProperties = mock(ChainProperties.class);
    private final BatchGenealogyRepository genealogyRepository = mock(BatchGenealogyRepository.class);
    private final FakeLifecycle lifecycle = new FakeLifecycle();
    private final RelayerWorkerProperties properties =
            new RelayerWorkerProperties(true, 2000, 30, 5, 5, 120, OWNER);

    private RelayerWorker worker;

    @BeforeEach
    void setUp() {
        worker = new RelayerWorker(
                leases, lifecycle, payloads, commands, recovery, attempts, storage, certificates,
                verifier, approvals, approvalVerifier, roleRegistry, gateway, confirmedTime,
                sender, retryCounter, documentCanonicalizer, chainProperties, genealogyRepository,
                properties, Clock.fixed(NOW, ZoneOffset.UTC));
        when(commands.findById(any())).thenAnswer(
                invocation -> Optional.ofNullable(lifecycle.current(invocation.getArgument(0))));
        when(recovery.claimNext(anyString(), any(), any())).thenReturn(Optional.empty());
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.empty());
        when(leases.acquireExpiredQaCandidate(anyString(), any(), any())).thenReturn(Optional.empty());
        when(retryCounter.increment(any(), anyString(), any())).thenReturn(1);
        when(certificates.findById(anyString())).thenReturn(
                Optional.of(new StationCertificate(CERTIFICATE, STATION, "{}", NOW)));
        when(verifier.verifyForReport(anyString(), anyString(), any(Integer.class))).thenReturn(
                new StationIdentityVerification(
                        StationIdentityVerification.Reason.OK, "ok", null, null, null));
        when(approvals.findActiveByCommandId(any())).thenReturn(Optional.empty());
        when(approvalVerifier.verifyApproval(any(), anyString())).thenReturn(
                new SignatureVerification(QA, "0x" + "d".repeat(64)));
        when(roleRegistry.rolesOf(anyString())).thenReturn(Set.of(Role.QA_INSPECTOR_ROLE));
        when(confirmedTime.confirmedTimestamp()).thenReturn(1800000000L);
        when(storage.store(any())).thenReturn(new StoredReport("bafy-test", "kubo"));
    }

    @Test
    void createBatchSkipsReportStorageAndSendsReadyCommand() {
        StageCommand command = command(CommandType.CREATE_BATCH, CommandStatus.ACCEPTED, 0, null, null);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(false, 0, false));

        worker.runOnce();

        verify(storage, never()).store(any());
        verify(sender).send(
                org.mockito.ArgumentMatchers.argThat(value ->
                        value.status() == CommandStatus.READY_TO_SUBMIT
                                && value.type() == CommandType.CREATE_BATCH),
                eq(null), eq(null), eq(OWNER), eq(NOW));
        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.READY_TO_SUBMIT);
    }

    @Test
    void stagePinsExactlyTheStoredJcsAndBecomesReady() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.ACCEPTED, 0, null, true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 0, false));

        worker.runOnce();

        verify(storage).store(org.mockito.ArgumentMatchers.same(JCS));
        verify(sender).send(
                org.mockito.ArgumentMatchers.argThat(value ->
                        value.status() == CommandStatus.READY_TO_SUBMIT
                                && "bafy-test".equals(value.cid())),
                eq("0xsig"), eq(null), eq(OWNER), eq(NOW));
        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.READY_TO_SUBMIT);
        assertThat(lifecycle.current(command.id()).cid()).isEqualTo("bafy-test");
    }

    @Test
    void storedCidIsNotPinnedAgain() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.PINNING, 0, "bafy-existing", true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 0, false));

        worker.runOnce();

        verify(storage, never()).store(any());
        verify(sender).send(
                org.mockito.ArgumentMatchers.argThat(value ->
                        value.status() == CommandStatus.READY_TO_SUBMIT
                                && "bafy-existing".equals(value.cid())),
                eq("0xsig"), eq(null), eq(OWNER), eq(NOW));
    }

    @Test
    void positiveQaStageWaitsWithoutReservingNonceOrSending() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.ACCEPTED, 2, null, true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));

        worker.runOnce();

        verify(storage).store(org.mockito.ArgumentMatchers.same(JCS));
        verify(sender, never()).send(any(), any(), any(), any(), any());
        verify(gateway, never()).getBatch(anyString());
        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.WAITING_FOR_QA);
    }

    @Test
    void negativeQaStageIsSentWithoutApproval() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.ACCEPTED, 2, null, false);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 2, false));

        worker.runOnce();

        verify(sender).send(
                org.mockito.ArgumentMatchers.argThat(value ->
                        value.status() == CommandStatus.READY_TO_SUBMIT && !value.qaPassed()),
                eq("0xsig"), eq(null), eq(OWNER), eq(NOW));
    }

    @Test
    void approvedQaStageIsSentWithBothSignatures() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 2, "bafy", true);
        QaApproval approval = approval(command);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(approvals.findActiveByCommandId(command.id())).thenReturn(Optional.of(approval));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 2, false));

        worker.runOnce();

        verify(approvalVerifier).verifyApproval(any(), eq(approval.signature()));
        verify(roleRegistry).rolesOf(QA);
        verify(sender).send(command, "0xsig", approval, OWNER, NOW);
    }

    @Test
    void readyQaStageWithoutApprovalReturnsToWaitingWithoutNonce() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 2, "bafy", true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));

        worker.runOnce();

        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.WAITING_FOR_QA);
        verify(gateway, never()).pendingNonce(anyString());
        verify(gateway, never()).getBatch(anyString());
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void expiredApprovalFailsBeforeSend() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 2, "bafy", true);
        QaApproval approval = approval(command, 1799999999L);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(approvals.findActiveByCommandId(command.id())).thenReturn(Optional.of(approval));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 2, false));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(current.failureCode()).isEqualTo("APPROVAL_EXPIRED");
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void missingQaRoleDuringPreflightFailsBeforeSend() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 2, "bafy", true);
        QaApproval approval = approval(command);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(approvals.findActiveByCommandId(command.id())).thenReturn(Optional.of(approval));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 2, false));
        when(roleRegistry.rolesOf(QA)).thenReturn(Set.of());

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(current.failureCode()).isEqualTo("ROLE_MISSING");
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void unavailableQaRoleRegistryRetriesInsteadOfFailing() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 2, "bafy", true);
        QaApproval approval = approval(command);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(approvals.findActiveByCommandId(command.id())).thenReturn(Optional.of(approval));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 2, false));
        when(roleRegistry.rolesOf(QA)).thenThrow(
                new DomainException(ErrorCode.DEPENDENCY_UNAVAILABLE, "rpc down"));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.READY_TO_SUBMIT);
        assertThat(current.retryAt()).isEqualTo(NOW.plusSeconds(5));
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void sameStationAndOperatorIsRejectedDuringPreflight() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 2, "bafy", true);
        QaApproval approval = new QaApproval(
                UUID.randomUUID(), command.id(), STATION, 1800000600L, "0xapproval",
                QaApprovalStatus.PENDING, NOW);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(approvals.findActiveByCommandId(command.id())).thenReturn(Optional.of(approval));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 2, false));
        when(approvalVerifier.verifyApproval(any(), anyString())).thenReturn(
                new SignatureVerification(STATION, "0x" + "d".repeat(64)));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(current.failureCode()).isEqualTo("SAME_STATION_AND_OPERATOR");
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void stageThreeDoesNotRequireApproval() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 3, "bafy", true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 3, false));

        worker.runOnce();

        verify(sender).send(command, "0xsig", null, OWNER, NOW);
        verify(approvals, never()).findActiveByCommandId(any());
    }

    @Test
    void retryableStorageFailureSetsRetryAtAndKeepsPinning() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.ACCEPTED, 0, null, true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(storage.store(any())).thenThrow(new ReportStorageException(
                ReportStorageException.Reason.UNAVAILABLE, "down", null));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.PINNING);
        assertThat(current.retryAt()).isEqualTo(NOW.plusSeconds(5));
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void permanentStorageFailureIsExplicitFailed() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.ACCEPTED, 0, null, true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(storage.store(any())).thenThrow(new ReportStorageException(
                ReportStorageException.Reason.REJECTED, "rejected", null));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(current.failureCode()).isEqualTo("REPORT_STORAGE_REJECTED");
        assertThat(current.retryAllowedAfter()).isEqualTo(1800000600L);
    }

    @Test
    void preflightStageMismatchIsExplicitFailed() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 0, "bafy", true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 1, false));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(current.failureCode()).isEqualTo("UNEXPECTED_STAGE");
        assertThat(current.retryAllowedAfter()).isEqualTo(1800000600L);
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void rpcUnavailabilityDuringPreflightSetsRetryAt() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 0, "bafy", true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(gateway.getBatch(anyString())).thenThrow(new ChainUnavailableException("down", null));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.READY_TO_SUBMIT);
        assertThat(current.retryAt()).isEqualTo(NOW.plusSeconds(5));
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void revertedReceiptFinishesAsFailed() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.SUBMITTED, 0, "bafy", true);
        lifecycle.put(command);
        TransactionAttempt attempt = attempt(command.id());
        when(recovery.claimNext(anyString(), any(), any())).thenReturn(
                Optional.of(new SubmittedAttempt(command, attempt)));
        when(gateway.findReceipt(attempt.txHash())).thenReturn(Optional.of(
                new ChainReceipt(TransactionReceiptStatus.REVERTED, 9L, "0x" + "9".repeat(64))));

        worker.runOnce();

        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.FAILED);
        assertThat(lifecycle.current(command.id()).failureCode()).isEqualTo("RECEIPT_REVERTED");
        verify(attempts).update(any());
    }

    @Test
    void successfulReceiptLeavesTheStatusForTheIndexer() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.SUBMITTED, 0, "bafy", true);
        lifecycle.put(command);
        TransactionAttempt attempt = attempt(command.id());
        when(recovery.claimNext(anyString(), any(), any())).thenReturn(
                Optional.of(new SubmittedAttempt(command, attempt)));
        when(gateway.findReceipt(attempt.txHash())).thenReturn(Optional.of(
                new ChainReceipt(TransactionReceiptStatus.SUCCESS, 9L, "0x" + "9".repeat(64))));

        worker.runOnce();

        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.SUBMITTED);
        verify(attempts).update(any());
        verify(gateway, never()).sendRawTransaction(anyString());
    }

    @Test
    void qaRecoveryResendsStoredBytesWithoutAnotherApprovalOrOperation() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.SUBMITTED, 2, "bafy", true);
        lifecycle.put(command);
        TransactionAttempt attempt = attempt(command.id());
        when(recovery.claimNext(anyString(), any(), any())).thenReturn(
                Optional.of(new SubmittedAttempt(command, attempt)));
        when(gateway.findReceipt(attempt.txHash())).thenReturn(Optional.empty());
        when(gateway.sendRawTransaction(attempt.signedTx())).thenReturn(attempt.txHash());

        worker.runOnce();

        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.SUBMITTED);
        verify(gateway).sendRawTransaction(attempt.signedTx());
        verify(attempts).update(any());
        verify(approvals, never()).findActiveByCommandId(any());
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void noTransitionEverUsesConfirmed() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.ACCEPTED, 2, null, true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));

        worker.runOnce();

        assertThat(lifecycle.targets()).noneMatch(status -> status == CommandStatus.CONFIRMED);
    }

    @Test
    void rejectedStationCertificateIsExplicitFailed() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 0, "bafy", true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 0, false));
        when(verifier.verifyForReport(anyString(), anyString(), any(Integer.class))).thenReturn(
                new StationIdentityVerification(
                        StationIdentityVerification.Reason.REVOKED, "revoked", null, null, null));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(current.failureCode()).isEqualTo("STATION_NOT_ACTIVE");
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void stationRegistryUnavailabilityDuringPreflightSetsRetryAt() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 0, "bafy", true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 0, false));
        when(verifier.verifyForReport(anyString(), anyString(), any(Integer.class))).thenThrow(
                new pl.pz.supplyblockchain.application.ports.StationRegistryException(
                        pl.pz.supplyblockchain.application.ports.StationRegistryException.Reason.UNAVAILABLE,
                        "rpc down", null));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.READY_TO_SUBMIT);
        assertThat(current.retryAt()).isEqualTo(NOW.plusSeconds(5));
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void deadlineAlreadyPassedOnChainIsExplicitFailed() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 0, "bafy", true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 0, false));
        when(confirmedTime.confirmedTimestamp()).thenReturn(1800000601L);

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(current.failureCode()).isEqualTo("DEADLINE_EXPIRED");
        assertThat(current.retryAllowedAfter()).isEqualTo(1800000600L);
    }

    @Test
    void createBatchPreflightRejectsAnAlreadyExistingBatch() {
        StageCommand command = command(CommandType.CREATE_BATCH, CommandStatus.ACCEPTED, 0, null, null);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 0, false));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(current.failureCode()).isEqualTo("BATCH_ALREADY_EXISTS");
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void expiredQaCandidateFailsWithDeadlineExpiredWithoutSending() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.WAITING_FOR_QA, 2, "bafy", true);
        lifecycle.put(command);
        when(leases.acquireExpiredQaCandidate(anyString(), any(), any()))
                .thenReturn(Optional.of(command));
        when(confirmedTime.confirmedTimestamp()).thenReturn(1800000601L);

        worker.runOnce();

        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.FAILED);
        assertThat(lifecycle.current(command.id()).failureCode()).isEqualTo("DEADLINE_EXPIRED");
        assertThat(lifecycle.current(command.id()).retryAllowedAfter()).isEqualTo(1800000600L);
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void unexpiredQaCandidateStaysWaiting() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.WAITING_FOR_QA, 2, "bafy", true);
        lifecycle.put(command);
        when(leases.acquireExpiredQaCandidate(anyString(), any(), any()))
                .thenReturn(Optional.of(command));
        when(confirmedTime.confirmedTimestamp()).thenReturn(1800000600L);

        worker.runOnce();

        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.WAITING_FOR_QA);
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void exhaustedRetryBudgetFailsTheCommand() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 0, "bafy", true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(payload(command)));
        when(gateway.getBatch(anyString())).thenThrow(new ChainUnavailableException("down", null));
        when(retryCounter.increment(any(), anyString(), any())).thenReturn(6);

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.FAILED);
        assertThat(current.failureCode()).isEqualTo("RETRY_LIMIT_EXCEEDED");
        verify(sender, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void submittedRecoveryDoesNotConsumeTheRetryBudget() {
        StageCommand command = command(CommandType.STAGE, CommandStatus.SUBMITTED, 0, "bafy", true);
        lifecycle.put(command);
        TransactionAttempt attempt = attempt(command.id());
        when(recovery.claimNext(anyString(), any(), any()))
                .thenReturn(Optional.of(new SubmittedAttempt(command, attempt)));
        when(gateway.findReceipt(attempt.txHash())).thenThrow(
                new ChainUnavailableException("down", null));

        worker.runOnce();

        StageCommand current = lifecycle.current(command.id());
        assertThat(current.status()).isEqualTo(CommandStatus.SUBMITTED);
        assertThat(current.retryAt()).isEqualTo(NOW.plusSeconds(5));
        verify(retryCounter, never()).increment(any(), anyString(), any());
    }

    @Test
    void expiredQaCandidateDoesNotBlockAnotherReadyCommand() {
        StageCommand waiting = command(CommandType.STAGE, CommandStatus.WAITING_FOR_QA, 2, "bafy", true);
        StageCommand ready = command(CommandType.STAGE, CommandStatus.READY_TO_SUBMIT, 0, "bafy", true);
        lifecycle.put(waiting);
        lifecycle.put(ready);
        when(leases.acquireExpiredQaCandidate(anyString(), any(), any()))
                .thenReturn(Optional.of(waiting));
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(ready));
        when(payloads.findById(ready.id())).thenReturn(Optional.of(payload(ready)));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 0, false));
        when(confirmedTime.confirmedTimestamp()).thenReturn(1800000601L, 1800000600L);

        worker.runOnce();

        assertThat(lifecycle.current(waiting.id()).status()).isEqualTo(CommandStatus.FAILED);
        verify(sender).send(
                org.mockito.ArgumentMatchers.argThat(value -> value.id().equals(ready.id())),
                eq("0xsig"), eq(null), eq(OWNER), eq(NOW));
    }

    @Test
    void createBatchWithDppPinsExactBytesAndSendsMetadataCall() {
        byte[] dpp = "{\"dppSchemaVersion\":1}".getBytes(StandardCharsets.UTF_8);
        String hash = org.web3j.utils.Numeric.toHexString(org.web3j.crypto.Hash.sha3(dpp));
        StageCommand command = createCommand(
                CommandStatus.ACCEPTED, null, "B-2026-0006", hash);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                command, dpp, null,
                "{\"productType\":\"BATTERY\",\"componentBatchIds\":[\"0x"
                        + "ab".repeat(32) + "\"]}")));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(false, 0, false));
        when(storage.store(dpp)).thenReturn(new StoredReport("bafydpp", "kubo"));

        worker.runOnce();

        verify(storage).store(org.mockito.ArgumentMatchers.same(dpp));
        verify(sender).sendCreateBatch(
                org.mockito.ArgumentMatchers.argThat(value ->
                        value.status() == CommandStatus.READY_TO_SUBMIT
                                && "bafydpp".equals(value.cid())),
                org.mockito.ArgumentMatchers.argThat(call ->
                        "BATTERY".equals(call.productType())
                                && call.componentBatchIds().equals(java.util.List.of("0x" + "ab".repeat(32)))
                                && hash.equalsIgnoreCase(call.dppMetadataHash())
                                && "bafydpp".equals(call.dppIpfsCid())),
                eq(OWNER), eq(NOW));
        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.READY_TO_SUBMIT);
        assertThat(lifecycle.current(command.id()).cid()).isEqualTo("bafydpp");
    }

    @Test
    void createBatchWithStoredCidDoesNotPinAgainAfterRestart() {
        byte[] dpp = "{\"dppSchemaVersion\":1}".getBytes(StandardCharsets.UTF_8);
        String hash = org.web3j.utils.Numeric.toHexString(org.web3j.crypto.Hash.sha3(dpp));
        StageCommand command = createCommand(
                CommandStatus.PINNING, "bafydpp", "B-2026-0006", hash);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                command, dpp, null, "{\"productType\":\"EBIKE\",\"componentBatchIds\":[]}")));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(false, 0, false));

        worker.runOnce();

        verify(storage, never()).store(any());
        verify(sender).sendCreateBatch(any(), any(), eq(OWNER), eq(NOW));
        assertThat(lifecycle.current(command.id()).cid()).isEqualTo("bafydpp");
    }

    @Test
    void createBatchWithMismatchedDppHashFailsBeforePinningOrSending() {
        byte[] dpp = "{\"dppSchemaVersion\":1}".getBytes(StandardCharsets.UTF_8);
        StageCommand command = createCommand(
                CommandStatus.ACCEPTED, null, "B-2026-0006", "0x" + "ff".repeat(32));
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                command, dpp, null, "{\"productType\":\"EBIKE\",\"componentBatchIds\":[]}")));

        worker.runOnce();

        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.FAILED);
        assertThat(lifecycle.current(command.id()).failureCode()).isEqualTo("DPP_HASH_MISMATCH");
        verify(storage, never()).store(any());
        verify(sender, never()).sendCreateBatch(any(), any(), any(), any());
    }

    @Test
    void linkComponentsPreflightsChainAndSendsLink() {
        String component = "0x" + "cd".repeat(32);
        StageCommand command = linkCommand(CommandStatus.ACCEPTED, "0x" + "aa".repeat(32));
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                command, null, null,
                "{\"componentBatchIds\":[\"" + component + "\"]}")));
        when(gateway.getBatch(command.batchId())).thenReturn(new BatchState(true, 2, false));
        when(gateway.getBatch(component)).thenReturn(new BatchState(true, 5, true));
        when(gateway.isComponentLinked(command.batchId(), component)).thenReturn(false);

        worker.runOnce();

        verify(sender).sendLinkComponents(
                org.mockito.ArgumentMatchers.argThat(value ->
                        value.status() == CommandStatus.READY_TO_SUBMIT),
                eq(java.util.List.of(component)), eq(OWNER), eq(NOW));
    }

    @Test
    void linkComponentsRejectsCompletedParentSelfLinkAndExistingLink() {
        StageCommand command = linkCommand(CommandStatus.ACCEPTED, "0x" + "aa".repeat(32));
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                command, null, null,
                "{\"componentBatchIds\":[\"" + command.batchId() + "\"]}")));
        worker.runOnce();
        assertThat(lifecycle.current(command.id()).failureCode()).isEqualTo("COMPONENT_SELF_LINK");
        verify(sender, never()).sendLinkComponents(any(), any(), any(), any());

        String component = "0x" + "cd".repeat(32);
        StageCommand completed = linkCommand(CommandStatus.ACCEPTED, "0x" + "ae".repeat(32));
        lifecycle.put(completed);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(completed));
        when(payloads.findById(completed.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                completed, null, null,
                "{\"componentBatchIds\":[\"" + component + "\"]}")));
        when(gateway.getBatch(completed.batchId())).thenReturn(new BatchState(true, 5, true));
        worker.runOnce();
        assertThat(lifecycle.current(completed.id()).failureCode()).isEqualTo("BATCH_ALREADY_COMPLETED");

        StageCommand linked = linkCommand(CommandStatus.ACCEPTED, "0x" + "af".repeat(32));
        lifecycle.put(linked);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(linked));
        when(payloads.findById(linked.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                linked, null, null,
                "{\"componentBatchIds\":[\"" + component + "\"]}")));
        when(gateway.getBatch(linked.batchId())).thenReturn(new BatchState(true, 2, false));
        when(gateway.getBatch(component)).thenReturn(new BatchState(true, 5, true));
        when(gateway.isComponentLinked(linked.batchId(), component)).thenReturn(true);
        worker.runOnce();
        assertThat(lifecycle.current(linked.id()).failureCode()).isEqualTo("COMPONENT_ALREADY_LINKED");
    }

    @Test
    void linkComponentsRejectsCycleDetectedBeforeSigning() {
        String parent = "0x" + "aa".repeat(32);
        String component = "0x" + "cd".repeat(32);
        StageCommand command = linkCommand(CommandStatus.ACCEPTED, parent);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                command, null, null,
                "{\"componentBatchIds\":[\"" + component + "\"]}")));
        when(gateway.getBatch(parent)).thenReturn(new BatchState(true, 2, false));
        when(gateway.getBatch(component)).thenReturn(new BatchState(true, 2, false));
        when(gateway.isComponentLinked(parent, component)).thenReturn(false);
        when(chainProperties.deploymentId()).thenReturn(new pl.pz.supplyblockchain.domain.DeploymentId(
                31337, "0x5fbdb2315678afecb367f032d93f642f64180aa3"));
        when(genealogyRepository.findAllComponentLinks(any()))
                .thenReturn(java.util.List.of(new ComponentLink(component, parent)));

        worker.runOnce();

        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.FAILED);
        assertThat(lifecycle.current(command.id()).failureCode()).isEqualTo("COMPONENT_CYCLE");
        verify(sender, never()).sendLinkComponents(any(), any(), any(), any());
    }

    @Test
    void recallBatchFetchesVerifiesPinsAndSendsRecall() {
        byte[] canonical = "{\"batchId\":\"x\",\"reason\":\"defect\"}".getBytes(StandardCharsets.UTF_8);
        String hash = org.web3j.utils.Numeric.toHexString(org.web3j.crypto.Hash.sha3(canonical));
        StageCommand command = recallCommand(CommandStatus.ACCEPTED, hash, "bafyreason");
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                command, null, null, "{}")));
        when(storage.fetch("bafyreason")).thenReturn(canonical);
        when(documentCanonicalizer.canonicalizeStrict(canonical))
                .thenReturn(new CanonicalReport(canonical, hash));
        when(storage.store(canonical)).thenReturn(new StoredReport("bafyreason", "kubo"));
        when(gateway.getBatch(command.batchId())).thenReturn(new BatchState(true, 2, false));
        when(gateway.isBatchRecalled(command.batchId())).thenReturn(false);

        worker.runOnce();

        verify(storage).fetch("bafyreason");
        verify(documentCanonicalizer).canonicalizeStrict(org.mockito.ArgumentMatchers.same(canonical));
        verify(storage).store(org.mockito.ArgumentMatchers.same(canonical));
        verify(payloads).saveCanonicalJcs(
                eq(command.id()), org.mockito.ArgumentMatchers.any(byte[].class));
        verify(sender).sendRecallBatch(
                org.mockito.ArgumentMatchers.argThat(value ->
                        value.status() == CommandStatus.READY_TO_SUBMIT
                                && "bafyreason".equals(value.cid())
                                && hash.equalsIgnoreCase(value.reportHash())),
                eq(OWNER), eq(NOW));
    }

    @Test
    void recallBatchRestartUsesStoredBytesWithoutFetchOrPinAgain() {
        byte[] canonical = "{\"batchId\":\"x\"}".getBytes(StandardCharsets.UTF_8);
        String hash = org.web3j.utils.Numeric.toHexString(org.web3j.crypto.Hash.sha3(canonical));
        StageCommand command = recallCommand(CommandStatus.PINNING, hash, "bafyreason");
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                command, canonical, null, "{}")));
        when(gateway.getBatch(command.batchId())).thenReturn(new BatchState(true, 5, true));
        when(gateway.isBatchRecalled(command.batchId())).thenReturn(false);

        worker.runOnce();

        verify(storage, never()).fetch(anyString());
        verify(storage, never()).store(any());
        verify(sender).sendRecallBatch(any(), eq(OWNER), eq(NOW));
    }

    @Test
    void recallBatchRejectsHashMismatchDocumentAndRetriesUnavailableStorage() {
        byte[] canonical = "{\"batchId\":\"x\"}".getBytes(StandardCharsets.UTF_8);
        StageCommand command = recallCommand(CommandStatus.ACCEPTED, "0x" + "11".repeat(32), "bafyreason");
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                command, null, null, "{}")));
        when(storage.fetch("bafyreason")).thenReturn(canonical);
        when(documentCanonicalizer.canonicalizeStrict(canonical))
                .thenReturn(new CanonicalReport(canonical, "0x" + "22".repeat(32)));

        worker.runOnce();

        assertThat(lifecycle.current(command.id()).status()).isEqualTo(CommandStatus.FAILED);
        assertThat(lifecycle.current(command.id()).failureCode()).isEqualTo("REASON_HASH_MISMATCH");
        verify(storage, never()).store(any());
        verify(sender, never()).sendRecallBatch(any(), any(), any());

        byte[] other = "{\"batchId\":\"y\"}".getBytes(StandardCharsets.UTF_8);
        String otherHash = org.web3j.utils.Numeric.toHexString(org.web3j.crypto.Hash.sha3(other));
        StageCommand retry = recallCommand(CommandStatus.ACCEPTED, otherHash, "bafyretry");
        lifecycle.put(retry);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(retry));
        when(payloads.findById(retry.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                retry, null, null, "{}")));
        when(storage.fetch("bafyretry")).thenThrow(new ReportStorageException(
                ReportStorageException.Reason.UNAVAILABLE, "kubo down", null));

        worker.runOnce();

        assertThat(lifecycle.current(retry.id()).status()).isEqualTo(CommandStatus.PINNING);
        assertThat(lifecycle.current(retry.id()).retryAt()).isEqualTo(NOW.plusSeconds(5));
        verify(sender, never()).sendRecallBatch(any(), any(), any());
    }

    @Test
    void recallBatchRejectsInvalidDocumentAndOnChainAlreadyRecalled() {
        byte[] bytes = "{\"batchId\":\"x\"}".getBytes(StandardCharsets.UTF_8);
        String hash = org.web3j.utils.Numeric.toHexString(org.web3j.crypto.Hash.sha3(bytes));
        StageCommand invalid = recallCommand(CommandStatus.ACCEPTED, hash, "bafyinvalid");
        lifecycle.put(invalid);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(invalid));
        when(payloads.findById(invalid.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                invalid, null, null, "{}")));
        when(storage.fetch("bafyinvalid")).thenReturn(bytes);
        when(documentCanonicalizer.canonicalizeStrict(bytes))
                .thenThrow(new DomainException(ErrorCode.SCHEMA_VIOLATION, "not canonical"));

        worker.runOnce();

        assertThat(lifecycle.current(invalid.id()).failureCode()).isEqualTo("REASON_DOCUMENT_INVALID");

        StageCommand recalled = recallCommand(CommandStatus.READY_TO_SUBMIT, hash, "bafyreason");
        lifecycle.put(recalled);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(recalled));
        when(payloads.findById(recalled.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                recalled, bytes, null, "{}")));
        when(gateway.getBatch(recalled.batchId())).thenReturn(new BatchState(true, 2, false));
        when(gateway.isBatchRecalled(recalled.batchId())).thenReturn(true);

        worker.runOnce();

        assertThat(lifecycle.current(recalled.id()).failureCode()).isEqualTo("BATCH_ALREADY_RECALLED");
        verify(sender, never()).sendRecallBatch(any(), any(), any());
    }

    @Test
    void transitCheckpointRoutesToTransitEncoderWithoutQaApproval() {
        byte[] jcs = "{\"measurements\":{\"delivered\":false}}".getBytes(StandardCharsets.UTF_8);
        StageCommand command = command(CommandType.STAGE, CommandStatus.ACCEPTED, 2, null, true);
        lifecycle.put(command);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(command));
        when(payloads.findById(command.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                command, jcs, "0xsig",
                "{\"measurements\":{\"delivered\":false}}")));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 2, false));

        worker.runOnce();

        verify(sender, never()).send(any(), any(), any(), any(), any());
        verify(sender).sendTransitCheckpoint(
                org.mockito.ArgumentMatchers.argThat(value ->
                        value.status() == CommandStatus.READY_TO_SUBMIT
                                && "bafy-test".equals(value.cid())),
                eq("0xsig"), eq(OWNER), eq(NOW));
        verify(approvals, never()).findActiveByCommandId(any());
    }

    @Test
    void transitCheckpointWithQaFailedOrCompletedBatchFailsBeforeSend() {
        byte[] jcs = "{\"measurements\":{\"delivered\":false}}".getBytes(StandardCharsets.UTF_8);
        StageCommand failedQa = command(CommandType.STAGE, CommandStatus.ACCEPTED, 1, null, false);
        lifecycle.put(failedQa);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(failedQa));
        when(payloads.findById(failedQa.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                failedQa, jcs, "0xsig", "{\"measurements\":{\"delivered\":false}}")));
        worker.runOnce();
        assertThat(lifecycle.current(failedQa.id()).failureCode())
                .isEqualTo("TRANSIT_REQUIRES_QA_PASSED");

        StageCommand completed = command(CommandType.STAGE, CommandStatus.ACCEPTED, 4, null, true);
        lifecycle.put(completed);
        when(leases.acquireNext(anyString(), any(), any())).thenReturn(Optional.of(completed));
        when(payloads.findById(completed.id())).thenReturn(Optional.of(new WorkerCommandPayload(
                completed, jcs, "0xsig", "{\"measurements\":{\"delivered\":false}}")));
        when(gateway.getBatch(anyString())).thenReturn(new BatchState(true, 5, true));
        worker.runOnce();
        assertThat(lifecycle.current(completed.id()).failureCode())
                .isEqualTo("BATCH_ALREADY_COMPLETED");
        verify(sender, never()).sendTransitCheckpoint(any(), any(), any(), any());
    }

    private StageCommand createCommand(
            CommandStatus status, String cid, String batchNumber, String reportHash) {
        return new StageCommand(
                UUID.randomUUID(), CommandType.CREATE_BATCH, STATION, "0x" + "a".repeat(64),
                batchNumber, null, null, null, reportHash, null, null, null,
                status, null, cid, null, null, null,
                NOW.minusSeconds(10), NOW.minusSeconds(10));
    }

    private StageCommand linkCommand(CommandStatus status, String batchId) {
        return new StageCommand(
                UUID.randomUUID(), CommandType.LINK_COMPONENTS, STATION, batchId,
                "B-2026-0006", null, null, null, null, null, null, null,
                status, null, null, null, null, null,
                NOW.minusSeconds(10), NOW.minusSeconds(10));
    }

    private StageCommand recallCommand(CommandStatus status, String hash, String cid) {
        return new StageCommand(
                UUID.randomUUID(), CommandType.RECALL_BATCH, STATION, "0x" + "aa".repeat(32),
                "B-2026-0005", null, null, null, hash, null, null, null,
                status, null, cid, null, null, null,
                NOW.minusSeconds(10), NOW.minusSeconds(10));
    }

    private QaApproval approval(StageCommand command) {
        return approval(command, 1800000600L);
    }

    private QaApproval approval(StageCommand command, long deadline) {
        return new QaApproval(
                UUID.randomUUID(), command.id(), QA, deadline, "0xapproval",
                QaApprovalStatus.PENDING, NOW);
    }

    private WorkerCommandPayload payload(StageCommand command) {
        return new WorkerCommandPayload(command, JCS, "0xsig", "{\"measurements\":{}}");
    }

    private StageCommand command(
            CommandType type, CommandStatus status, int stage, String cid, Boolean qaPassed) {
        return new StageCommand(
                UUID.randomUUID(), type, STATION, "0x" + "a".repeat(64),
                type == CommandType.CREATE_BATCH ? "B-2026-0001" : null,
                type == CommandType.CREATE_BATCH ? null : stage,
                type == CommandType.CREATE_BATCH ? null : STATION,
                type == CommandType.CREATE_BATCH ? null : CERTIFICATE,
                type == CommandType.CREATE_BATCH ? null : "0x" + "b".repeat(64),
                type == CommandType.CREATE_BATCH ? null : "0x" + "c".repeat(64),
                type == CommandType.CREATE_BATCH ? null : 1800000600L,
                type == CommandType.CREATE_BATCH ? null : qaPassed,
                status, null, cid, null, null, null,
                NOW.minusSeconds(10), NOW.minusSeconds(10));
    }

    private TransactionAttempt attempt(UUID commandId) {
        return new TransactionAttempt(
                UUID.randomUUID(), commandId, STATION,
                java.math.BigDecimal.ONE, "0x" + "d".repeat(64), "0xraw",
                "0x" + "e".repeat(64), java.math.BigDecimal.ONE, java.math.BigDecimal.TEN,
                java.math.BigDecimal.valueOf(21000), NOW, null, null, null, null, NOW);
    }

    private static final class FakeLifecycle implements CommandLifecycleRepository {
        private final Map<UUID, StageCommand> commands = new HashMap<>();
        private final java.util.List<CommandStatus> targets = new java.util.ArrayList<>();

        void put(StageCommand command) {
            commands.put(command.id(), command);
        }

        StageCommand current(UUID id) {
            return commands.get(id);
        }

        java.util.List<CommandStatus> targets() {
            return targets;
        }

        @Override
        public StageCommand transition(
                UUID commandId, String leaseOwner, CommandStatus expectedStatus,
                CommandStatus nextStatus, String cid, String failureCode,
                Long retryAllowedAfter, Instant retryAt, Instant now) {
            StageCommand current = commands.get(commandId);
            if (current == null || !OWNER.equals(leaseOwner) || current.status() != expectedStatus) {
                throw new LeaseLostException("lease lost");
            }
            targets.add(nextStatus);
            StageCommand updated = new StageCommand(
                    current.id(), current.type(), current.ownerAddress(), current.batchId(),
                    current.batchNumber(), current.stageId(), current.stationAddress(),
                    current.stationCertificateId(), current.reportHash(), current.signedPayloadDigest(),
                    current.deadline(), current.qaPassed(), nextStatus, current.outcome(),
                    cid == null ? current.cid() : cid,
                    nextStatus == CommandStatus.FAILED ? failureCode : null,
                    retryAt,
                    nextStatus == CommandStatus.FAILED ? retryAllowedAfter : null,
                    current.createdAt(), now);
            commands.put(commandId, updated);
            return updated;
        }
    }
}
