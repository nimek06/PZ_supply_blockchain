package pl.pz.supplyblockchain.application.ports;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.StageCommand;

/**
 * Read-only view of stage-2 candidates waiting for QA approval. Implementations return only
 * candidates whose batch number can be resolved, because the API contract requires it.
 */
public interface QaCandidateRepository {

    List<QaCandidateRecord> findWaiting(
            DeploymentId deploymentId, Instant afterCreatedAt, UUID afterId, int limit);

    Optional<QaCandidateRecord> findWaitingById(DeploymentId deploymentId, UUID commandId);
}
