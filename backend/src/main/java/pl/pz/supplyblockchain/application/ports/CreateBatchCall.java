package pl.pz.supplyblockchain.application.ports;

import java.util.List;

public record CreateBatchCall(
        String batchNumber,
        String productType,
        List<String> componentBatchIds,
        String dppMetadataHash,
        String dppIpfsCid) {
}
