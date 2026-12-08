package pl.pz.supplyblockchain.infrastructure.blockchain;

import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.web3j.abi.EventEncoder;
import org.web3j.abi.EventValues;
import org.web3j.abi.TypeReference;
import org.web3j.abi.datatypes.Address;
import org.web3j.abi.datatypes.Event;
import org.web3j.abi.datatypes.Type;
import org.web3j.abi.datatypes.Utf8String;
import org.web3j.abi.datatypes.generated.Bytes32;
import org.web3j.abi.datatypes.generated.Uint32;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameter;
import org.web3j.protocol.core.methods.request.EthFilter;
import org.web3j.protocol.core.methods.response.EthBlock;
import org.web3j.protocol.core.methods.response.EthLog;
import org.web3j.protocol.core.methods.response.Log;
import org.web3j.tx.Contract;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.ports.BlockAnchor;
import pl.pz.supplyblockchain.application.ports.ChainEvent;
import pl.pz.supplyblockchain.application.ports.ChainEventStore;
import pl.pz.supplyblockchain.application.ports.IndexerCheckpoint;
import pl.pz.supplyblockchain.config.ChainIndexerProperties;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.DeploymentId;
import tools.jackson.databind.ObjectMapper;

public class ChainEventIndexer {

    private static final Logger LOG = LoggerFactory.getLogger(ChainEventIndexer.class);
    private static final int MAX_REORG_ANCHORS = 64;
    private static final String ZERO_ADDRESS = "0x0000000000000000000000000000000000000000";
    private static final String ZERO_BYTES32 = "0x" + "00".repeat(32);

    private static final Event BATCH_CREATED = new Event(
            "BatchCreated",
            List.of(new TypeReference<Bytes32>(true) {}, new TypeReference<Utf8String>() {}));
    private static final Event BATCH_METADATA_SET = new Event(
            "BatchMetadataSet",
            List.of(
                    new TypeReference<Bytes32>(true) {},
                    new TypeReference<Utf8String>() {},
                    new TypeReference<Bytes32>() {},
                    new TypeReference<Utf8String>() {}));
    private static final Event BATCH_COMPONENT_LINKED = new Event(
            "BatchComponentLinked",
            List.of(new TypeReference<Bytes32>(true) {}, new TypeReference<Bytes32>(true) {}));
    private static final Event STAGE_COMPLETED = new Event(
            "StageCompleted",
            List.of(
                    new TypeReference<Bytes32>(true) {},
                    new TypeReference<Uint32>() {},
                    new TypeReference<Address>(true) {},
                    new TypeReference<Address>() {},
                    new TypeReference<Bytes32>() {},
                    new TypeReference<Utf8String>() {}));
    private static final Event STAGE_REJECTED = new Event(
            "StageRejected",
            List.of(
                    new TypeReference<Bytes32>(true) {},
                    new TypeReference<Uint32>() {},
                    new TypeReference<Address>(true) {},
                    new TypeReference<Bytes32>() {},
                    new TypeReference<Utf8String>() {}));
    private static final Event TRANSIT_CHECKPOINT_RECORDED = new Event(
            "TransitCheckpointRecorded",
            List.of(
                    new TypeReference<Bytes32>(true) {},
                    new TypeReference<Uint32>() {},
                    new TypeReference<Address>(true) {},
                    new TypeReference<Bytes32>() {},
                    new TypeReference<Utf8String>() {}));
    private static final Event BATCH_RECALLED = new Event(
            "BatchRecalled",
            List.of(
                    new TypeReference<Bytes32>(true) {},
                    new TypeReference<Bytes32>() {},
                    new TypeReference<Utf8String>() {}));
    private static final Map<String, Event> EVENTS = Map.of(
            EventEncoder.encode(BATCH_CREATED), BATCH_CREATED,
            EventEncoder.encode(BATCH_METADATA_SET), BATCH_METADATA_SET,
            EventEncoder.encode(BATCH_COMPONENT_LINKED), BATCH_COMPONENT_LINKED,
            EventEncoder.encode(STAGE_COMPLETED), STAGE_COMPLETED,
            EventEncoder.encode(STAGE_REJECTED), STAGE_REJECTED,
            EventEncoder.encode(TRANSIT_CHECKPOINT_RECORDED), TRANSIT_CHECKPOINT_RECORDED,
            EventEncoder.encode(BATCH_RECALLED), BATCH_RECALLED);

