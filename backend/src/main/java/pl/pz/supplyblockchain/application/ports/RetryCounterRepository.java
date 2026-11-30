package pl.pz.supplyblockchain.application.ports;

import java.time.Instant;
import java.util.UUID;

/**
 * Durable retry budget for transient failures before a signed attempt exists. The counter is reset
 * by forward lifecycle transitions and is never applied to an unresolved {@code SUBMITTED} command.
 */
public interface RetryCounterRepository {

    int increment(UUID commandId, String leaseOwner, Instant now);
}
