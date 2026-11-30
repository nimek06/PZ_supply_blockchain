package pl.pz.supplyblockchain.api.dto;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

public record QaCandidateResponse(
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
        Eip712DomainResponse domain,
        String approvalState) {
}
