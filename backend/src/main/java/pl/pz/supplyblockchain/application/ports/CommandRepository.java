package pl.pz.supplyblockchain.application.ports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.StageCommand;

public interface CommandRepository {

    Optional<StageCommand> findById(UUID id);

    Optional<StageCommand> findById(DeploymentId deploymentId, UUID id);

    Optional<StageCommand> findBySignedPayloadDigest(DeploymentId deploymentId, String digest);

    Optional<StageCommand> findLatestStageCommand(DeploymentId deploymentId, String batchId, int stageId);

    StageCommand saveNew(NewStageCommand command);

    StageCommand saveNewCreateBatch(NewCreateBatchCommand command);

    Optional<StageCommand> findCreateBatch(DeploymentId deploymentId, String batchId);

    Optional<StageCommand> findCreateBatchByNumber(DeploymentId deploymentId, String batchNumber);

    Optional<BatchIdempotency> findByIdempotency(
            DeploymentId deploymentId, String ownerAddress, String idempotencyKey);

    Optional<BatchIdempotency> findCreateBatchByIdempotency(
            DeploymentId deploymentId, String ownerAddress, String idempotencyKey);

    List<Integer> findConfirmedAcceptedStageIds(DeploymentId deploymentId, String batchId);

    /** True when the stored STAGE command is a delivery/transit checkpoint (report.delivered=false). */
    default boolean isTransitStage(UUID commandId) {
        return false;
    }

    /** True when a recall command for the batch already exists. */
    default boolean hasRecallForBatch(DeploymentId deploymentId, String batchId) {
        return false;
    }

    /** Active component link commands that are not yet failed. */
    default List<ComponentLink> findActiveComponentLinks(
            DeploymentId deploymentId, UUID excludeCommandId) {
        return List.of();
    }
}
