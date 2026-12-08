package pl.pz.supplyblockchain.api.dto;

import java.util.List;

public record BatchComponentPageResponse(
        List<Item> items,
        String nextCursor,
        ProjectionFreshnessResponse projection) {

    public record Item(
            String batchId,
            String batchNumber,
            String productType,
            boolean completed,
            boolean recalled,
            String txHash,
            long blockNumber,
            long blockTimestamp) {
    }
}
