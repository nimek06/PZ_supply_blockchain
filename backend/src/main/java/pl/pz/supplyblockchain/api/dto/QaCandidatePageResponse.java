package pl.pz.supplyblockchain.api.dto;

import java.util.List;

public record QaCandidatePageResponse(List<QaCandidateResponse> items, String nextCursor) {
}
