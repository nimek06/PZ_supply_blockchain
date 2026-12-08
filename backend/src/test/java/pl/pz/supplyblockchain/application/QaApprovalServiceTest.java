package pl.pz.supplyblockchain.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.Sign;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.ConfirmedBlockTimeSource;
import pl.pz.supplyblockchain.application.ports.QaApprovalRepository;
import pl.pz.supplyblockchain.application.ports.RoleRegistry;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.CommandOutcome;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.QaApproval;
import pl.pz.supplyblockchain.domain.QaApprovalStatus;
import pl.pz.supplyblockchain.domain.Role;
import pl.pz.supplyblockchain.domain.StageApprovalMessage;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.infrastructure.blockchain.Web3jEip712Verifier;
import pl.pz.supplyblockchain.support.SignatureVectorFixture;
import tools.jackson.databind.json.JsonMapper;

class QaApprovalServiceTest {

    private static final String CONTRACT = "0x5fbdb2315678afecb367f032d93f642f64180aa3";
    private static final DeploymentId DEPLOYMENT = new DeploymentId(31337, CONTRACT);
    private static final long NOW = 1800000000L;
    private static final Credentials STATION_KEY = Credentials.create(
            "0x59c6995e998f97a5a0044966f0945389dc9e86dae88c7a8412f4603b6b78690d");
    private static final Credentials QA_KEY = Credentials.create(
            "0x5de4111afa1a4b94908f83103eb1f1706367c2e68ca870fc3fb9a804cdab365a");

    private final CommandRepository commands = mock(CommandRepository.class);
    private final QaApprovalRepository approvals = mock(QaApprovalRepository.class);
    private final RoleRegistry roleRegistry = mock(RoleRegistry.class);
    private final ConfirmedBlockTimeSource confirmedTime = mock(ConfirmedBlockTimeSource.class);
    private final Web3jEip712Verifier verifier = new Web3jEip712Verifier(
            new ChainProperties(31337, CONTRACT, "SupplyChain", "1", 3600));

    private QaApprovalService service;
    private SignatureVectorFixture vector;

