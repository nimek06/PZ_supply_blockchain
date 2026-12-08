package pl.pz.supplyblockchain.infrastructure.persistence;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pl.pz.supplyblockchain.application.ports.QaApprovalRepository;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.QaApproval;
import pl.pz.supplyblockchain.domain.QaApprovalStatus;
import pl.pz.supplyblockchain.domain.StageCommand;

@Repository
public class JpaQaApprovalRepository implements QaApprovalRepository {

    private static final String LOCK_COMMAND_SQL = """
            SELECT id
              FROM commands
             WHERE id = :id
               AND chain_id = :chainId
               AND contract_address = :contractAddress
             FOR UPDATE
            """;

    private static final String EXPIRE_APPROVAL_SQL = """
            UPDATE qa_approvals
               SET status = 'EXPIRED'
             WHERE id = :id
               AND status = 'PENDING'
            """;

    private static final String READY_SQL = """
            UPDATE commands
               SET status = 'READY_TO_SUBMIT',
                   failure_code = NULL,
                   retry_allowed_after = NULL,
                   retry_at = NULL,
                   retry_count = 0,
                   updated_at = :now,
                   version = version + 1
             WHERE id = :id
               AND chain_id = :chainId
               AND contract_address = :contractAddress
               AND status = 'WAITING_FOR_QA'
            """;

    private final QaApprovalJpaRepository repository;
    private final EntityManager entityManager;

    public JpaQaApprovalRepository(QaApprovalJpaRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public QaApproval save(QaApproval approval) {
        return repository.save(QaApprovalEntity.from(approval)).toDomain();
    }

    @Override
    @Transactional
    public StageCommand savePendingAndMarkReady(
            QaApproval approval, DeploymentId deploymentId, long confirmedTimestamp) {
        boolean missing = entityManager.createNativeQuery(LOCK_COMMAND_SQL)
                .setParameter("id", approval.commandId())
                .setParameter("chainId", deploymentId.chainId())
                .setParameter("contractAddress", deploymentId.contractAddress())
                .getResultList()
                .isEmpty();
        StageCommandEntity entity = entityManager.find(StageCommandEntity.class, approval.commandId());
        if (missing || entity == null) {
            throw new DomainException(ErrorCode.NOT_FOUND, "QA candidate not found");
        }

        Optional<QaApproval> existing = repository
                .findFirstByCommandIdAndStatusOrderByCreatedAtDesc(
                        approval.commandId(), QaApprovalStatus.PENDING)
                .map(QaApprovalEntity::toDomain);
        if (existing.filter(value -> sameApproval(value, approval)).isPresent()) {
            return entity.toDomain();
        }
        StageCommand command = entity.toDomain();
        if ((command.status() == CommandStatus.FAILED
                        || command.status() == CommandStatus.WAITING_FOR_QA)
                && confirmedTimestamp > command.deadline()) {
            throw new DomainException(ErrorCode.CANDIDATE_EXPIRED, "QA candidate has expired");
        }
        if (existing.filter(value -> value.approvalDeadline() >= confirmedTimestamp).isPresent()) {
            throw new DomainException(
                    ErrorCode.APPROVAL_CONFLICT, "a different valid approval already exists");
        }
        if (command.status() != CommandStatus.WAITING_FOR_QA) {
            throw new DomainException(
                    ErrorCode.NOT_WAITING_FOR_QA, "command is not waiting for QA approval");
        }

        existing.ifPresent(value -> entityManager.createNativeQuery(EXPIRE_APPROVAL_SQL)
                .setParameter("id", value.id())
                .executeUpdate());
        entityManager.persist(QaApprovalEntity.from(approval));
        int updated = entityManager.createNativeQuery(READY_SQL)
                .setParameter("now", offset(approval.createdAt()))
                .setParameter("id", approval.commandId())
                .setParameter("chainId", deploymentId.chainId())
                .setParameter("contractAddress", deploymentId.contractAddress())
                .executeUpdate();
        if (updated != 1) {
            throw new DomainException(
                    ErrorCode.NOT_WAITING_FOR_QA, "command is not waiting for QA approval");
        }
        entityManager.flush();
        entityManager.refresh(entity);
        return entity.toDomain();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<QaApproval> findActiveByCommandId(UUID commandId) {
        return repository
                .findFirstByCommandIdAndStatusOrderByCreatedAtDesc(commandId, QaApprovalStatus.PENDING)
                .map(QaApprovalEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<QaApproval> findById(UUID id) {
        return repository.findById(id).map(QaApprovalEntity::toDomain);
    }

    private static boolean sameApproval(QaApproval existing, QaApproval requested) {
        return existing.operatorAddress().equalsIgnoreCase(requested.operatorAddress())
                && existing.approvalDeadline() == requested.approvalDeadline()
                && existing.signature().equalsIgnoreCase(requested.signature());
    }

    private static OffsetDateTime offset(java.time.Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