    private final Web3j web3j;
    private final ChainProperties chainProperties;
    private final ChainIndexerProperties indexerProperties;
    private final ChainEventStore eventStore;
    private final ObjectMapper objectMapper;
    private final DeploymentId deploymentId;

    public ChainEventIndexer(
            Web3j web3j,
            ChainProperties chainProperties,
            ChainIndexerProperties indexerProperties,
            ChainEventStore eventStore,
            ObjectMapper objectMapper) {
        this.web3j = web3j;
        this.chainProperties = chainProperties;
        this.indexerProperties = indexerProperties;
        this.eventStore = eventStore;
        this.objectMapper = objectMapper;
        if (chainProperties.chainId() != 31337) {
            throw new IllegalArgumentException("the local chain event indexer only supports chainId 31337");
        }
        this.deploymentId = chainProperties.deploymentId();
    }

    @Scheduled(fixedDelayString = "${supplychain.indexer.poll-interval-ms:2000}")
    public void poll() {
        try {
            pollOnce();
        } catch (IOException | RuntimeException exception) {
            LOG.error("chain event indexer poll failed", exception);
        }
    }

    public void pollOnce() throws IOException {
        verifyChain();
        long head = web3j.ethBlockNumber().send().getBlockNumber().longValueExact();
        Optional<IndexerCheckpoint> checkpoint = eventStore.findCheckpoint(deploymentId);
        long nextBlock = checkpoint.map(value -> value.blockNumber() + 1)
                .orElse(indexerProperties.deploymentBlock());
        if (checkpoint.isPresent()) {
            nextBlock = findReorgStart(checkpoint.get());
        }
        if (head < indexerProperties.deploymentBlock()) {
            return;
        }
        verifyContractCode();

        if (nextBlock > head) {
            IndexerCheckpoint current = checkpoint.orElseThrow();
            BlockHeader headBlock = readBlock(head);
            if (head == current.blockNumber() && !headBlock.hash().equalsIgnoreCase(current.blockHash())) {
                throw new IllegalStateException("checkpoint block changed without a common anchor");
            }
            List<BlockAnchor> anchors = readAnchors(head);
            if (!anchors.isEmpty()
                    && !anchors.getLast().blockHash().equalsIgnoreCase(headBlock.hash())) {
                throw new IOException("chain changed while refreshing block anchors");
            }
            eventStore.applyRange(
                    deploymentId, List.of(), head, headBlock.hash(), headBlock.timestamp(), anchors);
            return;
        }

        while (nextBlock <= head) {
            long endBlock = Math.min(head, nextBlock + indexerProperties.blockRange() - 1L);
            scanRange(nextBlock, endBlock);
            nextBlock = endBlock + 1;
        }
    }

    private void verifyChain() throws IOException {
        BigInteger actualChainId = web3j.ethChainId().send().getChainId();
        if (actualChainId.longValueExact() != chainProperties.chainId()) {
            throw new IllegalStateException(
                    "RPC chainId " + actualChainId + " does not match configured chainId "
                            + chainProperties.chainId());
        }
    }

    private void verifyContractCode() throws IOException {
        String code = web3j.ethGetCode(
                        chainProperties.contractAddress(), DefaultBlockParameter.valueOf("latest"))
                .send()
                .getCode();
        if (code == null || "0x".equalsIgnoreCase(code) || "0x0".equalsIgnoreCase(code)) {
            throw new IllegalStateException(
                    "no contract code at configured address " + chainProperties.contractAddress());
        }
    }

    private long findReorgStart(IndexerCheckpoint checkpoint) throws IOException {
        List<BlockAnchor> anchors = eventStore.findRecentAnchors(deploymentId, MAX_REORG_ANCHORS);
        if (anchors.isEmpty()) {
            anchors = List.of(new BlockAnchor(checkpoint.blockNumber(), checkpoint.blockHash()));
        }

        boolean mismatch = false;
        BlockHeader commonBlock = null;
        for (BlockAnchor anchor : anchors) {
            BlockHeader current = readBlockOrNull(anchor.blockNumber());
            if (current != null && current.hash().equalsIgnoreCase(anchor.blockHash())) {
                commonBlock = current;
                break;
            }
            mismatch = true;
        }
        if (!mismatch) {
            return checkpoint.blockNumber() + 1;
        }

        BlockHeader ancestor = commonBlock == null
                ? readBlock(Math.max(0L, indexerProperties.deploymentBlock() - 1))
                : commonBlock;
        if (commonBlock == null) {
            LOG.error(
                    "no common block anchor within {} blocks for deployment {}; rescanning from block {}",
                    indexerProperties.reorgWindowBlocks(),
                    deploymentId,
                    indexerProperties.deploymentBlock());
        } else {
            LOG.warn("chain reorganization detected for {} at block {}", deploymentId, ancestor.number());
        }
        eventStore.rewind(deploymentId, ancestor.number(), ancestor.hash(), ancestor.timestamp());
        return ancestor.number() + 1;
    }

