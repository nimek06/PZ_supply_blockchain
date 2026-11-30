package pl.pz.supplyblockchain.api.dto;

import java.util.List;

public record HistoryPageResponse(
        List<HistoryEntryResponse> items,
        String nextCursor,
        ProjectionFreshnessResponse projection) {
}
