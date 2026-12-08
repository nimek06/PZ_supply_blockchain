package pl.pz.supplyblockchain.application.batch;

import java.util.List;

public record BatchRecallStatusView(
        String batchId,
        String batchNumber,
        boolean directlyRecalled,
        boolean anyComponentRecalled,
        String recallReasonHash,
        String recallReasonCid,
        Long recallBlockNumber,
        Long recallBlockTimestamp,
        String recallTxHash,
        List<RecalledComponent> recalledComponents,
        BatchView.ProjectionFreshness projection) {

    public record RecalledComponent(
            int depth,
            String batchId,
            String batchNumber,
            String productType,
            String recallReasonHash,
            String recallReasonCid,
            Long recallBlockNumber,
            Long recallBlockTimestamp,
            String recallTxHash) {
    }
}
