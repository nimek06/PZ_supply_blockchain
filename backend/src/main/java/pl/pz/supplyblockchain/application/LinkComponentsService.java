package pl.pz.supplyblockchain.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.web3j.crypto.Hash;
import pl.pz.supplyblockchain.application.ports.BatchGenealogyRepository;
import pl.pz.supplyblockchain.application.ports.BatchIdempotency;
import pl.pz.supplyblockchain.application.ports.BatchProjection;
import pl.pz.supplyblockchain.application.ports.BatchProjectionRepository;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.ComponentLink;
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

@Service
public class LinkComponentsService {

    private static final Pattern BYTES32 = Pattern.compile("^0x[0-9a-fA-F]{64}$");
    private static final int MAX_COMPONENTS = 50;

    private final CommandRepository commandRepository;
    private final BatchProjectionRepository projectionRepository;
    private final BatchGenealogyRepository genealogyRepository;
    private final RoleService roleService;
    private final ChainProperties chainProperties;
    private final Clock clock;

    public LinkComponentsService(
            CommandRepository commandRepository,
            BatchProjectionRepository projectionRepository,
            BatchGenealogyRepository genealogyRepository,
            RoleService roleService,
            ChainProperties chainProperties,
            Clock clock) {
        this.commandRepository = commandRepository;
        this.projectionRepository = projectionRepository;
        this.genealogyRepository = genealogyRepository;
        this.roleService = roleService;
        this.chainProperties = chainProperties;
        this.clock = clock;
    }

    public synchronized StageCommand link(
            String ownerAddress,
            String idempotencyKey,
            String pathBatchId,
            List<String> componentBatchIds) {
        validateIdempotencyKey(idempotencyKey);
        roleService.requireOperator(ownerAddress);
        String owner = ownerAddress.toLowerCase(Locale.ROOT);
        String batchId = parseBatchId(pathBatchId);
        List<String> components = normalizeComponents(batchId, componentBatchIds);
        DeploymentId deployment = chainProperties.deploymentId();
        String requestHash = Hash.sha3String(
                "LINK_COMPONENTS|" + batchId + "|" + String.join(",", components));

        Optional<BatchIdempotency> existing =
                commandRepository.findByIdempotency(deployment, owner, idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash);
        }

        BatchProjection parent = projectionRepository
                .findByBatchId(deployment, batchId)
                .orElseThrow(() -> new DomainException(ErrorCode.NOT_FOUND, "batch not found"));
        if (parent.completed()) {
            throw new DomainException(
                    ErrorCode.STAGE_ALREADY_COMPLETED, "completed batch cannot link components");
        }
        Map<String, Set<String>> graph = new HashMap<>();
        for (ComponentLink link : genealogyRepository.findAllComponentLinks(deployment)) {
            graph.computeIfAbsent(link.parentBatchId(), ignored -> new HashSet<>())
                    .add(link.componentBatchId());
        }
        for (ComponentLink link : commandRepository.findActiveComponentLinks(deployment, null)) {
            graph.computeIfAbsent(link.parentBatchId(), ignored -> new HashSet<>())
                    .add(link.componentBatchId());
        }
        for (String component : components) {
            projectionRepository.findByBatchId(deployment, component)
                    .orElseThrow(() -> new DomainException(
                            ErrorCode.NOT_FOUND, "component batch not found: " + component));
            if (genealogyRepository.isComponentLinked(deployment, batchId, component)
                    || graph.getOrDefault(batchId, Set.of()).contains(component)) {
                throw new DomainException(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "component is already linked: " + component);
            }
            if (genealogyRepository.wouldCreateCycle(deployment, batchId, component)
                    || reaches(graph, component, batchId)) {
                throw new DomainException(
                        ErrorCode.SCHEMA_VIOLATION, "component link would create a cycle");
            }
            graph.computeIfAbsent(batchId, ignored -> new HashSet<>()).add(component);
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        StageCommand command = new StageCommand(
                UUID.randomUUID(),
                CommandType.LINK_COMPONENTS,
                owner,
                batchId,
                parent.batchNumber(),
                null,
                null,
                null,
                null,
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
        String payloadJson = "{\"componentBatchIds\":[" + String.join(",", components.stream()
                .map(value -> "\"" + value + "\"")
                .toList()) + "]}";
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
                "a competing component link was accepted; retry the request");
    }

    private static StageCommand replay(BatchIdempotency existing, String requestHash) {
        if (existing.command().type() != CommandType.LINK_COMPONENTS
                || existing.requestHash() == null
                || !requestHash.equalsIgnoreCase(existing.requestHash())) {
            throw new DomainException(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "Idempotency-Key was already used with a different request");
        }
        return existing.command();
    }

    private static boolean reaches(
            Map<String, Set<String>> graph, String from, String target) {
        Deque<String> queue = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        queue.add(from);
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            if (!visited.add(current)) {
                continue;
            }
            if (current.equals(target)) {
                return true;
            }
            for (String next : graph.getOrDefault(current, Set.of())) {
                queue.addLast(next);
            }
        }
        return false;
    }

    private static String parseBatchId(String value) {
        try {
            return new BatchId(value).value();
        } catch (IllegalArgumentException exception) {
            throw new DomainException(
                    ErrorCode.INVALID_REQUEST, "batchId must be a bytes32 hex value");
        }
    }

    private static List<String> normalizeComponents(String parentBatchId, List<String> values) {
        if (values == null || values.isEmpty() || values.size() > MAX_COMPONENTS) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION,
                    "componentBatchIds must contain between 1 and 50 values");
        }
        List<String> normalized = new ArrayList<>(values.size());
        Set<String> seen = new HashSet<>();
        for (String value : values) {
            if (value == null || !BYTES32.matcher(value).matches()) {
                throw new DomainException(
                        ErrorCode.SCHEMA_VIOLATION,
                        "componentBatchIds must be bytes32 hex values");
            }
            String component = value.toLowerCase(Locale.ROOT);
            if (component.equals(parentBatchId)) {
                throw new DomainException(
                        ErrorCode.SCHEMA_VIOLATION, "componentBatchIds must not contain the batch itself");
            }
            if (!seen.add(component)) {
                throw new DomainException(
                        ErrorCode.SCHEMA_VIOLATION, "componentBatchIds must be unique");
            }
            normalized.add(component);
        }
        return List.copyOf(normalized);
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
