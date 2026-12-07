package pl.pz.supplyblockchain.application.ports;

public record ChainEvent(
        String eventType,
        long blockNumber,
        String blockHash,
        long blockTimestamp,
        long transactionIndex,
        long logIndex,
        String transactionHash,
        String batchId,
        String batchNumber,
        Integer stageId,
        String stationAddress,
        String qaOperator,
        String reportHash,
        String cid,
        String payloadJson) {

    public ChainEvent withBlockTimestamp(long timestamp) {
        return new ChainEvent(
                eventType,
                blockNumber,
                blockHash,
                timestamp,
                transactionIndex,
                logIndex,
                transactionHash,
                batchId,
                batchNumber,
                stageId,
                stationAddress,
                qaOperator,
                reportHash,
                cid,
                payloadJson);
    }
}
