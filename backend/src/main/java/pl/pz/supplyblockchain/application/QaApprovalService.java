package pl.pz.supplyblockchain.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.ConfirmedBlockTimeSource;
import pl.pz.supplyblockchain.application.ports.QaApprovalRepository;
import pl.pz.supplyblockchain.application.ports.StageCompletionVerifier;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.QaApproval;
import pl.pz.supplyblockchain.domain.QaApprovalStatus;
import pl.pz.supplyblockchain.domain.SignatureVerification;
import pl.pz.supplyblockchain.domain.StageApprovalMessage;
import pl.pz.supplyblockchain.domain.StageCommand;

@Service
public class QaApprovalService {

    private static final int QA_STAGE = 2;

    private final CommandRepository commandRepository;
    private final QaApprovalRepository approvalRepository;
    private final StageCompletionVerifier signatureVerifier;
    private final RoleService roleService;
    private final ConfirmedBlockTimeSource confirmedBlockTime;
    private final ChainProperties chainProperties;
    private final Clock clock;

    public QaApprovalService(
            CommandRepository commandRepository,
            QaApprovalRepository approvalRepository,
            StageCompletionVerifier signatureVerifier,
            RoleService roleService,
            ConfirmedBlockTimeSource confirmedBlockTime,
            ChainProperties chainProperties,
            Clock clock) {
        this.commandRepository = commandRepository;
        this.approvalRepository = approvalRepository;
        this.signatureVerifier = signatureVerifier;
        this.roleService = roleService;
        this.confirmedBlockTime = confirmedBlockTime;
        this.chainProperties = chainProperties;
        this.clock = clock;
    }

    public StageCommand approve(
            UUID commandId, String requesterAddress, Long approvalDeadline, String signature) {
        if (approvalDeadline == null || approvalDeadline <= 0) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "approvalDeadline must be a positive Unix timestamp");
        }
        if (signature == null || signature.isBlank()) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, "signature is required");
        }

        DeploymentId deploymentId = chainProperties.deploymentId();
        StageCommand command = commandRepository.findById(deploymentId, commandId)
                .orElseThrow(QaApprovalService::notFound);
        if (!hasCandidateShape(command)) {
            throw new DomainException(
                    ErrorCode.NOT_WAITING_FOR_QA, "command is not a QA approval candidate");
        }

        SignatureVerification verification = signatureVerifier.verifyApproval(
                new StageApprovalMessage(
                        command.batchId(), command.stageId(), command.reportHash(), approvalDeadline),
                signature);
        String operator = verification.signerAddress().toLowerCase(Locale.ROOT);
        if (!operator.equalsIgnoreCase(requesterAddress)) {
            throw new DomainException(
                    ErrorCode.SIGNER_MISMATCH, "authenticated session does not belong to the approval signer");
        }
        if (operator.equalsIgnoreCase(command.stationAddress())) {
            throw new DomainException(
                    ErrorCode.SAME_STATION_AND_OPERATOR, "approval operator must differ from the station");
        }
        roleService.requireQaInspector(operator);

        long confirmedNow = confirmedBlockTime.confirmedTimestamp();
        Optional<QaApproval> existing = approvalRepository.findActiveByCommandId(commandId);
        if (existing.filter(approval -> sameApproval(approval, operator, approvalDeadline, signature))
                .isPresent()) {
            return command;
        }
        if ((command.status() == CommandStatus.FAILED
                        || command.status() == CommandStatus.WAITING_FOR_QA)
                && confirmedNow > command.deadline()) {
            throw candidateExpired();
        }
        if (existing.filter(approval -> approval.approvalDeadline() >= confirmedNow).isPresent()) {
            throw new DomainException(
                    ErrorCode.APPROVAL_CONFLICT, "a different valid approval already exists");
        }
        if (command.status() != CommandStatus.WAITING_FOR_QA) {
            throw new DomainException(
                    ErrorCode.NOT_WAITING_FOR_QA, "command is not waiting for QA approval");
        }
        if (confirmedNow > approvalDeadline) {
            throw new DomainException(
                    ErrorCode.DEADLINE_EXPIRED, "approvalDeadline has already passed");
        }
        long now = clock.instant().getEpochSecond();
        if (approvalDeadline > now + chainProperties.maxDeadlineWindowSeconds()) {
            throw new DomainException(
                    ErrorCode.DEADLINE_TOO_FAR,
                    "approvalDeadline is further than the configured limit from now");
        }

        QaApproval approval = new QaApproval(
                UUID.randomUUID(),
                commandId,
                operator,
                approvalDeadline,
                signature,
                QaApprovalStatus.PENDING,
                Instant.now(clock));
        return approvalRepository.savePendingAndMarkReady(approval, deploymentId, confirmedNow);
    }

    private static boolean hasCandidateShape(StageCommand command) {
        return command.type() == CommandType.STAGE
                && command.stageId() != null
                && command.stageId() == QA_STAGE
                && Boolean.TRUE.equals(command.qaPassed())
                && command.batchId() != null
                && command.reportHash() != null
                && command.stationAddress() != null
                && command.deadline() != null
                && command.cid() != null
                && !command.cid().isBlank();
    }

    private static boolean sameApproval(
            QaApproval approval, String operator, long approvalDeadline, String signature) {
        return approval.operatorAddress().equalsIgnoreCase(operator)
                && approval.approvalDeadline() == approvalDeadline
                && approval.signature().equalsIgnoreCase(signature);
    }

    private static DomainException notFound() {
        return new DomainException(ErrorCode.NOT_FOUND, "QA candidate not found");
    }

    private static DomainException candidateExpired() {
        return new DomainException(ErrorCode.CANDIDATE_EXPIRED, "QA candidate has expired");
    }
}
