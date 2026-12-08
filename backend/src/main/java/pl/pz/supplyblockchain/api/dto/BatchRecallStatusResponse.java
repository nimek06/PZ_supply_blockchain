package pl.pz.supplyblockchain.api.dto;

import java.util.List;

public record BatchRecallStatusResponse(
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
        ProjectionFreshnessResponse projection) {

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
