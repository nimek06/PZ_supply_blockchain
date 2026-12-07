package pl.pz.supplyblockchain.application;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import pl.pz.supplyblockchain.application.batch.BatchHistoryPageView;
import pl.pz.supplyblockchain.application.batch.BatchView;
import pl.pz.supplyblockchain.application.ports.BatchHistoryRepository;
import pl.pz.supplyblockchain.application.ports.BatchProjection;
import pl.pz.supplyblockchain.application.ports.BatchProjectionRepository;
import pl.pz.supplyblockchain.application.ports.HistoryCursorPosition;
import pl.pz.supplyblockchain.application.ports.StageHistoryEntry;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.BatchId;
import pl.pz.supplyblockchain.domain.BatchNumber;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;

@Service
public class BatchQueryService {

    private static final long REQUIRED_CONFIRMATIONS = 1L;
    private static final int DEFAULT_HISTORY_LIMIT = 50;
    private static final int MAX_HISTORY_LIMIT = 100;
    private static final int MAX_CURSOR_LENGTH = 512;
    private static final String CURSOR_VERSION = "v1";
    private static final String ZERO_ADDRESS = "0x0000000000000000000000000000000000000000";
    private static final Pattern BYTES32 = Pattern.compile("^0x[0-9a-f]{64}$");

    private final BatchProjectionRepository projectionRepository;
    private final BatchHistoryRepository historyRepository;
    private final ChainProperties chainProperties;

    public BatchQueryService(
            BatchProjectionRepository projectionRepository,
            BatchHistoryRepository historyRepository,
            ChainProperties chainProperties) {
        this.projectionRepository = projectionRepository;
        this.historyRepository = historyRepository;
        this.chainProperties = chainProperties;
    }

    public BatchView findByBatchId(String batchId) {
        String normalized = parseBatchId(batchId);
        BatchProjection projection = projectionRepository
                .findByBatchId(chainProperties.deploymentId(), normalized)
                .orElseThrow(BatchQueryService::notFound);
        return toView(projection);
    }

    public BatchView findByBatchNumber(String batchNumber) {
        String normalized = parseBatchNumber(batchNumber);
        BatchProjection projection = projectionRepository
                .findByBatchNumber(chainProperties.deploymentId(), normalized)
                .orElseThrow(BatchQueryService::notFound);
        return toView(projection);
    }

    public BatchHistoryPageView findHistory(String batchId, Integer limit, String cursor) {
        String normalizedBatchId = parseBatchId(batchId);
        int pageSize = limit == null ? DEFAULT_HISTORY_LIMIT : limit;
        if (pageSize < 1 || pageSize > MAX_HISTORY_LIMIT) {
            throw new DomainException(ErrorCode.INVALID_REQUEST, "limit must be between 1 and 100");
        }
        DeploymentId deploymentId = chainProperties.deploymentId();
        HistoryCursorPosition after = cursor == null || cursor.isBlank()
                ? null
                : decodeCursor(cursor, deploymentId, normalizedBatchId);

        BatchProjection projection = projectionRepository
                .findByBatchId(deploymentId, normalizedBatchId)
                .orElseThrow(BatchQueryService::notFound);

        if (after != null && !historyRepository.existsCanonicalCursor(deploymentId, normalizedBatchId, after)) {
            throw new DomainException(
                    ErrorCode.CURSOR_STALE, "cursor is no longer valid after chain reorganization");
        }

        List<StageHistoryEntry> rows = historyRepository.findCanonicalStageEvents(
                deploymentId, normalizedBatchId, after, pageSize + 1);
        boolean hasMore = rows.size() > pageSize;
        List<StageHistoryEntry> page = hasMore ? rows.subList(0, pageSize) : rows;
        String nextCursor = hasMore
                ? encodeCursor(deploymentId, normalizedBatchId, page.getLast())
                : null;

        List<BatchHistoryPageView.HistoryEntryView> items = page.stream()
                .map(entry -> toHistoryEntry(entry, projection.lastIndexedBlock()))
                .toList();
        return new BatchHistoryPageView(
                items,
                nextCursor,
                new BatchView.ProjectionFreshness(
                        projection.lastIndexedBlock(),
                        REQUIRED_CONFIRMATIONS,
                        projection.stale()));
    }

