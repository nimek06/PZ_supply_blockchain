package pl.pz.supplyblockchain.application.qa;

import java.util.List;

public record QaCandidatePageView(List<QaCandidateView> items, String nextCursor) {
}
