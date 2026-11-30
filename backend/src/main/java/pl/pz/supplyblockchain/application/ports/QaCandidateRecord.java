package pl.pz.supplyblockchain.application.ports;

import pl.pz.supplyblockchain.domain.StageCommand;

public record QaCandidateRecord(StageCommand command, String batchNumber, String reportJson) {
}
