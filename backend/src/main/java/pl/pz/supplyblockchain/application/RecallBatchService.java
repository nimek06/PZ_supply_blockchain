package pl.pz.supplyblockchain.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.web3j.crypto.Hash;
import pl.pz.supplyblockchain.application.ports.BatchIdempotency;
import pl.pz.supplyblockchain.application.ports.BatchProjection;
import pl.pz.supplyblockchain.application.ports.BatchProjectionRepository;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.DuplicateCommandException;
import pl.pz.supplyblockchain.application.ports.NewCreateBatchCommand;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.BatchId;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.infrastructure.ipfs.CidValidator;
import tools.jackson.databind.json.JsonMapper;

@Service
public class RecallBatchService {

    private static final Pattern BYTES32 = Pattern.compile("^0x[0-9a-fA-F]{64}$");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CommandRepository commandRepository;
    private final BatchProjectionRepository projectionRepository;
    private final RoleService roleService;
    private final ChainProperties chainProperties;
    private final Clock clock;

    public RecallBatchService(
            CommandRepository commandRepository,
            BatchProjectionRepository projectionRepository,
            RoleService roleService,
            ChainProperties chainProperties,
            Clock clock) {
        this.commandRepository = commandRepository;
        this.projectionRepository = projectionRepository;
        this.roleService = roleService;
        this.chainProperties = chainProperties;
        this.clock = clock;
    }

    public StageCommand recall(
            String ownerAddress,
            String idempotencyKey,
            String pathBatchId,
            String reasonHash,
            String reasonCid) {
        validateIdempotencyKey(idempotencyKey);
        roleService.requireOperatorOrQaInspector(ownerAddress);
        String owner = ownerAddress.toLowerCase(Locale.ROOT);
        String batchId = parseBatchId(pathBatchId);
        String normalizedReasonHash = normalizeReasonHash(reasonHash);
        String normalizedReasonCid = validateReasonCid(reasonCid);
        DeploymentId deployment = chainProperties.deploymentId();
        String requestHash = Hash.sha3String(
                "RECALL_BATCH|" + batchId + "|" + normalizedReasonHash + "|" + normalizedReasonCid);

        Optional<BatchIdempotency> existing =
                commandRepository.findByIdempotency(deployment, owner, idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash);
        }

        BatchProjection projection = projectionRepository
                .findByBatchId(deployment, batchId)
                .orElseThrow(() -> new DomainException(ErrorCode.NOT_FOUND, "batch not found"));
        if (projection.recalled() || commandRepository.hasRecallForBatch(deployment, batchId)) {
            Optional<BatchIdempotency> raced =
                    commandRepository.findByIdempotency(deployment, owner, idempotencyKey);
            if (raced.isPresent()) {
                return replay(raced.get(), requestHash);
            }
            throw new DomainException(
                    ErrorCode.IDEMPOTENCY_CONFLICT, "batch is already recalled");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        StageCommand command = new StageCommand(
                UUID.randomUUID(),
                CommandType.RECALL_BATCH,
                owner,
                batchId,
                projection.batchNumber(),
                null,
                null,
                null,
                normalizedReasonHash,
                null,
                null,
                null,
                CommandStatus.ACCEPTED,
                null,
                normalizedReasonCid,
                null,
                null,
                null,
                now,
                now);
        String payloadJson;
        try {
            payloadJson = JSON.writeValueAsString(java.util.Map.of(
                    "reasonHash", normalizedReasonHash,
                    "reasonCid", normalizedReasonCid));
        } catch (RuntimeException exception) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "recall payload could not be serialized");
        }
        try {
            return commandRepository.saveNewCreateBatch(new NewCreateBatchCommand(
                    deployment, command, idempotencyKey, requestHash, payloadJson, null));
        } catch (DuplicateCommandException conflict) {
            return resolveConcurrentConflict(deployment, owner, idempotencyKey, requestHash);
        }
    }

    private StageCommand resolveConcurrentConflict(
            DeploymentId deployment, String owner, String idempotencyKey, String requestHash) {
        Optional<BatchIdempotency> existing =
                commandRepository.findByIdempotency(deployment, owner, idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash);
        }
        throw new DomainException(
                ErrorCode.IDEMPOTENCY_CONFLICT,
                "a competing recall was accepted; retry the request");
    }

    private static StageCommand replay(BatchIdempotency existing, String requestHash) {
        if (existing.command().type() != CommandType.RECALL_BATCH
                || existing.requestHash() == null
                || !requestHash.equalsIgnoreCase(existing.requestHash())) {
            throw new DomainException(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "Idempotency-Key was already used with a different request");
        }
        return existing.command();
    }

    private static String parseBatchId(String value) {
        try {
            return new BatchId(value).value();
        } catch (IllegalArgumentException exception) {
            throw new DomainException(
                    ErrorCode.INVALID_REQUEST, "batchId must be a bytes32 hex value");
        }
    }

    private static String normalizeReasonHash(String value) {
        if (value == null || !BYTES32.matcher(value).matches()) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "reasonHash must be a bytes32 hex value");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private static String validateReasonCid(String value) {
        if (!CidValidator.isValid(value)) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "reasonCid must be a valid CID");
        }
        return value;
    }

    private static void validateIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new DomainException(ErrorCode.INVALID_REQUEST, "Idempotency-Key header is required");
        }
        if (idempotencyKey.length() < 8 || idempotencyKey.length() > 128) {
            throw new DomainException(
                    ErrorCode.INVALID_REQUEST, "Idempotency-Key must be between 8 and 128 characters");
        }
    }
}
