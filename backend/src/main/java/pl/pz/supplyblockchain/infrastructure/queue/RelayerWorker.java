package pl.pz.supplyblockchain.infrastructure.queue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.web3j.crypto.Hash;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.ports.BatchGenealogyRepository;
import pl.pz.supplyblockchain.application.ports.BatchState;
import pl.pz.supplyblockchain.application.ports.CanonicalReport;
import pl.pz.supplyblockchain.application.ports.ChainReceipt;
import pl.pz.supplyblockchain.application.ports.ChainUnavailableException;
import pl.pz.supplyblockchain.application.ports.CommandLeaseRepository;
import pl.pz.supplyblockchain.application.ports.CommandLifecycleRepository;
import pl.pz.supplyblockchain.application.ports.CommandPayloadRepository;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.ComponentLink;
import pl.pz.supplyblockchain.application.ports.ConfirmedBlockTimeSource;
import pl.pz.supplyblockchain.application.ports.CreateBatchCall;
import pl.pz.supplyblockchain.application.ports.DocumentCanonicalizer;
import pl.pz.supplyblockchain.application.ports.LeaseLostException;
import pl.pz.supplyblockchain.application.ports.QaApprovalRepository;
import pl.pz.supplyblockchain.application.ports.RelayerChainGateway;
import pl.pz.supplyblockchain.application.ports.RelayerTransactionException;
import pl.pz.supplyblockchain.application.ports.ReportStorage;
import pl.pz.supplyblockchain.application.ports.ReportStorageException;
import pl.pz.supplyblockchain.application.ports.RetryCounterRepository;
import pl.pz.supplyblockchain.application.ports.RoleRegistry;
import pl.pz.supplyblockchain.application.ports.StageCompletionVerifier;
import pl.pz.supplyblockchain.application.ports.StationCertificateRepository;
import pl.pz.supplyblockchain.application.ports.StationCertificateVerifier;
import pl.pz.supplyblockchain.application.ports.StationRegistryException;
import pl.pz.supplyblockchain.application.ports.StoredReport;
import pl.pz.supplyblockchain.application.ports.SubmittedAttempt;
import pl.pz.supplyblockchain.application.ports.SubmittedRecoveryRepository;
import pl.pz.supplyblockchain.application.ports.TransactionAttemptRepository;
import pl.pz.supplyblockchain.application.ports.WorkerCommandPayload;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.config.RelayerWorkerProperties;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.QaApproval;
import pl.pz.supplyblockchain.domain.Role;
import pl.pz.supplyblockchain.domain.SignatureVerification;
import pl.pz.supplyblockchain.domain.StageApprovalMessage;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.domain.StationCertificate;
import pl.pz.supplyblockchain.domain.StationIdentityVerification;
import pl.pz.supplyblockchain.domain.TransactionAttempt;
import pl.pz.supplyblockchain.domain.TransactionReceiptStatus;
import pl.pz.supplyblockchain.infrastructure.blockchain.RelayerTransactionSender;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import pl.pz.supplyblockchain.infrastructure.json.JcsDocumentCanonicalizer;

/**
 * Minimal single-instance relayer worker. Database transactions only cover lease/status/attempt
 * writes; Kubo and RPC calls happen after the transaction returns.
 */
public class RelayerWorker {

    private static final Logger LOG = LoggerFactory.getLogger(RelayerWorker.class);
    private static final int QA_STAGE = 2;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CommandLeaseRepository leaseRepository;
    private final CommandLifecycleRepository lifecycleRepository;
    private final CommandPayloadRepository payloadRepository;
    private final CommandRepository commandRepository;
    private final SubmittedRecoveryRepository recoveryRepository;
    private final TransactionAttemptRepository attemptRepository;
    private final ReportStorage reportStorage;
    private final StationCertificateRepository certificateRepository;
    private final StationCertificateVerifier certificateVerifier;
    private final QaApprovalRepository approvalRepository;
    private final StageCompletionVerifier approvalVerifier;
    private final RoleRegistry roleRegistry;
    private final RelayerChainGateway chainGateway;
    private final ConfirmedBlockTimeSource confirmedBlockTime;
    private final RelayerTransactionSender sender;
    private final RetryCounterRepository retryCounter;
    private final DocumentCanonicalizer documentCanonicalizer;
    private final ChainProperties chainProperties;
    private final BatchGenealogyRepository genealogyRepository;
    private final RelayerWorkerProperties properties;
    private final java.time.Clock clock;

