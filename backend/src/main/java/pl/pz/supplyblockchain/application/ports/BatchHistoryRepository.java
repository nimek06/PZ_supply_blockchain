package pl.pz.supplyblockchain.application.ports;

import java.util.List;
import pl.pz.supplyblockchain.domain.DeploymentId;

public interface BatchHistoryRepository {

    boolean existsCanonicalCursor(
            DeploymentId deploymentId, String batchId, HistoryCursorPosition cursor);

    List<StageHistoryEntry> findCanonicalStageEvents(
            DeploymentId deploymentId, String batchId, HistoryCursorPosition after, int limit);
}
