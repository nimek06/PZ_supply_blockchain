package pl.pz.supplyblockchain.application.ports;

public record BatchGenealogyEntry(
        String batchId,
        String batchNumber,
        String productType,
        boolean completed,
        boolean recalled,
        String transactionHash,
        long blockNumber,
        String blockHash,
        long blockTimestamp,
        long transactionIndex,
        long logIndex) {
}