    private void scanRange(long fromBlock, long toBlock) throws IOException {
        BlockHeader beforeLogQueries = readBlock(toBlock);
        List<ChainEvent> events = new ArrayList<>();
        for (Map.Entry<String, Event> entry : EVENTS.entrySet()) {
            EthFilter filter = new EthFilter(
                    DefaultBlockParameter.valueOf(BigInteger.valueOf(fromBlock)),
                    DefaultBlockParameter.valueOf(BigInteger.valueOf(toBlock)),
                    chainProperties.contractAddress());
            filter.addSingleTopic(entry.getKey());
            var response = web3j.ethGetLogs(filter).send();
            if (response.hasError()) {
                throw new IOException("eth_getLogs failed: " + response.getError().getMessage());
            }
            for (EthLog.LogResult<?> result : response.getLogs()) {
                Object raw = result.get();
                if (!(raw instanceof Log log) || log.isRemoved()) {
                    continue;
                }
                if (!chainProperties.contractAddress().equalsIgnoreCase(log.getAddress())) {
                    continue;
                }
                ChainEvent decoded = decode(log);
                if (decoded.blockNumber() < fromBlock || decoded.blockNumber() > toBlock) {
                    throw new IOException("RPC returned a log outside the requested block range");
                }
                BlockHeader logBlock = readBlock(decoded.blockNumber());
                if (!logBlock.hash().equalsIgnoreCase(decoded.blockHash())) {
                    throw new IOException("log block hash no longer matches canonical chain");
                }
                events.add(decoded.withBlockTimestamp(logBlock.timestamp()));
            }
        }
        events.sort(Comparator.comparingLong(ChainEvent::blockNumber)
                .thenComparingLong(ChainEvent::transactionIndex)
                .thenComparingLong(ChainEvent::logIndex));

        BlockHeader endBlock = readBlock(toBlock);
        if (!beforeLogQueries.hash().equalsIgnoreCase(endBlock.hash())) {
            throw new IOException("chain changed while scanning block range");
        }
        List<BlockAnchor> anchors = readAnchors(toBlock);
        if (!anchors.isEmpty()
                && !anchors.getLast().blockHash().equalsIgnoreCase(endBlock.hash())) {
            throw new IOException("chain changed while refreshing block anchors");
        }
        eventStore.applyRange(
                deploymentId, events, toBlock, endBlock.hash(), endBlock.timestamp(), anchors);
    }

    private List<BlockAnchor> readAnchors(long endBlock) throws IOException {
        long first = Math.max(
                indexerProperties.deploymentBlock(),
                endBlock - Math.min(indexerProperties.reorgWindowBlocks(), MAX_REORG_ANCHORS) + 1);
        List<BlockAnchor> anchors = new ArrayList<>();
        for (long block = first; block <= endBlock; block++) {
            anchors.add(new BlockAnchor(block, readBlock(block).hash()));
        }
        return anchors;
    }

    private BlockHeader readBlock(long blockNumber) throws IOException {
        BlockHeader block = readBlockOrNull(blockNumber);
        if (block == null) {
            throw new IOException("RPC returned no block at height " + blockNumber);
        }
        return block;
    }

    private BlockHeader readBlockOrNull(long blockNumber) throws IOException {
        EthBlock response = web3j.ethGetBlockByNumber(
                        DefaultBlockParameter.valueOf(BigInteger.valueOf(blockNumber)), false)
                .send();
        if (response == null) {
            throw new IOException("RPC returned null block response at height " + blockNumber);
        }
        if (response.hasError()) {
            throw new IOException("eth_getBlockByNumber failed: " + response.getError().getMessage());
        }
        EthBlock.Block block = response.getBlock();
        if (block == null || block.getHash() == null || block.getHash().isBlank()) {
            return null;
        }
        BigInteger timestamp = block.getTimestamp();
        if (timestamp == null || timestamp.signum() < 0) {
            throw new IOException("RPC returned invalid timestamp for block " + blockNumber);
        }
        return new BlockHeader(
                blockNumber,
                block.getHash().toLowerCase(Locale.ROOT),
                timestamp.longValueExact());
    }

