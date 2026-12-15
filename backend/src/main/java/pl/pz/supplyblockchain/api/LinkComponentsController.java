package pl.pz.supplyblockchain.api;

import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.pz.supplyblockchain.api.dto.CommandAcceptedResponse;
import pl.pz.supplyblockchain.api.dto.ComponentLinkRequest;
import pl.pz.supplyblockchain.application.AuthService;
import pl.pz.supplyblockchain.application.LinkComponentsService;
import pl.pz.supplyblockchain.domain.StageCommand;

@RestController
@RequestMapping("/api/v1/batches")
public class LinkComponentsController {

    private final LinkComponentsService linkComponentsService;
    private final AuthService authService;

    public LinkComponentsController(
            LinkComponentsService linkComponentsService, AuthService authService) {
        this.linkComponentsService = linkComponentsService;
        this.authService = authService;
    }

    @PostMapping("/{batchId}/components")
    public ResponseEntity<CommandAcceptedResponse> link(
            @PathVariable String batchId,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) ComponentLinkRequest request) {
        String owner = authService.authenticateRequired(authorization);
        StageCommand accepted = linkComponentsService.link(
                owner, idempotencyKey, batchId, request == null ? null : request.componentBatchIds());
        String statusUrl = "/api/v1/commands/" + accepted.id();
        return ResponseEntity.accepted()
                .location(URI.create(statusUrl))
                .body(new CommandAcceptedResponse(
                        accepted.id(),
                        accepted.type().name(),
                        accepted.status().name(),
                        statusUrl,
                        accepted.batchId(),
                        accepted.batchNumber()));
    }
}
