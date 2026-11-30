package pl.pz.supplyblockchain.application.ports;

public record HistoryCursorPosition(
        long blockNumber,
        long transactionIndex,
        long logIndex,
        String blockHash) {
}
