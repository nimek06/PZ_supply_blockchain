package pl.pz.supplyblockchain.application.ports;

public record RecalledComponentEntry(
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
