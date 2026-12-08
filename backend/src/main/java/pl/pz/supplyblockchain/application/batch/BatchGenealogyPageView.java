package pl.pz.supplyblockchain.application.batch;

import java.util.List;

public record BatchGenealogyPageView(
        List<Item> items,
        String nextCursor,
        BatchView.ProjectionFreshness projection) {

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
