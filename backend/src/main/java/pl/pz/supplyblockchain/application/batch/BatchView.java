package pl.pz.supplyblockchain.application.batch;

public record BatchView(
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
        ProjectionFreshness projection) {

    public BatchView(
            String batchId,
            String batchNumber,
            boolean completed,
            Integer nextStage,
            ProjectionFreshness projection) {
        this(
                batchId,
                batchNumber,
                completed,
                nextStage,
                "EBIKE",
                null,
                null,
                0,
                0,
                false,
                null,
                null,
                projection);
    }

    public record ProjectionFreshness(
            long lastIndexedBlock,
            long requiredConfirmations,
            boolean stale) {
    }
}
