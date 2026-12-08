package pl.pz.supplyblockchain.application;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import pl.pz.supplyblockchain.application.batch.BatchGenealogyPageView;
import pl.pz.supplyblockchain.application.batch.BatchHistoryPageView;
import pl.pz.supplyblockchain.application.batch.BatchImpactView;
import pl.pz.supplyblockchain.application.batch.BatchRecallStatusView;
import pl.pz.supplyblockchain.application.batch.BatchView;
import pl.pz.supplyblockchain.application.ports.BatchGenealogyEntry;
import pl.pz.supplyblockchain.application.ports.BatchGenealogyRepository;
import pl.pz.supplyblockchain.application.ports.BatchHistoryRepository;
import pl.pz.supplyblockchain.application.ports.BatchProjection;
import pl.pz.supplyblockchain.application.ports.BatchProjectionRepository;
import pl.pz.supplyblockchain.application.ports.HistoryCursorPosition;
import pl.pz.supplyblockchain.application.ports.ImpactedBatchEntry;
import pl.pz.supplyblockchain.application.ports.RecalledComponentEntry;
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
    private static final Pattern PRODUCT_TYPE = Pattern.compile("^[A-Z0-9_-]{2,32}$");

    private final BatchProjectionRepository projectionRepository;
    private final BatchHistoryRepository historyRepository;
    private final BatchGenealogyRepository genealogyRepository;
    private final ChainProperties chainProperties;

    @Autowired
    public BatchQueryService(
            BatchProjectionRepository projectionRepository,
            BatchHistoryRepository historyRepository,
            BatchGenealogyRepository genealogyRepository,
            ChainProperties chainProperties) {
        this.projectionRepository = projectionRepository;
        this.historyRepository = historyRepository;
        this.genealogyRepository = genealogyRepository;
        this.chainProperties = chainProperties;
    }

    public BatchQueryService(
            BatchProjectionRepository projectionRepository,
            BatchHistoryRepository historyRepository,
            ChainProperties chainProperties) {
        this(projectionRepository, historyRepository, null, chainProperties);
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
        int pageSize = parseLimit(limit);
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
                ? encodeCursor(
                        deploymentId,
                        normalizedBatchId,
                        page.getLast().blockNumber(),
                        page.getLast().transactionIndex(),
                        page.getLast().logIndex(),
                        page.getLast().blockHash())
                : null;

        List<BatchHistoryPageView.HistoryEntryView> items = page.stream()
                .map(entry -> toHistoryEntry(entry, projection.lastIndexedBlock()))
                .toList();
        return new BatchHistoryPageView(items, nextCursor, toFreshness(projection));
    }

    public BatchGenealogyPageView findComponents(
            String batchId, Integer limit, String cursor, String productType) {
        return findGenealogyPage(batchId, limit, cursor, productType, true);
    }

    public BatchGenealogyPageView findUsedIn(
            String batchId, Integer limit, String cursor, String productType) {
        return findGenealogyPage(batchId, limit, cursor, productType, false);
    }

    public BatchRecallStatusView findRecallStatus(String batchId) {
        String normalizedBatchId = parseBatchId(batchId);
        DeploymentId deploymentId = chainProperties.deploymentId();
        BatchProjection projection = projectionRepository
                .findByBatchId(deploymentId, normalizedBatchId)
                .orElseThrow(BatchQueryService::notFound);
        List<RecalledComponentEntry> recalledComponents = genealogyRepository == null
                ? List.of()
                : genealogyRepository.findRecalledComponents(deploymentId, normalizedBatchId);
        List<BatchRecallStatusView.RecalledComponent> items = recalledComponents.stream()
                .map(entry -> new BatchRecallStatusView.RecalledComponent(
                        entry.depth(),
                        entry.batchId(),
                        entry.batchNumber(),
                        entry.productType(),
                        entry.recallReasonHash(),
                        entry.recallReasonCid(),
                        entry.recallBlockNumber(),
                        entry.recallBlockTimestamp(),
                        entry.recallTxHash()))
                .toList();
        return new BatchRecallStatusView(
                projection.batchId(),
                projection.batchNumber(),
                projection.recalled(),
                !items.isEmpty(),
                projection.recallReasonHash(),
                projection.recallReasonCid(),
                projection.recallBlockNumber(),
                projection.recallBlockTimestamp(),
                projection.recallTxHash(),
                items,
                toFreshness(projection));
    }

    public BatchImpactView findImpact(String batchId) {
        String normalizedBatchId = parseBatchId(batchId);
        DeploymentId deploymentId = chainProperties.deploymentId();
        BatchProjection projection = projectionRepository
                .findByBatchId(deploymentId, normalizedBatchId)
                .orElseThrow(BatchQueryService::notFound);
        List<ImpactedBatchEntry> impacted = genealogyRepository == null
                ? List.of()
                : genealogyRepository.findImpactedBatches(deploymentId, normalizedBatchId);
        List<BatchImpactView.ImpactedBatch> items = impacted.stream()
                .map(entry -> new BatchImpactView.ImpactedBatch(
                        entry.depth(),
                        entry.batchId(),
                        entry.batchNumber(),
                        entry.productType(),
                        entry.completed(),
                        entry.recalled(),
                        entry.lastStageId(),
                        entry.lastStageId() == null ? null : stageCode(entry.lastStageId()),
                        entry.lastOutcome(),
                        entry.lastCid(),
                        entry.lastBlockTimestamp()))
                .toList();
        return new BatchImpactView(
                projection.batchId(),
                projection.batchNumber(),
                projection.productType(),
                projection.recalled(),
                items,
                toFreshness(projection));
    }

    private BatchGenealogyPageView findGenealogyPage(
            String batchId, Integer limit, String cursor, String productType, boolean components) {
        String normalizedBatchId = parseBatchId(batchId);
        int pageSize = parseLimit(limit);
        String normalizedProductType = parseOptionalProductType(productType);
        DeploymentId deploymentId = chainProperties.deploymentId();
        HistoryCursorPosition after = cursor == null || cursor.isBlank()
                ? null
                : decodeCursor(cursor, deploymentId, normalizedBatchId);

        BatchProjection projection = projectionRepository
                .findByBatchId(deploymentId, normalizedBatchId)
                .orElseThrow(BatchQueryService::notFound);

        if (genealogyRepository == null) {
            return new BatchGenealogyPageView(List.of(), null, toFreshness(projection));
        }

        if (after != null) {
            boolean cursorValid = components
                    ? genealogyRepository.existsComponentCursor(deploymentId, normalizedBatchId, after)
                    : genealogyRepository.existsUsedInCursor(deploymentId, normalizedBatchId, after);
            if (!cursorValid) {
                throw new DomainException(
                        ErrorCode.CURSOR_STALE, "cursor is no longer valid after chain reorganization");
            }
        }

        List<BatchGenealogyEntry> rows = components
                ? genealogyRepository.findComponents(
                        deploymentId, normalizedBatchId, normalizedProductType, after, pageSize + 1)
                : genealogyRepository.findUsedIn(
                        deploymentId, normalizedBatchId, normalizedProductType, after, pageSize + 1);
        boolean hasMore = rows.size() > pageSize;
        List<BatchGenealogyEntry> page = hasMore ? rows.subList(0, pageSize) : rows;
        String nextCursor = hasMore
                ? encodeCursor(
                        deploymentId,
                        normalizedBatchId,
                        page.getLast().blockNumber(),
                        page.getLast().transactionIndex(),
                        page.getLast().logIndex(),
                        page.getLast().blockHash())
                : null;

        List<BatchGenealogyPageView.Item> items = page.stream()
                .map(entry -> new BatchGenealogyPageView.Item(
                        entry.batchId(),
                        entry.batchNumber(),
                        entry.productType(),
                        entry.completed(),
                        entry.recalled(),
                        entry.transactionHash(),
                        entry.blockNumber(),
                        entry.blockTimestamp()))
                .toList();
        return new BatchGenealogyPageView(items, nextCursor, toFreshness(projection));
    }

    private static BatchView toView(BatchProjection projection) {
        return new BatchView(
                projection.batchId(),
                projection.batchNumber(),
                projection.completed(),
                projection.completed() ? null : projection.nextStage(),
                projection.productType(),
                projection.dppMetadataHash(),
                projection.dppIpfsCid(),
                projection.componentCount(),
                projection.usedInCount(),
                projection.recalled(),
                projection.recallReasonHash(),
                projection.recallReasonCid(),
                toFreshness(projection));
    }

    private static BatchView.ProjectionFreshness toFreshness(BatchProjection projection) {
        return new BatchView.ProjectionFreshness(
                projection.lastIndexedBlock(),
                REQUIRED_CONFIRMATIONS,
                projection.stale());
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
            case 4 -> "DELIVERY";
            default -> throw new IllegalStateException("unknown stageId: " + stageId);
        };
    }

    private static int parseLimit(Integer limit) {
        int pageSize = limit == null ? DEFAULT_HISTORY_LIMIT : limit;
        if (pageSize < 1 || pageSize > MAX_HISTORY_LIMIT) {
            throw new DomainException(ErrorCode.INVALID_REQUEST, "limit must be between 1 and 100");
        }
        return pageSize;
    }

    private static String parseOptionalProductType(String productType) {
        if (productType == null || productType.isBlank()) {
            return null;
        }
        String normalized = productType.trim().toUpperCase(Locale.ROOT);
        if (!PRODUCT_TYPE.matcher(normalized).matches()) {
            throw new DomainException(
                    ErrorCode.INVALID_REQUEST, "productType must match ^[A-Z0-9_-]{2,32}$");
        }
        return normalized;
    }

    private static String encodeCursor(
            DeploymentId deploymentId,
            String batchId,
            long blockNumber,
            long transactionIndex,
            long logIndex,
            String blockHash) {
        String raw = String.join(
                "|",
                CURSOR_VERSION,
                Long.toString(deploymentId.chainId()),
                deploymentId.contractAddress().toLowerCase(Locale.ROOT),
                batchId,
                Long.toString(blockNumber),
                Long.toString(transactionIndex),
                Long.toString(logIndex),
                blockHash.toLowerCase(Locale.ROOT));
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