    @BeforeEach
    void setUp() throws Exception {
        vector = SignatureVectorFixture.load(JsonMapper.builder().build());
        service = new QaApprovalService(
                commands,
                approvals,
                verifier,
                new RoleService(roleRegistry),
                confirmedTime,
                new ChainProperties(31337, CONTRACT, "SupplyChain", "1", 3600),
                Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC));
        when(roleRegistry.rolesOf(anyString())).thenReturn(Set.of(Role.QA_INSPECTOR_ROLE));
        when(approvals.findActiveByCommandId(any())).thenReturn(Optional.empty());
        when(confirmedTime.confirmedTimestamp()).thenReturn(NOW);
    }

    @Test
    void validApprovalIsPersistedAndMarksCommandReady() {
        StageCommand command = command(CommandStatus.WAITING_FOR_QA);
        stub(command);
        when(approvals.savePendingAndMarkReady(any(), eq(DEPLOYMENT), anyLong()))
                .thenReturn(withStatus(command, CommandStatus.READY_TO_SUBMIT));

        StageCommand result = service.approve(
                command.id(), qa(), approvalDeadline(), approvalSignature());

        ArgumentCaptor<QaApproval> saved = ArgumentCaptor.forClass(QaApproval.class);
        verify(approvals).savePendingAndMarkReady(saved.capture(), eq(DEPLOYMENT), eq(NOW));
        assertThat(saved.getValue().commandId()).isEqualTo(command.id());
        assertThat(saved.getValue().operatorAddress()).isEqualTo(qa());
        assertThat(saved.getValue().approvalDeadline()).isEqualTo(approvalDeadline());
        assertThat(saved.getValue().signature()).isEqualTo(approvalSignature());
        assertThat(saved.getValue().status()).isEqualTo(QaApprovalStatus.PENDING);
        assertThat(result.status()).isEqualTo(CommandStatus.READY_TO_SUBMIT);
    }

    @Test
    void missingDeadlineAndSignatureAreSchemaViolations() {
        UUID id = UUID.randomUUID();

        assertCode(() -> service.approve(id, qa(), null, approvalSignature()),
                ErrorCode.SCHEMA_VIOLATION);
        assertCode(() -> service.approve(id, qa(), approvalDeadline(), " "),
                ErrorCode.SCHEMA_VIOLATION);
        verifyNoSave();
    }

    @Test
    void malformedSignatureIsRejected() {
        StageCommand command = command(CommandStatus.WAITING_FOR_QA);
        stub(command);

        assertCode(() -> service.approve(command.id(), qa(), approvalDeadline(), "0x1234"),
                ErrorCode.INVALID_SIGNATURE);
        verifyNoSave();
    }

    @Test
    void zeroOrOneRecoveryIdIsRejectedBeforePersistence() {
        StageCommand command = command(CommandStatus.WAITING_FOR_QA);
        stub(command);
        String valid = approvalSignature();

        for (String recoveryId : new String[]{"00", "01"}) {
            String signature = valid.substring(0, valid.length() - 2) + recoveryId;
            assertCode(() -> service.approve(command.id(), qa(), approvalDeadline(), signature),
                    ErrorCode.INVALID_SIGNATURE);
        }
        verifyNoSave();
    }

    @Test
    void signerMustMatchSession() {
        StageCommand command = command(CommandStatus.WAITING_FOR_QA);
        stub(command);

        assertCode(() -> service.approve(
                command.id(), "0x0000000000000000000000000000000000000001",
                approvalDeadline(), approvalSignature()), ErrorCode.SIGNER_MISMATCH);
        verifyNoSave();
    }

    @Test
    void currentQaRoleIsRequired() {
        StageCommand command = command(CommandStatus.WAITING_FOR_QA);
        stub(command);
        when(roleRegistry.rolesOf(qa())).thenReturn(Set.of());

        assertCode(() -> service.approve(command.id(), qa(), approvalDeadline(), approvalSignature()),
                ErrorCode.ROLE_MISSING);
        verifyNoSave();
    }

    @Test
    void stationCannotApproveItsOwnReport() {
        StageCommand command = command(CommandStatus.WAITING_FOR_QA);
        stub(command);
        String signature = signApproval(approvalDeadline(), STATION_KEY);

        assertCode(() -> service.approve(command.id(), station(), approvalDeadline(), signature),
                ErrorCode.SAME_STATION_AND_OPERATOR);
        verifyNoSave();
    }

    @Test
    void expiredApprovalDeadlineIsRejected() {
        StageCommand command = command(CommandStatus.WAITING_FOR_QA);
        stub(command);
        long deadline = NOW - 1;
        String signature = signApproval(deadline, QA_KEY);

        assertCode(() -> service.approve(command.id(), qa(), deadline, signature),
                ErrorCode.DEADLINE_EXPIRED);
        verifyNoSave();
    }

    @Test
    void approvalDeadlineOutsideWindowIsRejected() {
        StageCommand command = command(CommandStatus.WAITING_FOR_QA);
        stub(command);
        long deadline = NOW + 3601;
        String signature = signApproval(deadline, QA_KEY);

        assertCode(() -> service.approve(command.id(), qa(), deadline, signature),
                ErrorCode.DEADLINE_TOO_FAR);
        verifyNoSave();
    }

    @Test
    void expiredCandidateReturnsGone() {
        StageCommand command = command(CommandStatus.WAITING_FOR_QA);
        stub(command);
        when(confirmedTime.confirmedTimestamp()).thenReturn(command.deadline() + 1);

        assertCode(() -> service.approve(command.id(), qa(), approvalDeadline(), approvalSignature()),
                ErrorCode.CANDIDATE_EXPIRED);
        verifyNoSave();
    }

    @Test
    void expiredCandidateTakesPrecedenceOverExistingApproval() {
        StageCommand command = command(CommandStatus.FAILED);
        stub(command);
        when(approvals.findActiveByCommandId(command.id())).thenReturn(Optional.of(
                approval(command, "0x0000000000000000000000000000000000000001",
                        command.deadline() + 600, "0xother")));
        when(confirmedTime.confirmedTimestamp()).thenReturn(command.deadline() + 1);

        assertCode(() -> service.approve(command.id(), qa(), approvalDeadline(), approvalSignature()),
                ErrorCode.CANDIDATE_EXPIRED);
        verifyNoSave();
    }

    @Test
    void unknownCandidateReturnsNotFound() {
        UUID id = UUID.randomUUID();
        when(commands.findById(DEPLOYMENT, id)).thenReturn(Optional.empty());

        assertCode(() -> service.approve(id, qa(), approvalDeadline(), approvalSignature()),
                ErrorCode.NOT_FOUND);
        verifyNoSave();
    }

    @Test
    void firstApprovalOutsideWaitingStateConflicts() {
        StageCommand command = command(CommandStatus.READY_TO_SUBMIT);
        stub(command);

        assertCode(() -> service.approve(command.id(), qa(), approvalDeadline(), approvalSignature()),
                ErrorCode.NOT_WAITING_FOR_QA);
        verifyNoSave();
    }

    @Test
    void differentOperatorWithValidApprovalConflicts() {
        StageCommand command = command(CommandStatus.READY_TO_SUBMIT);
        stub(command);
        when(approvals.findActiveByCommandId(command.id())).thenReturn(Optional.of(
                approval(command, "0x0000000000000000000000000000000000000001",
                        approvalDeadline(), "0xother")));

        assertCode(() -> service.approve(command.id(), qa(), approvalDeadline(), approvalSignature()),
                ErrorCode.APPROVAL_CONFLICT);
        verifyNoSave();
    }

    @Test
    void changedApprovalDoesNotOverwriteExistingApproval() {
        StageCommand command = command(CommandStatus.READY_TO_SUBMIT);
        stub(command);
        when(approvals.findActiveByCommandId(command.id())).thenReturn(Optional.of(
                approval(command, qa(), approvalDeadline(), "0xprevious")));

        assertCode(() -> service.approve(command.id(), qa(), approvalDeadline(), approvalSignature()),
                ErrorCode.APPROVAL_CONFLICT);
        verifyNoSave();
    }

    @Test
    void identicalRetryReturnsCurrentCommandWithoutAnotherSave() {
        StageCommand command = command(CommandStatus.SUBMITTED);
        stub(command);
        when(approvals.findActiveByCommandId(command.id())).thenReturn(Optional.of(
                approval(command, qa(), approvalDeadline(), approvalSignature())));

        StageCommand result = service.approve(
                command.id(), qa(), approvalDeadline(), approvalSignature());

        assertThat(result.status()).isEqualTo(CommandStatus.SUBMITTED);
        verifyNoSave();
    }

    @Test
    void unavailableRoleRegistryCreatesNoApproval() {
        StageCommand command = command(CommandStatus.WAITING_FOR_QA);
        stub(command);
        when(roleRegistry.rolesOf(qa())).thenThrow(
                new DomainException(ErrorCode.DEPENDENCY_UNAVAILABLE, "rpc down"));

        assertCode(() -> service.approve(command.id(), qa(), approvalDeadline(), approvalSignature()),
                ErrorCode.DEPENDENCY_UNAVAILABLE);
        verifyNoSave();
    }

    private void stub(StageCommand command) {
        when(commands.findById(DEPLOYMENT, command.id())).thenReturn(Optional.of(command));
    }

    private void verifyNoSave() {
        verify(approvals, never()).savePendingAndMarkReady(any(), any(), anyLong());
    }

    private StageCommand command(CommandStatus status) {
        return new StageCommand(
                UUID.randomUUID(), CommandType.STAGE, station(), batchId(), "B-2026-0001", 2,
                station(), "0xcert", reportHash(), "0xdigest", approvalDeadline(), true,
                status, null, "bafy-test", null, null, null,
                Instant.ofEpochSecond(NOW), Instant.ofEpochSecond(NOW));
    }

    private static StageCommand withStatus(StageCommand command, CommandStatus status) {
        CommandOutcome outcome = command.outcome();
        return new StageCommand(
                command.id(), command.type(), command.ownerAddress(), command.batchId(),
                command.batchNumber(), command.stageId(), command.stationAddress(),
                command.stationCertificateId(), command.reportHash(), command.signedPayloadDigest(),
                command.deadline(), command.qaPassed(), status, outcome, command.cid(),
                command.failureCode(), command.retryAt(), command.retryAllowedAfter(),
                command.createdAt(), command.updatedAt());
    }

    private QaApproval approval(
            StageCommand command, String operator, long deadline, String signature) {
        return new QaApproval(
                UUID.randomUUID(), command.id(), operator, deadline, signature,
                QaApprovalStatus.PENDING, Instant.ofEpochSecond(NOW));
    }

    private String signApproval(long deadline, Credentials signer) {
        String digest = verifier.verifyApproval(
                new StageApprovalMessage(batchId(), 2, reportHash(), deadline),
                approvalSignature()).digest();
        Sign.SignatureData signed = Sign.signMessage(
                Numeric.hexStringToByteArray(digest), signer.getEcKeyPair(), false);
        byte[] signature = new byte[65];
        System.arraycopy(signed.getR(), 0, signature, 0, 32);
        System.arraycopy(signed.getS(), 0, signature, 32, 32);
        System.arraycopy(signed.getV(), 0, signature, 64, 1);
        return Numeric.toHexString(signature);
    }

    private String batchId() {
        return vector.stageApproval().message().get("batchId").asString();
    }

    private String reportHash() {
        return vector.stageApproval().message().get("reportHash").asString();
    }

    private long approvalDeadline() {
        return vector.stageApproval().message().get("deadline").asLong();
    }

    private String approvalSignature() {
        return vector.stageApproval().signature();
    }

    private String qa() {
        return vector.stageApproval().signer().toLowerCase();
    }

    private String station() {
        return vector.stageCompletion().signer().toLowerCase();
    }

    private static void assertCode(
            org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOf(DomainException.class)
                .satisfies(exception -> assertThat(((DomainException) exception).code()).isEqualTo(code));
    }
}
