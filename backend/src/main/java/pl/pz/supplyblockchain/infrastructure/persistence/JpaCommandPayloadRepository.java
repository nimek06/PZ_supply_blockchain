package pl.pz.supplyblockchain.infrastructure.persistence;

import jakarta.persistence.EntityManager;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pl.pz.supplyblockchain.application.ports.CommandPayloadRepository;
import pl.pz.supplyblockchain.application.ports.WorkerCommandPayload;

@Repository
public class JpaCommandPayloadRepository implements CommandPayloadRepository {

    private static final String SAVE_JCS_SQL = """
            UPDATE commands
               SET report_jcs = :reportJcs,
                   updated_at = updated_at,
                   version = version + 1
             WHERE id = :id
            """;

    private final StageCommandJpaRepository repository;
    private final EntityManager entityManager;

    public JpaCommandPayloadRepository(
            StageCommandJpaRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WorkerCommandPayload> findById(UUID commandId) {
        return repository.findById(commandId)
                .map(entity -> new WorkerCommandPayload(
                        entity.toDomain(),
                        entity.reportJcs(),
                        entity.stationSignature(),
                        entity.reportJson()));
    }

    @Override
    @Transactional
    public void saveCanonicalJcs(UUID commandId, byte[] canonicalJcs) {
        if (commandId == null || canonicalJcs == null || canonicalJcs.length == 0) {
            throw new IllegalArgumentException("commandId and canonicalJcs are required");
        }
        int updated = entityManager.createNativeQuery(SAVE_JCS_SQL)
                .setParameter("reportJcs", canonicalJcs)
                .setParameter("id", commandId)
                .executeUpdate();
        if (updated != 1) {
            throw new IllegalStateException("command payload could not be saved: " + commandId);
        }
    }
}
