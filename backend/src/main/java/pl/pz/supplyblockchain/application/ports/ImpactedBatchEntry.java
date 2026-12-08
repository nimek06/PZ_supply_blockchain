package pl.pz.supplyblockchain.application.ports;

public record ImpactedBatchEntry(
        int depth,
        String batchId,
        String batchNumber,
        String productType,
        boolean completed,
        boolean recalled,
        Integer lastStageId,
        String lastOutcome,
        String lastCid,
        Long lastBlockTimestamp) {
}
