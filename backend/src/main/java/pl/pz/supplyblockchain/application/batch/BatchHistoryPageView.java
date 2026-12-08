package pl.pz.supplyblockchain.application.batch;

import java.util.List;

public record BatchHistoryPageView(
        List<HistoryEntryView> items,
        String nextCursor,
        BatchView.ProjectionFreshness projection) {

    public record HistoryEntryView(
            int stageId,
            String stageCode,
            String outcome,
            String reportHash,
            String cid,
            String station,
            String qaOperator,
            String txHash,
            long blockNumber,
            long blockTimestamp,
            long txIndex,
            long logIndex,
            long confirmations,
            boolean confirmed) {
    }
}
