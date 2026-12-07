package pl.pz.supplyblockchain.application.ports;

public record StageHistoryEntry(
        int stageId,
        String outcome,
        String reportHash,
        String cid,
        String stationAddress,
        String qaOperator,
        String transactionHash,
        long blockNumber,
        String blockHash,
        long blockTimestamp,
        long transactionIndex,
        long logIndex) {
}
