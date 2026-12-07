package pl.pz.supplyblockchain.application.ports;

import java.time.Instant;

public record IndexerCheckpoint(
        long blockNumber,
        String blockHash,
        long blockTimestamp,
        Instant updatedAt) {

    public IndexerCheckpoint(long blockNumber, String blockHash, Instant updatedAt) {
        this(blockNumber, blockHash, 0L, updatedAt);
    }
}
