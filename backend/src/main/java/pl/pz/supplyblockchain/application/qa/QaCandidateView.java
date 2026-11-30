package pl.pz.supplyblockchain.application.qa;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

public record QaCandidateView(
        UUID commandId,
        String batchId,
        String batchNumber,
        Integer stageId,
        String station,
        String reportHash,
        String cid,
        JsonNode report,
        Long deadline,
        Long approvalDeadlineSuggested,
        Eip712Domain domain,
        String approvalState) {

    public record Eip712Domain(
            String name, String version, long chainId, String verifyingContract) {
    }
}