    public RelayerWorker(
            CommandLeaseRepository leaseRepository,
            CommandLifecycleRepository lifecycleRepository,
            CommandPayloadRepository payloadRepository,
            CommandRepository commandRepository,
            SubmittedRecoveryRepository recoveryRepository,
            TransactionAttemptRepository attemptRepository,
            ReportStorage reportStorage,
            StationCertificateRepository certificateRepository,
            StationCertificateVerifier certificateVerifier,
            QaApprovalRepository approvalRepository,
            StageCompletionVerifier approvalVerifier,
            RoleRegistry roleRegistry,
            RelayerChainGateway chainGateway,
            ConfirmedBlockTimeSource confirmedBlockTime,
            RelayerTransactionSender sender,
            RetryCounterRepository retryCounter,
            RelayerWorkerProperties properties,
            java.time.Clock clock) {
        this(
                leaseRepository,
                lifecycleRepository,
                payloadRepository,
                commandRepository,
                recoveryRepository,
                attemptRepository,
                reportStorage,
                certificateRepository,
                certificateVerifier,
                approvalRepository,
                approvalVerifier,
                roleRegistry,
                chainGateway,
                confirmedBlockTime,
                sender,
                retryCounter,
                new JcsDocumentCanonicalizer(JsonMapper.builder().build()),
                properties,
                clock);
    }

    public RelayerWorker(
            CommandLeaseRepository leaseRepository,
            CommandLifecycleRepository lifecycleRepository,
            CommandPayloadRepository payloadRepository,
            CommandRepository commandRepository,
            SubmittedRecoveryRepository recoveryRepository,
            TransactionAttemptRepository attemptRepository,
            ReportStorage reportStorage,
            StationCertificateRepository certificateRepository,
            StationCertificateVerifier certificateVerifier,
            QaApprovalRepository approvalRepository,
            StageCompletionVerifier approvalVerifier,
            RoleRegistry roleRegistry,
            RelayerChainGateway chainGateway,
            ConfirmedBlockTimeSource confirmedBlockTime,
            RelayerTransactionSender sender,
            RetryCounterRepository retryCounter,
            DocumentCanonicalizer documentCanonicalizer,
            RelayerWorkerProperties properties,
            java.time.Clock clock) {
        this(
                leaseRepository,
                lifecycleRepository,
                payloadRepository,
                commandRepository,
                recoveryRepository,
                attemptRepository,
                reportStorage,
                certificateRepository,
                certificateVerifier,
                approvalRepository,
                approvalVerifier,
                roleRegistry,
                chainGateway,
                confirmedBlockTime,
                sender,
                retryCounter,
                documentCanonicalizer,
                null,
                null,
                properties,
                clock);
    }

