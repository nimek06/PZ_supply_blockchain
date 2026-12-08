package pl.pz.supplyblockchain.api.dto;

import java.util.List;

public record BatchImpactResponse(
        String sourceBatchId,
        String sourceBatchNumber,
        String sourceProductType,
        boolean sourceRecalled,
        List<ImpactedBatch> impactedBatches,
        ProjectionFreshnessResponse projection) {

    public record ImpactedBatch(
            int depth,
            String batchId,
            String batchNumber,
            String productType,
            boolean completed,
            boolean recalled,
            Integer lastStageId,
            String lastStageCode,
            String lastOutcome,
            String lastCid,
            Long lastBlockTimestamp) {
    }
}
