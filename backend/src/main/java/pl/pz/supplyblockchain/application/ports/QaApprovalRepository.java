package pl.pz.supplyblockchain.application.ports;

import java.util.Optional;
import java.util.UUID;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.QaApproval;
import pl.pz.supplyblockchain.domain.StageCommand;

public interface QaApprovalRepository {

    QaApproval save(QaApproval approval);

    StageCommand savePendingAndMarkReady(
            QaApproval approval, DeploymentId deploymentId, long confirmedTimestamp);

    Optional<QaApproval> findActiveByCommandId(UUID commandId);

    Optional<QaApproval> findById(UUID id);
}
