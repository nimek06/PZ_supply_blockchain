package pl.pz.supplyblockchain.application.ports;

import java.util.List;
import pl.pz.supplyblockchain.domain.DeploymentId;

public interface BatchGenealogyRepository {

    boolean existsComponentCursor(
            DeploymentId deploymentId, String parentBatchId, HistoryCursorPosition cursor);

    boolean existsUsedInCursor(
            DeploymentId deploymentId, String componentBatchId, HistoryCursorPosition cursor);

    List<BatchGenealogyEntry> findComponents(
            DeploymentId deploymentId,
            String parentBatchId,
            String productTypeFilter,
            HistoryCursorPosition after,
            int limit);

    List<BatchGenealogyEntry> findUsedIn(
            DeploymentId deploymentId,
            String componentBatchId,
            String productTypeFilter,
            HistoryCursorPosition after,
            int limit);

    List<RecalledComponentEntry> findRecalledComponents(DeploymentId deploymentId, String batchId);

    List<ImpactedBatchEntry> findImpactedBatches(DeploymentId deploymentId, String batchId);

    default boolean isComponentLinked(
            DeploymentId deploymentId, String parentBatchId, String componentBatchId) {
        return false;
    }

    default boolean wouldCreateCycle(
            DeploymentId deploymentId, String parentBatchId, String componentBatchId) {
        return false;
    }

    default List<ComponentLink> findAllComponentLinks(DeploymentId deploymentId) {
        return List.of();
    }
}
