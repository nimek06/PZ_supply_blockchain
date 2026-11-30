package pl.pz.supplyblockchain.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pl.pz.supplyblockchain.application.ports.QaCandidateRecord;
import pl.pz.supplyblockchain.application.ports.QaCandidateRepository;
import pl.pz.supplyblockchain.application.qa.QaCandidatePageView;
import pl.pz.supplyblockchain.application.qa.QaCandidateView;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class QaCandidateQueryService {

    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 100;
    private static final String CURSOR_VERSION = "v1";
    private static final String APPROVAL_STATE_NONE = "NONE";

    private final QaCandidateRepository candidateRepository;
    private final RoleService roleService;
    private final ChainProperties chainProperties;
    private final ObjectMapper objectMapper;

    public QaCandidateQueryService(
            QaCandidateRepository candidateRepository,
            RoleService roleService,
            ChainProperties chainProperties,
            ObjectMapper objectMapper) {
        this.candidateRepository = candidateRepository;
        this.roleService = roleService;
        this.chainProperties = chainProperties;
        this.objectMapper = objectMapper;
    }

    public QaCandidatePageView list(String requesterAddress, Integer limit, String cursor) {
        roleService.requireQaInspectorOrAdmin(requesterAddress);
        int pageSize = limit == null ? DEFAULT_LIMIT : limit;
        if (pageSize < 1 || pageSize > MAX_LIMIT) {
            throw new DomainException(ErrorCode.INVALID_REQUEST, "limit must be between 1 and 100");
        }
        DeploymentId deploymentId = chainProperties.deploymentId();
        Cursor after = cursor == null || cursor.isBlank() ? null : decodeCursor(cursor, deploymentId);

        List<QaCandidateRecord> rows = candidateRepository.findWaiting(
                deploymentId,
                after == null ? null : after.createdAt(),
                after == null ? null : after.id(),
                pageSize + 1);
        boolean hasMore = rows.size() > pageSize;
        List<QaCandidateRecord> page = hasMore ? rows.subList(0, pageSize) : rows;
        String nextCursor = hasMore
                ? encodeCursor(deploymentId, page.getLast().command())
                : null;
        return new QaCandidatePageView(
                page.stream().map(this::toView).toList(), nextCursor);
    }

    public QaCandidateView get(UUID commandId, String requesterAddress) {
        QaCandidateRecord record = candidateRepository
                .findWaitingById(chainProperties.deploymentId(), commandId)
                .orElseThrow(QaCandidateQueryService::notFound);
        boolean owner = record.command().ownerAddress().equalsIgnoreCase(requesterAddress);
        if (!owner && !roleService.isQaInspectorOrAdmin(requesterAddress)) {
            throw notFound();
        }
        return toView(record);
    }

    private QaCandidateView toView(QaCandidateRecord record) {
        StageCommand command = record.command();
        String batchNumber = record.batchNumber();
        if (batchNumber == null || batchNumber.isBlank()) {
            throw new DomainException(
                    ErrorCode.INTERNAL_ERROR, "batch number is missing for the QA candidate");
        }
        return new QaCandidateView(
                command.id(),
                command.batchId(),
                batchNumber,
                command.stageId(),
                command.stationAddress(),
                command.reportHash(),
                command.cid(),
                report(record.reportJson()),
                command.deadline(),
                command.deadline(),
                new QaCandidateView.Eip712Domain(
                        chainProperties.domainName(),
                        chainProperties.domainVersion(),
                        chainProperties.chainId(),
                        chainProperties.contractAddress()),
                APPROVAL_STATE_NONE);
    }

    private JsonNode report(String reportJson) {
        if (reportJson == null || reportJson.isBlank()) {
            throw new DomainException(
                    ErrorCode.INTERNAL_ERROR, "stored report is missing for the QA candidate");
        }
        try {
            return objectMapper.readTree(reportJson);
        } catch (JacksonException exception) {
            throw new DomainException(
                    ErrorCode.INTERNAL_ERROR, "stored report is not valid JSON");
        }
    }

    private static String encodeCursor(DeploymentId deploymentId, StageCommand command) {
        long micros = command.createdAt().getEpochSecond() * 1_000_000L
                + command.createdAt().getNano() / 1_000;
        String raw = String.join("|",
                CURSOR_VERSION,
                Long.toString(deploymentId.chainId()),
                deploymentId.contractAddress().toLowerCase(Locale.ROOT),
                Long.toString(micros),
                command.id().toString());
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static Cursor decodeCursor(String value, DeploymentId deploymentId) {
        String raw;
        try {
            raw = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException exception) {
            throw invalidCursor();
        }
        String[] parts = raw.split("\\|", -1);
        if (parts.length != 5 || !CURSOR_VERSION.equals(parts[0])) {
            throw invalidCursor();
        }
        try {
            long chainId = Long.parseLong(parts[1]);
            String contractAddress = parts[2].toLowerCase(Locale.ROOT);
            long micros = Long.parseLong(parts[3]);
            UUID id = UUID.fromString(parts[4]);
            if (chainId != deploymentId.chainId()
                    || !contractAddress.equals(deploymentId.contractAddress())) {
                throw invalidCursor();
            }
            return new Cursor(
                    Instant.ofEpochSecond(micros / 1_000_000L, (micros % 1_000_000L) * 1_000L), id);
        } catch (RuntimeException exception) {
            throw invalidCursor();
        }
    }

    private static DomainException invalidCursor() {
        return new DomainException(ErrorCode.INVALID_REQUEST, "cursor is invalid");
    }

    private static DomainException notFound() {
        return new DomainException(ErrorCode.NOT_FOUND, "QA candidate not found");
    }

    private record Cursor(Instant createdAt, UUID id) {
    }
}
