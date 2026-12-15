package pl.pz.supplyblockchain.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.web3j.crypto.Hash;
import pl.pz.supplyblockchain.application.commands.CreateBatchCommand;
import pl.pz.supplyblockchain.application.ports.BatchIdempotency;
import pl.pz.supplyblockchain.application.ports.CanonicalReport;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.DocumentCanonicalizer;
import pl.pz.supplyblockchain.application.ports.DuplicateCommandException;
import pl.pz.supplyblockchain.application.ports.NewCreateBatchCommand;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.BatchNumber;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.infrastructure.json.JcsDocumentCanonicalizer;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CreateBatchService {

    /** Pre-DEC-18 rows were stored with this hash; they still replay with an empty body. */
    private static final String EMPTY_REQUEST_HASH = Hash.sha3String("");
    private static final Pattern PRODUCT_TYPE = Pattern.compile("^[A-Z0-9_-]{2,32}$");
    private static final Pattern BYTES32 = Pattern.compile("^0x[0-9a-fA-F]{64}$");
    private static final int MAX_COMPONENTS = 50;

    private final CommandRepository commandRepository;
    private final BatchNumberGenerator batchNumberGenerator;
    private final RoleService roleService;
    private final ChainProperties chainProperties;
    private final DocumentCanonicalizer documentCanonicalizer;
    private final Clock clock;

    public CreateBatchService(
            CommandRepository commandRepository,
            BatchNumberGenerator batchNumberGenerator,
            RoleService roleService,
            ChainProperties chainProperties,
            Clock clock) {
        this(
                commandRepository,
                batchNumberGenerator,
                roleService,
                chainProperties,
                new JcsDocumentCanonicalizer(JsonMapper.builder().build()),
                clock);
    }

    @Autowired
    public CreateBatchService(
            CommandRepository commandRepository,
            BatchNumberGenerator batchNumberGenerator,
            RoleService roleService,
            ChainProperties chainProperties,
            DocumentCanonicalizer documentCanonicalizer,
            Clock clock) {
        this.commandRepository = commandRepository;
        this.batchNumberGenerator = batchNumberGenerator;
        this.roleService = roleService;
        this.chainProperties = chainProperties;
        this.documentCanonicalizer = documentCanonicalizer;
        this.clock = clock;
    }

    public StageCommand create(
            String ownerAddress, String idempotencyKey, String requestFingerprint) {
        return create(ownerAddress, idempotencyKey, new CreateBatchCommand(
                CreateBatchCommand.DEFAULT_PRODUCT_TYPE, null, null, requestFingerprint));
    }

    public StageCommand create(
            String ownerAddress, String idempotencyKey, CreateBatchCommand request) {
        validateIdempotencyKey(idempotencyKey);
        roleService.requireOperator(ownerAddress);
        CreateBatchCommand normalized = normalize(request);
        String owner = ownerAddress.toLowerCase(Locale.ROOT);
        DeploymentId deployment = chainProperties.deploymentId();
        String requestHash = normalized.requestFingerprint() == null
                ? EMPTY_REQUEST_HASH
                : Hash.sha3String(normalized.requestFingerprint());

        Optional<BatchIdempotency> existing = findIdempotency(
                deployment, owner, idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash);
        }

        BatchNumber batchNumber = batchNumberGenerator.next(deployment);
        String batchId = Hash.sha3String(batchNumber.value());
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);

        byte[] dppJcs = null;
        String dppHash = null;
        if (normalized.dppMetadata() != null) {
            CanonicalReport canonical = documentCanonicalizer.canonicalize(normalized.dppMetadata());
            dppJcs = canonical.jcsBytes();
            dppHash = canonical.reportHash().toLowerCase(Locale.ROOT);
        }
        String reportJson = payloadJson(normalized);

        StageCommand command = new StageCommand(
                UUID.randomUUID(),
                CommandType.CREATE_BATCH,
                owner,
                batchId,
                batchNumber.value(),
                null,
                null,
                null,
                dppHash,
                null,
                null,
                null,
                CommandStatus.ACCEPTED,
                null,
                null,
                null,
                null,
                null,
                now,
                now);

        try {
            return commandRepository.saveNewCreateBatch(
                    new NewCreateBatchCommand(
                            deployment, command, idempotencyKey, requestHash, reportJson, dppJcs));
        } catch (DuplicateCommandException conflict) {
            return resolveConcurrentConflict(deployment, owner, idempotencyKey, requestHash);
        }
    }

    private StageCommand resolveConcurrentConflict(
            DeploymentId deployment, String owner, String idempotencyKey, String requestHash) {
        Optional<BatchIdempotency> existing = findIdempotency(
                deployment, owner, idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash);
        }
        throw new DomainException(
                ErrorCode.IDEMPOTENCY_CONFLICT,
                "a competing batch creation was accepted; retry the request");
    }

    private Optional<BatchIdempotency> findIdempotency(
            DeploymentId deployment, String owner, String idempotencyKey) {
        Optional<BatchIdempotency> existing =
                commandRepository.findByIdempotency(deployment, owner, idempotencyKey);
        if (existing.isPresent()) {
            return existing;
        }
        return commandRepository.findCreateBatchByIdempotency(deployment, owner, idempotencyKey);
    }

    private static StageCommand replay(BatchIdempotency existing, String requestHash) {
        if (existing.command().type() != CommandType.CREATE_BATCH
                || existing.requestHash() == null
                || !requestHash.equalsIgnoreCase(existing.requestHash())) {
            throw new DomainException(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "Idempotency-Key was already used with a different request");
        }
        return existing.command();
    }

    private static CreateBatchCommand normalize(CreateBatchCommand request) {
        CreateBatchCommand source = request == null ? CreateBatchCommand.empty() : request;
        String productType = source.productType() == null
                ? CreateBatchCommand.DEFAULT_PRODUCT_TYPE
                : source.productType();
        if (!PRODUCT_TYPE.matcher(productType).matches()) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "productType must match ^[A-Z0-9_-]{2,32}$");
        }
        List<String> components = source.componentBatchIds();
        if (components != null) {
            if (components.isEmpty() || components.size() > MAX_COMPONENTS) {
                throw new DomainException(
                        ErrorCode.SCHEMA_VIOLATION,
                        "componentBatchIds must contain between 1 and 50 values");
            }
            List<String> normalized = new ArrayList<>(components.size());
            Set<String> seen = new HashSet<>();
            for (String component : components) {
                if (component == null || !BYTES32.matcher(component).matches()) {
                    throw new DomainException(
                            ErrorCode.SCHEMA_VIOLATION,
                            "componentBatchIds must be bytes32 hex values");
                }
                String value = component.toLowerCase(Locale.ROOT);
                if (!seen.add(value)) {
                    throw new DomainException(
                            ErrorCode.SCHEMA_VIOLATION, "componentBatchIds must be unique");
                }
                normalized.add(value);
            }
            components = List.copyOf(normalized);
        }
        return new CreateBatchCommand(
                productType, components, source.dppMetadata(), source.requestFingerprint());
    }

    private static String payloadJson(CreateBatchCommand command) {
        StringBuilder json = new StringBuilder("{\"productType\":\"")
                .append(command.productType())
                .append("\",\"componentBatchIds\":[");
        if (command.componentBatchIds() != null) {
            for (int index = 0; index < command.componentBatchIds().size(); index++) {
                if (index > 0) {
                    json.append(',');
                }
                json.append('"').append(command.componentBatchIds().get(index)).append('"');
            }
        }
        return json.append("]}").toString();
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
