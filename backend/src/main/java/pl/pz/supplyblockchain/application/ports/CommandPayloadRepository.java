package pl.pz.supplyblockchain.application.ports;

import java.util.Optional;
import java.util.UUID;

/** Reads and persists the stored canonical payload of a command for the worker. */
public interface CommandPayloadRepository {

    Optional<WorkerCommandPayload> findById(UUID commandId);

    default void saveCanonicalJcs(UUID commandId, byte[] canonicalJcs) {
        throw new UnsupportedOperationException("saving canonical payload bytes is not supported");
    }
}
