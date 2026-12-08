package pl.pz.supplyblockchain.application.batch;

import java.util.List;

public record BatchImpactView(
        String sourceBatchId,
        String sourceBatchNumber,
        String sourceProductType,
        boolean sourceRecalled,
        List<ImpactedBatch> impactedBatches,
        BatchView.ProjectionFreshness projection) {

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