    ChainEvent decode(Log log) throws IOException {
        return decode(log, 0L);
    }

    ChainEvent decode(Log log, long blockTimestamp) throws IOException {
        Event event = EVENTS.get(log.getTopics().getFirst().toLowerCase(Locale.ROOT));
        if (event == null) {
            throw new IOException("unknown event topic in log " + log.getTransactionHash());
        }
        EventValues values = Contract.staticExtractEventParameters(event, log);
        if (values == null) {
            throw new IOException("could not decode event log " + log.getTransactionHash());
        }
        List<Type> indexed = values.getIndexedValues();
        List<Type> data = values.getNonIndexedValues();
        String eventType = event.getName();
        String batchId = bytes32(indexed.get(0));
        Integer stageId = null;
        String station = null;
        String qaOperator = null;
        String reportHash = null;
        String cid = null;
        String batchNumber = null;
        String productType = null;
        String dppMetadataHash = null;
        String dppIpfsCid = null;
        String componentBatchId = null;
        String recallReasonHash = null;
        String recallReasonCid = null;
        switch (eventType) {
            case "BatchCreated" -> batchNumber = string(data.get(0));
            case "BatchMetadataSet" -> {
                productType = string(data.get(0));
                String rawDppHash = bytes32(data.get(1));
                String rawDppCid = string(data.get(2));
                if (!ZERO_BYTES32.equals(rawDppHash) && !rawDppCid.isBlank()) {
                    dppMetadataHash = rawDppHash;
                    dppIpfsCid = rawDppCid;
                }
            }
            case "BatchComponentLinked" -> componentBatchId = bytes32(indexed.get(1));
            case "BatchRecalled" -> {
                recallReasonHash = bytes32(data.get(0));
                recallReasonCid = string(data.get(1));
            }
            case "StageCompleted" -> {
                stageId = ((Uint32) data.get(0)).getValue().intValueExact();
                station = address(indexed.get(1));
                String decodedQaOperator = address(data.get(1));
                qaOperator = ZERO_ADDRESS.equals(decodedQaOperator) ? null : decodedQaOperator;
                reportHash = bytes32(data.get(2));
                cid = string(data.get(3));
            }
            case "StageRejected", "TransitCheckpointRecorded" -> {
                stageId = ((Uint32) data.get(0)).getValue().intValueExact();
                station = address(indexed.get(1));
                reportHash = bytes32(data.get(1));
                cid = string(data.get(2));
            }
            default -> throw new IOException("unsupported event type: " + eventType);
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("eventType", eventType);
        payload.put("batchId", batchId);
        payload.put("batchNumber", batchNumber);
        payload.put("stageId", stageId);
        payload.put("stationAddress", station);
        payload.put("qaOperator", qaOperator);
        payload.put("reportHash", reportHash);
        payload.put("cid", cid);
        payload.put("productType", productType);
        payload.put("dppMetadataHash", dppMetadataHash);
        payload.put("dppIpfsCid", dppIpfsCid);
        payload.put("componentBatchId", componentBatchId);
        payload.put("recallReasonHash", recallReasonHash);
        payload.put("recallReasonCid", recallReasonCid);
        return new ChainEvent(
                eventType,
                log.getBlockNumber().longValueExact(),
                log.getBlockHash().toLowerCase(Locale.ROOT),
                blockTimestamp,
                log.getTransactionIndex().longValueExact(),
                log.getLogIndex().longValueExact(),
                log.getTransactionHash().toLowerCase(Locale.ROOT),
                batchId,
                batchNumber,
                stageId,
                station,
                qaOperator,
                reportHash,
                cid,
                productType,
                dppMetadataHash,
                dppIpfsCid,
                componentBatchId,
                recallReasonHash,
                recallReasonCid,
                objectMapper.writeValueAsString(payload));
    }

    private static String bytes32(Type value) {
        return Numeric.toHexString((byte[]) value.getValue()).toLowerCase(Locale.ROOT);
    }

    private static String address(Type value) {
        return ((Address) value).getValue().toLowerCase(Locale.ROOT);
    }

    private static String string(Type value) {
        return ((Utf8String) value).getValue();
    }

    private record BlockHeader(long number, String hash, long timestamp) {
    }
}
