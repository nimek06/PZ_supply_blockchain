package pl.pz.supplyblockchain.infrastructure.persistence;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pl.pz.supplyblockchain.application.ports.LeaseLostException;
import pl.pz.supplyblockchain.application.ports.RetryCounterRepository;

@Repository
public class JpaRetryCounterRepository implements RetryCounterRepository {

    private static final String INCREMENT_SQL = """
            UPDATE commands
               SET retry_count = retry_count + 1,
                   updated_at = :now,
                   version = version + 1
             WHERE id = :id
               AND lease_owner = :owner
               AND lease_until > :now
            """;

    private static final String COUNT_SQL = "SELECT retry_count FROM commands WHERE id = :id";

    private final EntityManager entityManager;

    public JpaRetryCounterRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public int increment(UUID commandId, String leaseOwner, Instant now) {
        if (commandId == null || leaseOwner == null || leaseOwner.isBlank() || now == null) {
            throw new IllegalArgumentException("commandId, leaseOwner and now are required");
        }
        int updated = entityManager.createNativeQuery(INCREMENT_SQL)
                .setParameter("now", offset(now))
                .setParameter("id", commandId)
                .setParameter("owner", leaseOwner)
                .executeUpdate();
        if (updated != 1) {
            throw new LeaseLostException("lease is no longer held");
        }
        Number count = (Number) entityManager.createNativeQuery(COUNT_SQL)
                .setParameter("id", commandId)
                .getSingleResult();
        return count.intValue();
    }

    private static OffsetDateTime offset(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
