package pl.pz.supplyblockchain.api.dto;

public record HistoryEntryResponse(
        int stageId,
        String stageCode,
        String outcome,
        String reportHash,
        String cid,
        String station,
        String qaOperator,
        String txHash,
        long blockNumber,
        long txIndex,
        long logIndex,
        long confirmations,
        boolean confirmed) {
}
