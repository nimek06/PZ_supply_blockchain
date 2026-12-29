package pl.pz.supplyblockchain.api;

import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.pz.supplyblockchain.api.dto.BatchComponentPageResponse;
import pl.pz.supplyblockchain.api.dto.BatchImpactResponse;
import pl.pz.supplyblockchain.api.dto.BatchRecallStatusResponse;
import pl.pz.supplyblockchain.api.dto.BatchResponse;
import pl.pz.supplyblockchain.api.dto.CommandAcceptedResponse;
import pl.pz.supplyblockchain.api.dto.CreateBatchRequest;
import pl.pz.supplyblockchain.api.dto.HistoryEntryResponse;
import pl.pz.supplyblockchain.api.dto.HistoryPageResponse;
import pl.pz.supplyblockchain.api.dto.ProjectionFreshnessResponse;
import pl.pz.supplyblockchain.application.AuthService;
import pl.pz.supplyblockchain.application.BatchQueryService;
import pl.pz.supplyblockchain.application.CreateBatchService;
import pl.pz.supplyblockchain.application.commands.CreateBatchCommand;
import pl.pz.supplyblockchain.application.batch.BatchGenealogyPageView;
import pl.pz.supplyblockchain.application.batch.BatchHistoryPageView;
import pl.pz.supplyblockchain.application.batch.BatchImpactView;
import pl.pz.supplyblockchain.application.batch.BatchRecallStatusView;
import pl.pz.supplyblockchain.application.batch.BatchView;
import pl.pz.supplyblockchain.domain.StageCommand;

@RestController
@RequestMapping("/api/v1")
public class BatchController {

    private final CreateBatchService createBatchService;
    private final BatchQueryService batchQueryService;
    private final AuthService authService;

    public BatchController(
            CreateBatchService createBatchService,
            BatchQueryService batchQueryService,
            AuthService authService) {
        this.createBatchService = createBatchService;
        this.batchQueryService = batchQueryService;
        this.authService = authService;
    }

    @PostMapping("/batches")
    public ResponseEntity<CommandAcceptedResponse> create(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) CreateBatchRequest request) {
        String owner = authService.authenticateRequired(authorization);
        CreateBatchCommand action = request == null
                ? CreateBatchCommand.empty()
                : new CreateBatchCommand(
                        request.productType(),
                        request.componentBatchIds(),
                        request.dppMetadata(),
                        request.requestFingerprint());
        StageCommand accepted = createBatchService.create(owner, idempotencyKey, action);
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

    @GetMapping("/batches/{batchId}")
    public BatchResponse getByBatchId(@PathVariable String batchId) {
        return toResponse(batchQueryService.findByBatchId(batchId));
    }

    @GetMapping("/batch-numbers/{batchNumber}")
    public BatchResponse getByBatchNumber(@PathVariable String batchNumber) {
        return toResponse(batchQueryService.findByBatchNumber(batchNumber));
    }

    @GetMapping("/batches/{batchId}/history")
    public HistoryPageResponse getHistory(
            @PathVariable String batchId,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestParam(value = "cursor", required = false) String cursor) {
        BatchHistoryPageView page = batchQueryService.findHistory(batchId, limit, cursor);
        return new HistoryPageResponse(
                page.items().stream().map(BatchController::toHistoryEntry).toList(),
                page.nextCursor(),
                toFreshness(page.projection()));
    }

    @GetMapping("/batches/{batchId}/components")
    public BatchComponentPageResponse getComponents(
            @PathVariable String batchId,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "productType", required = false) String productType) {
        return toGenealogyPage(batchQueryService.findComponents(batchId, limit, cursor, productType));
    }

    @GetMapping("/batches/{batchId}/used-in")
    public BatchComponentPageResponse getUsedIn(
            @PathVariable String batchId,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "productType", required = false) String productType) {
        return toGenealogyPage(batchQueryService.findUsedIn(batchId, limit, cursor, productType));
    }

    @GetMapping("/batches/{batchId}/recall-status")
    public BatchRecallStatusResponse getRecallStatus(@PathVariable String batchId) {
        BatchRecallStatusView view = batchQueryService.findRecallStatus(batchId);
        return new BatchRecallStatusResponse(
                view.batchId(),
                view.batchNumber(),
                view.directlyRecalled(),
                view.anyComponentRecalled(),
                view.recallReasonHash(),
                view.recallReasonCid(),
                view.recallBlockNumber(),
                view.recallBlockTimestamp(),
                view.recallTxHash(),
                view.recalledComponents().stream()
                        .map(item -> new BatchRecallStatusResponse.RecalledComponent(
                                item.depth(),
                                item.batchId(),
                                item.batchNumber(),
                                item.productType(),
                                item.recallReasonHash(),
                                item.recallReasonCid(),
                                item.recallBlockNumber(),
                                item.recallBlockTimestamp(),
                                item.recallTxHash()))
                        .toList(),
                toFreshness(view.projection()));
    }

    @GetMapping("/batches/{batchId}/impact")
    public BatchImpactResponse getImpact(@PathVariable String batchId) {
        BatchImpactView view = batchQueryService.findImpact(batchId);
        return new BatchImpactResponse(
                view.sourceBatchId(),
                view.sourceBatchNumber(),
                view.sourceProductType(),
                view.sourceRecalled(),
                view.impactedBatches().stream()
                        .map(item -> new BatchImpactResponse.ImpactedBatch(
                                item.depth(),
                                item.batchId(),
                                item.batchNumber(),
                                item.productType(),
                                item.completed(),
                                item.recalled(),
                                item.lastStageId(),
                                item.lastStageCode(),
                                item.lastOutcome(),
                                item.lastCid(),
                                item.lastBlockTimestamp()))
                        .toList(),
                toFreshness(view.projection()));
    }

    private static BatchComponentPageResponse toGenealogyPage(BatchGenealogyPageView page) {
        return new BatchComponentPageResponse(
                page.items().stream()
                        .map(item -> new BatchComponentPageResponse.Item(
                                item.batchId(),
                                item.batchNumber(),
                                item.productType(),
                                item.completed(),
                                item.recalled(),
                                item.txHash(),
                                item.blockNumber(),
                                item.blockTimestamp()))
                        .toList(),
                page.nextCursor(),
                toFreshness(page.projection()));
    }

    private static HistoryEntryResponse toHistoryEntry(BatchHistoryPageView.HistoryEntryView entry) {
        return new HistoryEntryResponse(
                entry.stageId(),
                entry.stageCode(),
                entry.outcome(),
                entry.reportHash(),
                entry.cid(),
                entry.station(),
                entry.qaOperator(),
                entry.txHash(),
                entry.blockNumber(),
                entry.blockTimestamp(),
                entry.txIndex(),
                entry.logIndex(),
                entry.confirmations(),
                entry.confirmed());
    }

    private static BatchResponse toResponse(BatchView view) {
        return new BatchResponse(
                view.batchId(),
                view.batchNumber(),
                view.completed(),
                view.nextStage(),
                view.productType(),
                view.dppMetadataHash(),
                view.dppIpfsCid(),
                view.componentCount(),
                view.usedInCount(),
                view.recalled(),
                view.recallReasonHash(),
                view.recallReasonCid(),
                toFreshness(view.projection()));
    }

    private static ProjectionFreshnessResponse toFreshness(BatchView.ProjectionFreshness projection) {
        return new ProjectionFreshnessResponse(
                projection.lastIndexedBlock(),
                projection.requiredConfirmations(),
                projection.stale());
    }
}
