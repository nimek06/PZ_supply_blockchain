package pl.pz.supplyblockchain.api;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.pz.supplyblockchain.api.dto.Eip712DomainResponse;
import pl.pz.supplyblockchain.api.dto.QaCandidatePageResponse;
import pl.pz.supplyblockchain.api.dto.QaCandidateResponse;
import pl.pz.supplyblockchain.application.AuthService;
import pl.pz.supplyblockchain.application.QaCandidateQueryService;
import pl.pz.supplyblockchain.application.qa.QaCandidatePageView;
import pl.pz.supplyblockchain.application.qa.QaCandidateView;

@RestController
@RequestMapping("/api/v1/qa/candidates")
public class QaCandidateController {

    private final QaCandidateQueryService queryService;
    private final AuthService authService;

    public QaCandidateController(
            QaCandidateQueryService queryService, AuthService authService) {
        this.queryService = queryService;
        this.authService = authService;
    }

    @GetMapping
    public QaCandidatePageResponse list(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestParam(value = "cursor", required = false) String cursor) {
        String requester = authService.authenticateRequired(authorization);
        QaCandidatePageView page = queryService.list(requester, limit, cursor);
        return new QaCandidatePageResponse(
                page.items().stream().map(QaCandidateController::toResponse).toList(),
                page.nextCursor());
    }

    @GetMapping("/{commandId}")
    public QaCandidateResponse get(
            @PathVariable UUID commandId,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String requester = authService.authenticateRequired(authorization);
        return toResponse(queryService.get(commandId, requester));
    }

    private static QaCandidateResponse toResponse(QaCandidateView view) {
        return new QaCandidateResponse(
                view.commandId(),
                view.batchId(),
                view.batchNumber(),
                view.stageId(),
                view.station(),
                view.reportHash(),
                view.cid(),
                view.report(),
                view.deadline(),
                view.approvalDeadlineSuggested(),
                new Eip712DomainResponse(
                        view.domain().name(),
                        view.domain().version(),
                        view.domain().chainId(),
                        view.domain().verifyingContract()),
                view.approvalState());
    }
}
