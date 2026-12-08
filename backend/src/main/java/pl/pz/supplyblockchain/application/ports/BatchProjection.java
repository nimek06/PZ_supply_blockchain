package pl.pz.supplyblockchain.application.ports;

public record BatchProjection(
        String batchId,
        String batchNumber,
        int nextStage,
        boolean completed,
        String productType,
        String dppMetadataHash,
        String dppIpfsCid,
        int componentCount,
        int usedInCount,
        boolean recalled,
        String recallReasonHash,
        String recallReasonCid,
        Long recallBlockNumber,
        Long recallBlockTimestamp,
        String recallTxHash,
        long lastIndexedBlock,
        boolean stale) {

    public BatchProjection(
            String batchId,
            String batchNumber,
            int nextStage,
            boolean completed,
            long lastIndexedBlock,
            boolean stale) {
        this(
                batchId,
                batchNumber,
                nextStage,
                completed,
                "EBIKE",
                null,
                null,
                0,
                0,
                false,
                null,
                null,
                null,
                null,
                null,
                lastIndexedBlock,
                stale);
    }
}