    public RelayerWorker(
            CommandLeaseRepository leaseRepository,
            CommandLifecycleRepository lifecycleRepository,
            CommandPayloadRepository payloadRepository,
            CommandRepository commandRepository,
            SubmittedRecoveryRepository recoveryRepository,
            TransactionAttemptRepository attemptRepository,
            ReportStorage reportStorage,
            StationCertificateRepository certificateRepository,
            StationCertificateVerifier certificateVerifier,
            QaApprovalRepository approvalRepository,
            StageCompletionVerifier approvalVerifier,
            RoleRegistry roleRegistry,
            RelayerChainGateway chainGateway,
            ConfirmedBlockTimeSource confirmedBlockTime,
            RelayerTransactionSender sender,
            RetryCounterRepository retryCounter,
            DocumentCanonicalizer documentCanonicalizer,
            ChainProperties chainProperties,
            BatchGenealogyRepository genealogyRepository,
            RelayerWorkerProperties properties,
            java.time.Clock clock) {
        this.leaseRepository = leaseRepository;
        this.lifecycleRepository = lifecycleRepository;
        this.payloadRepository = payloadRepository;
        this.commandRepository = commandRepository;
        this.recoveryRepository = recoveryRepository;
        this.attemptRepository = attemptRepository;
        this.reportStorage = reportStorage;
        this.certificateRepository = certificateRepository;
        this.certificateVerifier = certificateVerifier;
        this.approvalRepository = approvalRepository;
        this.approvalVerifier = approvalVerifier;
        this.roleRegistry = roleRegistry;
        this.chainGateway = chainGateway;
        this.confirmedBlockTime = confirmedBlockTime;
        this.sender = sender;
        this.retryCounter = retryCounter;
        this.documentCanonicalizer = documentCanonicalizer;
        this.chainProperties = chainProperties;
        this.genealogyRepository = genealogyRepository;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${supplychain.relayer.worker.poll-interval-ms:2000}")
    public void runOnce() {
        Instant now = clock.instant();
        try {
            recoverOne(now);
        } catch (RuntimeException exception) {
            LOG.error("relayer recovery tick failed", exception);
        }
        try {
            expireQaCandidate(now);
        } catch (RuntimeException exception) {
            LOG.error("relayer QA expiry tick failed", exception);
        }
        try {
            processOne(now);
        } catch (RuntimeException exception) {
            LOG.error("relayer queue tick failed", exception);
        }
    }

    private void recoverOne(Instant now) {
        Optional<SubmittedAttempt> claimed =
                recoveryRepository.claimNext(leaseOwner(), now, leaseDuration());
        if (claimed.isEmpty()) {
            return;
        }
        StageCommand command = claimed.get().command();
        try {
            reconcile(claimed.get(), now);
        } catch (LeaseLostException exception) {
            LOG.warn("lease lost while reconciling command {}", command.id());
        } catch (RuntimeException exception) {
            handleFailure(command.id(), exception, now);
        } finally {
            leaseRepository.release(command.id(), leaseOwner(), now);
        }
    }

    private void expireQaCandidate(Instant now) {
        Optional<StageCommand> claimed =
                leaseRepository.acquireExpiredQaCandidate(leaseOwner(), now, leaseDuration());
        if (claimed.isEmpty()) {
            return;
        }
        StageCommand command = claimed.get();
        try {
            if (command.deadline() != null
                    && confirmedBlockTime.confirmedTimestamp() > command.deadline()) {
                fail(command.id(), "DEADLINE_EXPIRED", now);
            }
        } catch (LeaseLostException exception) {
            LOG.warn("lease lost while expiring QA candidate {}", command.id());
        } catch (RuntimeException exception) {
            handleFailure(command.id(), exception, now);
        } finally {
            leaseRepository.release(command.id(), leaseOwner(), now);
        }
    }

    private void processOne(Instant now) {
        Optional<StageCommand> claimed =
                leaseRepository.acquireNext(leaseOwner(), now, leaseDuration());
        if (claimed.isEmpty()) {
            return;
        }
        StageCommand command = claimed.get();
        try {
            process(command, now);
        } catch (LeaseLostException exception) {
            LOG.warn("lease lost while processing command {}", command.id());
        } catch (RuntimeException exception) {
            handleFailure(command.id(), exception, now);
        } finally {
            leaseRepository.release(command.id(), leaseOwner(), now);
        }
    }

    private void process(StageCommand command, Instant now) {
        switch (command.type()) {
            case CREATE_BATCH -> processCreateBatch(command, now);
            case STAGE -> processStage(command, now);
            case LINK_COMPONENTS -> processLinkComponents(command, now);
            case RECALL_BATCH -> processRecallBatch(command, now);
        }
    }

    private void processCreateBatch(StageCommand command, Instant now) {
        StageCommand current = command;
        WorkerCommandPayload payload = payloadRepository.findById(current.id()).orElse(null);
        CreateBatchPayload creation = parseCreatePayload(payload == null ? null : payload.reportJson());
        byte[] dppJcs = payload == null ? null : payload.reportJcs();
        boolean dppPresent = dppJcs != null && dppJcs.length > 0;
        if (current.reportHash() != null && !current.reportHash().isBlank() && !dppPresent) {
            throw permanent("DPP_DOCUMENT_MISSING", "stored DPP document bytes are missing");
        }
        if (dppPresent) {
            if (current.reportHash() == null || current.reportHash().isBlank()) {
                throw permanent("DPP_HASH_MISSING", "DPP metadata hash is missing");
            }
            if (!current.reportHash().equalsIgnoreCase(sha3(dppJcs))) {
                throw permanent("DPP_HASH_MISMATCH", "stored DPP hash does not match bytes");
            }
        }

        if (current.status() == CommandStatus.ACCEPTED) {
            if (dppPresent && isBlank(current.cid())) {
                current = lifecycleRepository.transition(
                        current.id(), leaseOwner(), CommandStatus.ACCEPTED,
                        CommandStatus.PINNING, null, null, null, null, now);
            } else {
                current = lifecycleRepository.transition(
                        current.id(), leaseOwner(), CommandStatus.ACCEPTED,
                        CommandStatus.READY_TO_SUBMIT, null, null, null, null, now);
            }
        }
        if (current.status() == CommandStatus.PINNING) {
            if (dppPresent && isBlank(current.cid())) {
                StoredReport stored = storeBytes(dppJcs);
                current = lifecycleRepository.transition(
                        current.id(), leaseOwner(), CommandStatus.PINNING,
                        CommandStatus.READY_TO_SUBMIT, stored.cid(), null, null, null, now);
            } else {
                current = lifecycleRepository.transition(
                        current.id(), leaseOwner(), CommandStatus.PINNING,
                        CommandStatus.READY_TO_SUBMIT, null, null, null, null, now);
            }
        }
        if (current.status() != CommandStatus.READY_TO_SUBMIT) {
            return;
        }
        if (current.batchNumber() == null || current.batchNumber().isBlank()) {
            throw permanent("BATCH_NUMBER_MISSING", "batch number is missing");
        }
        if (dppPresent && isBlank(current.cid())) {
            throw permanent("DPP_CID_MISSING", "DPP CID is missing before send");
        }
        preflightCreateBatch(current);
        if (!dppPresent
                && "EBIKE".equals(creation.productType())
                && creation.componentBatchIds().isEmpty()) {
            sender.send(current, null, null, leaseOwner(), now);
            return;
        }
        CreateBatchCall call = new CreateBatchCall(
                current.batchNumber(),
                creation.productType(),
                creation.componentBatchIds(),
                dppPresent ? current.reportHash() : null,
                dppPresent ? current.cid() : null);
        sender.sendCreateBatch(current, call, leaseOwner(), now);
    }

    private void processStage(StageCommand command, Instant now) {
        StageCommand current = command;
        if (current.status() == CommandStatus.ACCEPTED) {
            current = lifecycleRepository.transition(
                    current.id(), leaseOwner(), CommandStatus.ACCEPTED,
                    CommandStatus.PINNING, null, null, null, null, now);
        }

        WorkerCommandPayload payload = payloadRepository.findById(current.id())
                .orElseThrow(() -> new RelayerTransactionException(
                        false, "PAYLOAD_MISSING", "stored report payload is missing", null));
        boolean transit = isTransit(payload.reportJson());

        if (current.status() == CommandStatus.PINNING) {
            CommandStatus target = needsQaApproval(current, transit)
                    ? CommandStatus.WAITING_FOR_QA
                    : CommandStatus.READY_TO_SUBMIT;
            if (current.cid() == null || current.cid().isBlank()) {
                StoredReport stored = store(payload, current);
                current = lifecycleRepository.transition(
                        current.id(), leaseOwner(), CommandStatus.PINNING, target,
                        stored.cid(), null, null, null, now);
            } else {
                current = lifecycleRepository.transition(
                        current.id(), leaseOwner(), CommandStatus.PINNING, target,
                        null, null, null, null, now);
            }
            if (current.status() == CommandStatus.WAITING_FOR_QA) {
                return;
            }
        }

        QaApproval approval = null;
        if (current.status() == CommandStatus.READY_TO_SUBMIT && !transit
                && needsQaApproval(current, false)) {
            approval = approvalRepository.findActiveByCommandId(current.id()).orElse(null);
            if (approval == null) {
                lifecycleRepository.transition(
                        current.id(), leaseOwner(), CommandStatus.READY_TO_SUBMIT,
                        CommandStatus.WAITING_FOR_QA, null, null, null, null, now);
                return;
            }
        }

        if (current.status() == CommandStatus.READY_TO_SUBMIT) {
            preflightStage(current, approval, transit);
            if (payload.stationSignature() == null || payload.stationSignature().isBlank()) {
                throw permanent("STATION_SIGNATURE_MISSING", "station signature is missing");
            }
            if (current.cid() == null || current.cid().isBlank()) {
                throw permanent("CID_MISSING", "report CID is missing before send");
            }
            if (transit) {
                sender.sendTransitCheckpoint(current, payload.stationSignature(), leaseOwner(), now);
            } else {
                sender.send(current, payload.stationSignature(), approval, leaseOwner(), now);
            }
        }
    }

    private void processLinkComponents(StageCommand command, Instant now) {
        StageCommand current = command;
        if (current.status() == CommandStatus.ACCEPTED) {
            current = lifecycleRepository.transition(
                    current.id(), leaseOwner(), CommandStatus.ACCEPTED,
                    CommandStatus.READY_TO_SUBMIT, null, null, null, null, now);
        } else if (current.status() == CommandStatus.PINNING) {
            current = lifecycleRepository.transition(
                    current.id(), leaseOwner(), CommandStatus.PINNING,
                    CommandStatus.READY_TO_SUBMIT, null, null, null, null, now);
        }
        if (current.status() != CommandStatus.READY_TO_SUBMIT) {
            return;
        }
        WorkerCommandPayload payload = payloadRepository.findById(current.id())
                .orElseThrow(() -> new RelayerTransactionException(
                        false, "LINK_PAYLOAD_MISSING", "component link payload is missing", null));
        List<String> components = parseComponentIds(payload.reportJson());
        preflightLink(current, components);
        sender.sendLinkComponents(current, components, leaseOwner(), now);
    }

    private void processRecallBatch(StageCommand command, Instant now) {
        StageCommand current = command;
        if (current.status() == CommandStatus.ACCEPTED) {
            current = lifecycleRepository.transition(
                    current.id(), leaseOwner(), CommandStatus.ACCEPTED,
                    CommandStatus.PINNING, null, null, null, null, now);
        }
        WorkerCommandPayload payload = payloadRepository.findById(current.id()).orElse(null);
        if (current.status() == CommandStatus.PINNING) {
            byte[] storedJcs = payload == null ? null : payload.reportJcs();
            if (storedJcs != null && storedJcs.length > 0) {
                if (current.reportHash() == null
                        || !current.reportHash().equalsIgnoreCase(sha3(storedJcs))) {
                    throw permanent("REASON_HASH_MISMATCH", "stored recall reason hash does not match");
                }
                current = lifecycleRepository.transition(
                        current.id(), leaseOwner(), CommandStatus.PINNING,
                        CommandStatus.READY_TO_SUBMIT, null, null, null, null, now);
            } else {
                byte[] canonical = fetchAndVerifyRecallDocument(current);
                payloadRepository.saveCanonicalJcs(current.id(), canonical);
                current = lifecycleRepository.transition(
                        current.id(), leaseOwner(), CommandStatus.PINNING,
                        CommandStatus.READY_TO_SUBMIT, null, null, null, null, now);
            }
        }
        if (current.status() == CommandStatus.READY_TO_SUBMIT) {
            preflightRecall(current);
            sender.sendRecallBatch(current, leaseOwner(), now);
        }
    }

    private byte[] fetchAndVerifyRecallDocument(StageCommand command) {
        if (isBlank(command.cid()) || isBlank(command.reportHash())) {
            throw permanent("RECALL_DATA_MISSING", "recall reason hash or CID is missing");
        }
        byte[] fetched = fetchBytes(command.cid());
        CanonicalReport canonical;
        try {
            canonical = documentCanonicalizer.canonicalizeStrict(fetched);
        } catch (DomainException exception) {
            throw permanent("REASON_DOCUMENT_INVALID", exception.getMessage());
        }
        if (!command.reportHash().equalsIgnoreCase(canonical.reportHash())) {
            throw permanent("REASON_HASH_MISMATCH", "reason document hash does not match reasonHash");
        }
        storeBytes(canonical.jcsBytes());
        return canonical.jcsBytes();
    }

    private StoredReport store(WorkerCommandPayload payload, StageCommand command) {
        if (payload.reportJcs() == null || payload.reportJcs().length == 0) {
            throw new RelayerTransactionException(
                    false, "REPORT_MISSING", "canonical report bytes are missing", null);
        }
        return storeBytes(payload.reportJcs());
    }

    private StoredReport storeBytes(byte[] canonicalReportJcs) {
        try {
            return reportStorage.store(canonicalReportJcs);
        } catch (ReportStorageException exception) {
            throw storageFailure(exception);
        }
    }

    private byte[] fetchBytes(String cid) {
        try {
            byte[] bytes = reportStorage.fetch(cid);
            if (bytes == null || bytes.length == 0) {
                throw permanent("REASON_DOCUMENT_MISSING", "Kubo returned no reason document");
            }
            return bytes;
        } catch (ReportStorageException exception) {
            throw storageFailure(exception);
        }
    }

    private static RelayerTransactionException storageFailure(ReportStorageException exception) {
        String code = "REPORT_STORAGE_" + exception.reason().name();
        if (exception.reason().retryable()) {
            return new RelayerTransactionException(
                    true, code, "report storage is temporarily unavailable", exception);
        }
        return new RelayerTransactionException(
                false, code, "report storage rejected the report", exception);
    }

    private void preflightCreateBatch(StageCommand command) {
        if (command.batchId() == null || command.batchId().isBlank()) {
            throw permanent("BATCH_ID_MISSING", "batchId is missing");
        }
        BatchState state = chainGateway.getBatch(command.batchId());
        if (state.exists()) {
            throw permanent("BATCH_ALREADY_EXISTS", "batch already exists on-chain");
        }
    }

    private void preflightLink(StageCommand command, List<String> components) {
        if (command.batchId() == null || command.batchId().isBlank()) {
            throw permanent("BATCH_ID_MISSING", "batchId is missing");
        }
        if (components.isEmpty() || components.size() > 50) {
            throw permanent("COMPONENT_LIST_INVALID", "component list must contain 1..50 values");
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String component : components) {
            if (component.equalsIgnoreCase(command.batchId())) {
                throw permanent("COMPONENT_SELF_LINK", "component must differ from the parent batch");
            }
            if (!unique.add(component.toLowerCase(Locale.ROOT))) {
                throw permanent("COMPONENT_DUPLICATE", "component list contains duplicates");
            }
        }
        BatchState parentState = chainGateway.getBatch(command.batchId());
        if (!parentState.exists()) {
            throw permanent("BATCH_NOT_FOUND", "batch does not exist on-chain");
        }
        if (parentState.completed()) {
            throw permanent("BATCH_ALREADY_COMPLETED", "batch is already completed on-chain");
        }
        Map<String, Set<String>> graph = linkGraph(command);
        for (String component : components) {
            if (!chainGateway.getBatch(component).exists()) {
                throw permanent("COMPONENT_NOT_FOUND", "component batch does not exist on-chain");
            }
            if (chainGateway.isComponentLinked(command.batchId(), component)
                    || graph.getOrDefault(command.batchId(), Set.of()).contains(component)) {
                throw permanent("COMPONENT_ALREADY_LINKED", "component is already linked on-chain");
            }
            if (reaches(graph, component, command.batchId())) {
                throw permanent("COMPONENT_CYCLE", "component link would create a cycle");
            }
            graph.computeIfAbsent(command.batchId(), ignored -> new HashSet<>()).add(component);
        }
    }

    private Map<String, Set<String>> linkGraph(StageCommand command) {
        Map<String, Set<String>> graph = new HashMap<>();
        if (chainProperties == null || genealogyRepository == null) {
            return graph;
        }
        DeploymentId deployment = chainProperties.deploymentId();
        for (ComponentLink link : genealogyRepository.findAllComponentLinks(deployment)) {
            graph.computeIfAbsent(link.parentBatchId(), ignored -> new HashSet<>())
                    .add(link.componentBatchId());
        }
        for (ComponentLink link : commandRepository.findActiveComponentLinks(deployment, command.id())) {
            graph.computeIfAbsent(link.parentBatchId(), ignored -> new HashSet<>())
                    .add(link.componentBatchId());
        }
        return graph;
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

    private void preflightStage(StageCommand command, QaApproval approval, boolean transit) {
        if (command.batchId() == null || command.stageId() == null || command.deadline() == null
                || command.stationAddress() == null || command.stationCertificateId() == null
                || command.reportHash() == null) {
            throw permanent("STAGE_DATA_MISSING", "stage command is incomplete");
        }
        if (command.stageId() < 0 || command.stageId() > 4) {
            throw permanent("STAGE_DATA_MISSING", "stageId must be between 0 and 4");
        }
        if (transit && !Boolean.TRUE.equals(command.qaPassed())) {
            throw permanent("TRANSIT_REQUIRES_QA_PASSED", "transit checkpoint requires qaPassed=true");
        }
        BatchState state = chainGateway.getBatch(command.batchId());
        if (!state.exists()) {
            throw permanent("BATCH_NOT_FOUND", "batch does not exist on-chain");
        }
        if (state.completed()) {
            throw permanent("BATCH_ALREADY_COMPLETED", "batch is already completed on-chain");
        }
        if (state.nextStage() != command.stageId()) {
            throw permanent("UNEXPECTED_STAGE", "on-chain nextStage differs from the command");
        }
        long confirmedNow = confirmedBlockTime.confirmedTimestamp();
        if (confirmedNow > command.deadline()) {
            throw permanent("DEADLINE_EXPIRED", "signed deadline has already passed");
        }

        StationCertificate certificate = certificateRepository
                .findById(command.stationCertificateId())
                .orElseThrow(() -> permanent(
                        "CERTIFICATE_INVALID", "station certificate is missing"));
        StationIdentityVerification verification = certificateVerifier.verifyForReport(
                certificate.certificateJson(), command.stationAddress(), command.stageId());
        if (!verification.accepted()) {
            throw permanent(certificateFailureCode(verification.reason()), "station is not active");
        }
        if (!transit && needsQaApproval(command, false)) {
            preflightQaApproval(command, approval, confirmedNow);
        }
    }

    private void preflightRecall(StageCommand command) {
        if (command.batchId() == null || command.batchId().isBlank()
                || command.reportHash() == null || command.reportHash().isBlank()
                || command.cid() == null || command.cid().isBlank()) {
            throw permanent("RECALL_DATA_MISSING", "recall batch, hash or CID is missing");
        }
        BatchState state = chainGateway.getBatch(command.batchId());
        if (!state.exists()) {
            throw permanent("BATCH_NOT_FOUND", "batch does not exist on-chain");
        }
        if (chainGateway.isBatchRecalled(command.batchId())) {
            throw permanent("BATCH_ALREADY_RECALLED", "batch is already recalled on-chain");
        }
    }

    private void preflightQaApproval(StageCommand command, QaApproval approval, long confirmedNow) {
        if (approval == null) {
            throw permanent("APPROVAL_MISSING", "QA approval is missing");
        }
        if (confirmedNow > approval.approvalDeadline()) {
            throw permanent("APPROVAL_EXPIRED", "QA approval has expired");
        }

        SignatureVerification verification;
        try {
            verification = approvalVerifier.verifyApproval(
                    new StageApprovalMessage(
                            command.batchId(),
                            command.stageId(),
                            command.reportHash(),
                            approval.approvalDeadline()),
                    approval.signature());
        } catch (DomainException exception) {
            throw permanent(exception.code().name(), "QA approval signature is invalid");
        }
        String operator = verification.signerAddress();
        if (!operator.equalsIgnoreCase(approval.operatorAddress())) {
            throw permanent(
                    "APPROVAL_OPERATOR_MISMATCH", "approval signer differs from the stored operator");
        }
        if (operator.equalsIgnoreCase(command.stationAddress())) {
            throw permanent(
                    "SAME_STATION_AND_OPERATOR", "approval operator must differ from the station");
        }
        if (!roleRegistry.rolesOf(operator).contains(Role.QA_INSPECTOR_ROLE)) {
            throw permanent("ROLE_MISSING", "QA_INSPECTOR_ROLE is required");
        }
    }

    private void reconcile(SubmittedAttempt claimed, Instant now) {
        StageCommand command = claimed.command();
        TransactionAttempt attempt = claimed.attempt();
        if (attempt.txHash() == null || attempt.txHash().isBlank() || attempt.signedTx() == null) {
            throw permanent("ATTEMPT_INVALID", "submitted attempt has no hash or signed bytes");
        }

        Optional<ChainReceipt> receipt = chainGateway.findReceipt(attempt.txHash());
        if (receipt.isPresent()) {
            TransactionAttempt updated = attempt.withReceipt(
                    receipt.get().blockNumber(), receipt.get().blockHash(), receipt.get().status());
            attemptRepository.update(updated);
            if (receipt.get().status() == TransactionReceiptStatus.REVERTED) {
                throw permanent("RECEIPT_REVERTED", "transaction receipt is REVERTED");
            }
            return;
        }

        String returnedHash = chainGateway.sendRawTransaction(attempt.signedTx());
        if (!attempt.txHash().equalsIgnoreCase(returnedHash)) {
            throw new RelayerTransactionException(
                    true, "TX_HASH_MISMATCH", "resend returned a different transaction hash", null);
        }
        attemptRepository.update(attempt.withBroadcastAt(now));
    }

    private void handleFailure(UUID commandId, RuntimeException exception, Instant now) {
        try {
            if (exception instanceof RelayerTransactionException relayer
                    && !relayer.retryable()) {
                fail(commandId, relayer.failureCode(), now);
            } else if (exception instanceof ChainUnavailableException
                    || exception instanceof StationRegistryException
                    || exception instanceof RelayerTransactionException) {
                retry(commandId, now);
            } else if (exception instanceof DomainException domain
                    && domain.code() == ErrorCode.DEPENDENCY_UNAVAILABLE) {
                retry(commandId, now);
            } else if (exception instanceof DomainException) {
                fail(commandId, "COMMAND_INVALID", now);
            } else {
                LOG.error("unexpected relayer failure for command {}", commandId, exception);
                retry(commandId, now);
            }
        } catch (LeaseLostException leaseLost) {
            LOG.warn("lease lost while handling failure for command {}", commandId);
        }
    }

    private void retry(UUID commandId, Instant now) {
        StageCommand current = current(commandId);
        if (current == null || !retryableStatus(current.status())) {
            return;
        }
        if (countsAgainstRetryBudget(current.status())
                && retryCounter.increment(commandId, leaseOwner(), now) > properties.maxRetries()) {
            fail(commandId, "RETRY_LIMIT_EXCEEDED", now);
            return;
        }
        lifecycleRepository.transition(
                commandId,
                leaseOwner(),
                current.status(),
                current.status(),
                null,
                null,
                null,
                now.plusSeconds(properties.retryBackoffSeconds()),
                now);
    }

    private void fail(UUID commandId, String failureCode, Instant now) {
        StageCommand current = current(commandId);
        if (current == null || current.status() == CommandStatus.CONFIRMED
                || current.status() == CommandStatus.FAILED) {
            return;
        }
        Long retryAllowedAfter = current.type() == CommandType.STAGE ? current.deadline() : null;
        lifecycleRepository.transition(
                commandId,
                leaseOwner(),
                current.status(),
                CommandStatus.FAILED,
                null,
                safeCode(failureCode),
                retryAllowedAfter,
                null,
                now);
    }

    private StageCommand current(UUID commandId) {
        return commandRepository.findById(commandId).orElse(null);
    }

    private static boolean retryableStatus(CommandStatus status) {
        return status == CommandStatus.PINNING
                || status == CommandStatus.WAITING_FOR_QA
                || status == CommandStatus.READY_TO_SUBMIT
                || status == CommandStatus.SUBMITTED;
    }

    private static boolean countsAgainstRetryBudget(CommandStatus status) {
        return status == CommandStatus.PINNING || status == CommandStatus.READY_TO_SUBMIT;
    }

    private static boolean needsQaApproval(StageCommand command, boolean transit) {
        return !transit
                && command.stageId() != null
                && command.stageId() == QA_STAGE
                && Boolean.TRUE.equals(command.qaPassed());
    }

    private static boolean isTransit(String reportJson) {
        if (reportJson == null || reportJson.isBlank()) {
            return false;
        }
        try {
            JsonNode root = JSON.readTree(reportJson);
            JsonNode delivered = root.path("measurements").path("delivered");
            return delivered.isBoolean() && !delivered.booleanValue();
        } catch (RuntimeException exception) {
            throw permanent("REPORT_PAYLOAD_INVALID", "stored report JSON is invalid");
        }
    }

    private static CreateBatchPayload parseCreatePayload(String reportJson) {
        if (reportJson == null || reportJson.isBlank()) {
            return new CreateBatchPayload("EBIKE", List.of());
        }
        try {
            JsonNode root = JSON.readTree(reportJson);
            String productType = root.path("productType").isString()
                    ? root.path("productType").asString()
                    : "EBIKE";
            List<String> components = readStringList(root.get("componentBatchIds"));
            return new CreateBatchPayload(productType, components);
        } catch (RuntimeException exception) {
            throw permanent("CREATE_BATCH_PAYLOAD_INVALID", "stored create batch payload is invalid");
        }
    }

    private static List<String> parseComponentIds(String reportJson) {
        if (reportJson == null || reportJson.isBlank()) {
            throw permanent("LINK_PAYLOAD_MISSING", "component link payload is missing");
        }
        try {
            List<String> values = readStringList(JSON.readTree(reportJson).get("componentBatchIds"));
            if (values.isEmpty()) {
                throw permanent("LINK_PAYLOAD_INVALID", "component list is empty");
            }
            return values;
        } catch (RuntimeException exception) {
            if (exception instanceof RelayerTransactionException relayer) {
                throw relayer;
            }
            throw permanent("LINK_PAYLOAD_INVALID", "stored component link payload is invalid");
        }
    }

    private static List<String> readStringList(JsonNode node) {
        List<String> values = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return values;
        }
        for (JsonNode item : node) {
            if (!item.isString()) {
                throw new IllegalArgumentException("list item is not a string");
            }
            values.add(item.asString());
        }
        return values;
    }

    private static String sha3(byte[] bytes) {
        return Numeric.toHexString(Hash.sha3(bytes)).toLowerCase(Locale.ROOT);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String certificateFailureCode(StationIdentityVerification.Reason reason) {
        return switch (reason) {
            case REVOKED, NOT_REGISTERED -> "STATION_NOT_ACTIVE";
            case REGISTRY_MISMATCH -> "REGISTRY_MISMATCH";
            case STAGE_NOT_ALLOWED -> "STAGE_NOT_ALLOWED";
            case SIGNER_MISMATCH -> "SIGNER_MISMATCH";
            default -> "CERTIFICATE_INVALID";
        };
    }

    private static RelayerTransactionException permanent(String code, String message) {
        return new RelayerTransactionException(false, code, message, null);
    }

    private static String safeCode(String value) {
        if (value == null || value.isBlank()) {
            return "RELAYER_FAILED";
        }
        String normalized = value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        return normalized.length() <= 64 ? normalized : normalized.substring(0, 64);
    }

    private String leaseOwner() {
        return properties.effectiveLeaseOwner();
    }

    private Duration leaseDuration() {
        return Duration.ofSeconds(properties.leaseSeconds());
    }

    private record CreateBatchPayload(String productType, List<String> componentBatchIds) {
    }
}
