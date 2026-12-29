package pl.pz.supplyblockchain.application.ports;

public record TransitCheckpointCall(
        String batchId,
        int stageId,
        String reportHash,
        long deadline,
        String ipfsCid,
        String stationSignature) {
}
