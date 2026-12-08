package pl.pz.supplyblockchain.api.dto;

public record BatchResponse(
        String batchId,
        String batchNumber,
        boolean completed,
        Integer nextStage,
        String productType,
        String dppMetadataHash,
        String dppIpfsCid,
        int componentCount,
        int usedInCount,
        boolean recalled,
        String recallReasonHash,
        String recallReasonCid,
        ProjectionFreshnessResponse projection) {
}