    private static BatchView toView(BatchProjection projection) {
        return new BatchView(
                projection.batchId(),
                projection.batchNumber(),
                projection.completed(),
                projection.completed() ? null : projection.nextStage(),
                new BatchView.ProjectionFreshness(
                        projection.lastIndexedBlock(),
                        REQUIRED_CONFIRMATIONS,
                        projection.stale()));
    }

    private static BatchHistoryPageView.HistoryEntryView toHistoryEntry(
            StageHistoryEntry entry, long lastIndexedBlock) {
        long confirmations = lastIndexedBlock >= entry.blockNumber()
                ? lastIndexedBlock - entry.blockNumber() + 1L
                : 0L;
        String qaOperator = null;
        if ("COMPLETED".equals(entry.outcome())
                && entry.qaOperator() != null
                && !ZERO_ADDRESS.equalsIgnoreCase(entry.qaOperator())) {
            qaOperator = entry.qaOperator().toLowerCase(Locale.ROOT);
        }
        return new BatchHistoryPageView.HistoryEntryView(
                entry.stageId(),
                stageCode(entry.stageId()),
                entry.outcome(),
                entry.reportHash(),
                entry.cid(),
                entry.stationAddress(),
                qaOperator,
                entry.transactionHash(),
                entry.blockNumber(),
                entry.blockTimestamp(),
                entry.transactionIndex(),
                entry.logIndex(),
                confirmations,
                confirmations >= REQUIRED_CONFIRMATIONS);
    }

    private static String stageCode(int stageId) {
        return switch (stageId) {
            case 0 -> "PREPARATION";
            case 1 -> "ASSEMBLY";
            case 2 -> "QUALITY_CONTROL";
            case 3 -> "PACKAGING";
            default -> throw new IllegalStateException("unknown stageId: " + stageId);
        };
    }

    private static String encodeCursor(
            DeploymentId deploymentId, String batchId, StageHistoryEntry last) {
        String raw = String.join(
                "|",
                CURSOR_VERSION,
                Long.toString(deploymentId.chainId()),
                deploymentId.contractAddress().toLowerCase(Locale.ROOT),
                batchId,
                Long.toString(last.blockNumber()),
                Long.toString(last.transactionIndex()),
                Long.toString(last.logIndex()),
                last.blockHash().toLowerCase(Locale.ROOT));
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static HistoryCursorPosition decodeCursor(
            String value, DeploymentId deploymentId, String expectedBatchId) {
        if (value.length() > MAX_CURSOR_LENGTH) {
            throw invalidCursor();
        }
        String raw;
        try {
            raw = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException exception) {
            throw invalidCursor();
        }
        String[] parts = raw.split("\\|", -1);
        if (parts.length != 8 || !CURSOR_VERSION.equals(parts[0])) {
            throw invalidCursor();
        }
        try {
            long chainId = Long.parseLong(parts[1]);
            String contractAddress = parts[2].toLowerCase(Locale.ROOT);
            String cursorBatchId = parts[3].toLowerCase(Locale.ROOT);
            long blockNumber = Long.parseLong(parts[4]);
            long transactionIndex = Long.parseLong(parts[5]);
            long logIndex = Long.parseLong(parts[6]);
            String blockHash = parts[7].toLowerCase(Locale.ROOT);
            if (chainId != deploymentId.chainId()
                    || !contractAddress.equals(deploymentId.contractAddress())
                    || !cursorBatchId.equals(expectedBatchId)
                    || blockNumber < 0
                    || transactionIndex < 0
                    || logIndex < 0
                    || !BYTES32.matcher(blockHash).matches()) {
                throw invalidCursor();
            }
            return new HistoryCursorPosition(blockNumber, transactionIndex, logIndex, blockHash);
        } catch (RuntimeException exception) {
            throw invalidCursor();
        }
    }

    private static String parseBatchId(String value) {
        try {
            return new BatchId(value).value();
        } catch (IllegalArgumentException exception) {
            throw new DomainException(ErrorCode.INVALID_REQUEST, "batchId must be a bytes32 hex value");
        }
    }

    private static String parseBatchNumber(String value) {
        try {
            return new BatchNumber(value).value();
        } catch (IllegalArgumentException exception) {
            throw new DomainException(ErrorCode.INVALID_REQUEST, "batchNumber must match B-RRRR-NNNN");
        }
    }

    private static DomainException invalidCursor() {
        return new DomainException(ErrorCode.INVALID_REQUEST, "cursor is invalid");
    }

    private static DomainException notFound() {
        return new DomainException(ErrorCode.NOT_FOUND, "batch not found");
    }
}
