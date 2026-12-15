package pl.pz.supplyblockchain.infrastructure.persistence;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pl.pz.supplyblockchain.application.ports.BatchIdempotency;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.ComponentLink;
import pl.pz.supplyblockchain.application.ports.DuplicateCommandException;
import pl.pz.supplyblockchain.application.ports.NewCreateBatchCommand;
import pl.pz.supplyblockchain.application.ports.NewStageCommand;
import pl.pz.supplyblockchain.domain.CommandOutcome;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.StageCommand;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class JpaCommandRepository implements CommandRepository {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final StageCommandJpaRepository repository;
    private final EntityManager entityManager;

    public JpaCommandRepository(StageCommandJpaRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StageCommand> findById(UUID id) {
        return repository.findById(id).map(StageCommandEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StageCommand> findById(DeploymentId deploymentId, UUID id) {
        return repository.findByIdAndChainIdAndContractAddress(
                        id, deploymentId.chainId(), deploymentId.contractAddress())
                .map(StageCommandEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StageCommand> findBySignedPayloadDigest(DeploymentId deploymentId, String digest) {
        return repository.findByChainIdAndContractAddressAndSignedPayloadDigest(
                        deploymentId.chainId(), deploymentId.contractAddress(), digest)
                .map(StageCommandEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StageCommand> findLatestStageCommand(
            DeploymentId deploymentId, String batchId, int stageId) {
        return repository.findFirstByChainIdAndContractAddressAndBatchIdAndStageIdAndTypeOrderByCreatedAtDesc(
                        deploymentId.chainId(), deploymentId.contractAddress(), batchId, stageId, CommandType.STAGE)
                .map(StageCommandEntity::toDomain);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public StageCommand saveNew(NewStageCommand command) {
        StageCommandEntity entity = StageCommandEntity.from(command);
        return persist(entity);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public StageCommand saveNewCreateBatch(NewCreateBatchCommand command) {
        StageCommandEntity entity = StageCommandEntity.from(command);
        return persist(entity);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StageCommand> findCreateBatch(DeploymentId deploymentId, String batchId) {
        return repository.findFirstByChainIdAndContractAddressAndTypeAndBatchIdOrderByCreatedAtDesc(
                        deploymentId.chainId(), deploymentId.contractAddress(), CommandType.CREATE_BATCH, batchId)
                .map(StageCommandEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StageCommand> findCreateBatchByNumber(DeploymentId deploymentId, String batchNumber) {
        return repository.findFirstByChainIdAndContractAddressAndTypeAndBatchNumberOrderByCreatedAtDesc(
                        deploymentId.chainId(), deploymentId.contractAddress(), CommandType.CREATE_BATCH, batchNumber)
                .map(StageCommandEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BatchIdempotency> findByIdempotency(
            DeploymentId deploymentId, String ownerAddress, String idempotencyKey) {
        return repository
                .findFirstByChainIdAndContractAddressAndOwnerAddressAndIdempotencyKeyOrderByCreatedAtDesc(
                        deploymentId.chainId(),
                        deploymentId.contractAddress(),
                        ownerAddress,
                        idempotencyKey)
                .map(entity -> new BatchIdempotency(
                        entity.toDomain(), entity.requestHash()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BatchIdempotency> findCreateBatchByIdempotency(
            DeploymentId deploymentId, String ownerAddress, String idempotencyKey) {
        return repository
                .findFirstByChainIdAndContractAddressAndTypeAndOwnerAddressAndIdempotencyKeyOrderByCreatedAtDesc(
                        deploymentId.chainId(),
                        deploymentId.contractAddress(),
                        CommandType.CREATE_BATCH,
                        ownerAddress,
                        idempotencyKey)
                .map(entity -> new BatchIdempotency(
                        entity.toDomain(), entity.requestHash()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Integer> findConfirmedAcceptedStageIds(DeploymentId deploymentId, String batchId) {
        return repository
                .findByChainIdAndContractAddressAndBatchIdAndTypeAndStatusAndOutcome(
                        deploymentId.chainId(),
                        deploymentId.contractAddress(),
                        batchId,
                        CommandType.STAGE,
                        CommandStatus.CONFIRMED,
                        CommandOutcome.ACCEPTED)
                .stream()
                .map(StageCommandEntity::toDomain)
                .map(StageCommand::stageId)
                .toList();
    }

    private StageCommand persist(StageCommandEntity entity) {
        entityManager.persist(entity);
        try {
            entityManager.flush();
        } catch (DataIntegrityViolationException | PersistenceException exception) {
            throw new DuplicateCommandException("command conflicts with an existing row", exception);
        }
        return entity.toDomain();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasRecallForBatch(DeploymentId deploymentId, String batchId) {
        return repository.existsByChainIdAndContractAddressAndTypeAndBatchIdAndStatusNot(
                deploymentId.chainId(),
                deploymentId.contractAddress(),
                CommandType.RECALL_BATCH,
                batchId,
                CommandStatus.FAILED);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isTransitStage(UUID commandId) {
        return repository.findById(commandId)
                .map(StageCommandEntity::reportJson)
                .filter(json -> json != null && !json.isBlank())
                .map(json -> {
                    try {
                        JsonNode delivered = JSON.readTree(json)
                                .path("measurements").path("delivered");
                        return delivered.isBoolean() && !delivered.booleanValue();
                    } catch (RuntimeException exception) {
                        return false;
                    }
                })
                .orElse(false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ComponentLink> findActiveComponentLinks(
            DeploymentId deploymentId, UUID excludeCommandId) {
        List<ComponentLink> links = new ArrayList<>();
        List<StageCommandEntity> entities =
                repository.findByChainIdAndContractAddressAndTypeAndStatusNot(
                        deploymentId.chainId(),
                        deploymentId.contractAddress(),
                        CommandType.LINK_COMPONENTS,
                        CommandStatus.FAILED);
        for (StageCommandEntity entity : entities) {
            if (excludeCommandId != null && excludeCommandId.equals(entity.toDomain().id())) {
                continue;
            }
            String reportJson = entity.reportJson();
            if (reportJson == null || reportJson.isBlank()) {
                continue;
            }
            try {
                JsonNode components = JSON.readTree(reportJson).path("componentBatchIds");
                if (!components.isArray()) {
                    continue;
                }
                String parent = entity.toDomain().batchId().toLowerCase(Locale.ROOT);
                for (JsonNode item : components) {
                    if (item.isString()) {
                        links.add(new ComponentLink(
                                parent, item.asString().toLowerCase(Locale.ROOT)));
                    }
                }
            } catch (RuntimeException exception) {
                // Ignore malformed historical payloads; they cannot be sent by the worker anyway.
            }
        }
        return links;
    }
}
