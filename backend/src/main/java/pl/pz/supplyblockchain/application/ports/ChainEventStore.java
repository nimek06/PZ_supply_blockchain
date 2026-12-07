package pl.pz.supplyblockchain.application.ports;

import java.util.List;
import java.util.Optional;
import pl.pz.supplyblockchain.domain.DeploymentId;

public interface ChainEventStore {

    Optional<IndexerCheckpoint> findCheckpoint(DeploymentId deploymentId);

    List<BlockAnchor> findRecentAnchors(DeploymentId deploymentId, int limit);

    void rewind(DeploymentId deploymentId, long blockNumber, String blockHash, long blockTimestamp);

    default void rewind(DeploymentId deploymentId, long blockNumber, String blockHash) {
        rewind(deploymentId, blockNumber, blockHash, 0L);
    }

    void applyRange(
            DeploymentId deploymentId,
            List<ChainEvent> events,
            long scannedBlockNumber,
            String scannedBlockHash,
            long scannedBlockTimestamp,
            List<BlockAnchor> anchors);

    default void applyRange(
            DeploymentId deploymentId,
            List<ChainEvent> events,
            long scannedBlockNumber,
            String scannedBlockHash,
            List<BlockAnchor> anchors) {
        long timestamp = events.isEmpty() ? 0L : events.getLast().blockTimestamp();
        applyRange(deploymentId, events, scannedBlockNumber, scannedBlockHash, timestamp, anchors);
    }
}
