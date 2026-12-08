package pl.pz.supplyblockchain.api;

import java.time.Instant;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import pl.pz.supplyblockchain.api.dto.CommandStatusResponse;
import pl.pz.supplyblockchain.api.dto.QaApprovalRequest;
import pl.pz.supplyblockchain.application.AuthService;
import pl.pz.supplyblockchain.application.QaApprovalService;
import pl.pz.supplyblockchain.domain.StageCommand;

@RestController
public class QaApprovalController {

    private final QaApprovalService approvalService;
    private final AuthService authService;

    public QaApprovalController(QaApprovalService approvalService, AuthService authService) {
        this.approvalService = approvalService;
        this.authService = authService;
    }

    @PostMapping("/api/v1/qa/candidates/{commandId}/approval")
    public CommandStatusResponse approve(
            @PathVariable UUID commandId,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody QaApprovalRequest request) {
        String requester = authService.authenticateRequired(authorization);
        StageCommand command = approvalService.approve(
                commandId, requester, request.approvalDeadline(), request.signature());
        return new CommandStatusResponse(
                command.id(),
                command.type().name(),
                command.status().name(),
                command.outcome() == null ? null : command.outcome().name(),
                command.batchId(),
                command.batchNumber(),
                command.stageId(),
                command.reportHash(),
                command.cid(),
                null,
                command.failureCode(),
                epochSeconds(command.retryAt()),
                command.retryAllowedAfter(),
                command.deadline(),
                command.createdAt().getEpochSecond(),
                command.updatedAt().getEpochSecond());
    }

    private static Long epochSeconds(Instant value) {
        return value == null ? null : value.getEpochSecond();
    }
}
