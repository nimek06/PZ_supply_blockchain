package pl.pz.supplyblockchain.infrastructure.blockchain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.web3j.abi.EventEncoder;
import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.TypeReference;
import org.web3j.abi.datatypes.Address;
import org.web3j.abi.datatypes.Event;
import org.web3j.abi.datatypes.Type;
import org.web3j.abi.datatypes.Utf8String;
import org.web3j.abi.datatypes.generated.Bytes32;
import org.web3j.abi.datatypes.generated.Uint32;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameter;
import org.web3j.protocol.core.DefaultBlockParameterNumber;
import org.web3j.protocol.core.Request;
import org.web3j.protocol.core.methods.request.EthFilter;
import org.web3j.protocol.core.methods.response.EthBlock;
import org.web3j.protocol.core.methods.response.EthBlockNumber;
import org.web3j.protocol.core.methods.response.EthChainId;
import org.web3j.protocol.core.methods.response.EthGetCode;
import org.web3j.protocol.core.methods.response.EthLog;
import org.web3j.protocol.core.methods.response.Log;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.ports.BlockAnchor;
import pl.pz.supplyblockchain.application.ports.ChainEvent;
import pl.pz.supplyblockchain.application.ports.ChainEventStore;
import pl.pz.supplyblockchain.application.ports.IndexerCheckpoint;
import pl.pz.supplyblockchain.config.ChainIndexerProperties;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.infrastructure.persistence.JdbcChainEventStore;
import tools.jackson.databind.ObjectMapper;

class ChainEventIndexerTest {

    private static final String CONTRACT = "0x5fbdb2315678afecb367f032d93f642f64180aa3";
    private static final DeploymentId DEPLOYMENT = new DeploymentId(31337, CONTRACT);
    private static final String BATCH_ID =
            "0xbd23cd342e8d6764ba34c70b9da72967ec708e76f1acf807f196c4557b5e635b";
    private static final String REPORT_HASH = "0x" + "44".repeat(32);
    private static final String STATION = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final String QA = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";

    private static final Event BATCH_CREATED = new Event(
            "BatchCreated",
            List.of(new TypeReference<Bytes32>(true) {}, new TypeReference<Utf8String>() {}));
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

    private final ChainEventIndexer indexer = new ChainEventIndexer(
            mock(Web3j.class),
            new ChainProperties(31337, CONTRACT, "SupplyChain", "1", 3600),
            new ChainIndexerProperties(false, 1, 2000, 10000, 64, 10),
            mock(JdbcChainEventStore.class),
            new ObjectMapper());

    @Test
    void decodesBatchCreatedFields() throws Exception {
        Log log = log(
                BATCH_CREATED,
                1,
                "0x" + "11".repeat(32),
                0,
                0,
                List.of(bytes32(BATCH_ID)),
                List.of(new Utf8String("B-2026-0001")));

        var event = indexer.decode(log, 1_800_000_010L);

        assertThat(event.eventType()).isEqualTo("BatchCreated");
        assertThat(event.batchId()).isEqualTo(BATCH_ID);
        assertThat(event.batchNumber()).isEqualTo("B-2026-0001");
        assertThat(event.blockTimestamp()).isEqualTo(1_800_000_010L);
    }

    @Test
    void decodesStageCompletedAndStageRejectedFields() throws Exception {
        Log completed = log(
                STAGE_COMPLETED,
                2,
                "0x" + "12".repeat(32),
                0,
                0,
                List.of(bytes32(BATCH_ID), new Address(STATION)),
                List.of(new Uint32(2), new Address(QA), bytes32(REPORT_HASH), new Utf8String("bafy-stage")));
        Log rejected = log(
                STAGE_REJECTED,
                3,
                "0x" + "13".repeat(32),
                0,
                1,
                List.of(bytes32(BATCH_ID), new Address(STATION)),
                List.of(new Uint32(1), bytes32(REPORT_HASH), new Utf8String("bafy-rejected")));

        var completedEvent = indexer.decode(completed, 1_800_000_200L);
        var rejectedEvent = indexer.decode(rejected, 1_800_000_300L);

        assertThat(completedEvent.stageId()).isEqualTo(2);
        assertThat(completedEvent.stationAddress()).isEqualTo(STATION);
        assertThat(completedEvent.qaOperator()).isEqualTo(QA);
        assertThat(completedEvent.reportHash()).isEqualTo(REPORT_HASH);
        assertThat(completedEvent.cid()).isEqualTo("bafy-stage");
        assertThat(completedEvent.blockTimestamp()).isEqualTo(1_800_000_200L);
        assertThat(rejectedEvent.eventType()).isEqualTo("StageRejected");
        assertThat(rejectedEvent.stageId()).isEqualTo(1);
        assertThat(rejectedEvent.cid()).isEqualTo("bafy-rejected");
        assertThat(rejectedEvent.blockTimestamp()).isEqualTo(1_800_000_300L);
    }

    @Test
    void decodesZeroQaOperatorOnStageCompletedAsNull() throws Exception {
        Log completed = log(
                STAGE_COMPLETED,
                1,
                "0x" + "11".repeat(32),
                0,
                0,
                List.of(bytes32(BATCH_ID), new Address(STATION)),
                List.of(
                        new Uint32(0),
                        new Address("0x0000000000000000000000000000000000000000"),
                        bytes32(REPORT_HASH),
                        new Utf8String("bafy-stage-0")));

        var event = indexer.decode(completed);

        assertThat(event.eventType()).isEqualTo("StageCompleted");
        assertThat(event.stageId()).isZero();
        assertThat(event.qaOperator()).isNull();
    }

    @Test
    void decodesDec18MetadataComponentTransitAndRecallEvents() throws Exception {
        String compId = "0x" + "77".repeat(32);
        String dppHash = "0x" + "88".repeat(32);
        String recallHash = "0x" + "99".repeat(32);

        Log metaLog = log(
                BATCH_METADATA_SET,
                5,
                "0x" + "51".repeat(32),
                0,
                0,
                List.of(bytes32(BATCH_ID)),
                List.of(new Utf8String("BATTERY"), bytes32(dppHash), new Utf8String("bafy-dpp-lmt")));
        Log compLog = log(
                BATCH_COMPONENT_LINKED,
                5,
                "0x" + "51".repeat(32),
                0,
                1,
                List.of(bytes32(BATCH_ID), bytes32(compId)),
                List.of());
        Log transitLog = log(
                TRANSIT_CHECKPOINT_RECORDED,
                6,
                "0x" + "52".repeat(32),
                0,
                0,
                List.of(bytes32(BATCH_ID), new Address(STATION)),
                List.of(new Uint32(4), bytes32(REPORT_HASH), new Utf8String("bafy-rotterdam")));
        Log recallLog = log(
                BATCH_RECALLED,
                7,
                "0x" + "53".repeat(32),
                0,
                0,
                List.of(bytes32(BATCH_ID)),
                List.of(bytes32(recallHash), new Utf8String("bafy-recall-reason")));

        var metaEvent = indexer.decode(metaLog, 1_800_000_500L);
        var compEvent = indexer.decode(compLog, 1_800_000_500L);
        var transitEvent = indexer.decode(transitLog, 1_800_000_600L);
        var recallEvent = indexer.decode(recallLog, 1_800_000_700L);

        assertThat(metaEvent.eventType()).isEqualTo("BatchMetadataSet");
        assertThat(metaEvent.productType()).isEqualTo("BATTERY");
        assertThat(metaEvent.dppMetadataHash()).isEqualTo(dppHash);
        assertThat(metaEvent.dppIpfsCid()).isEqualTo("bafy-dpp-lmt");

        assertThat(compEvent.eventType()).isEqualTo("BatchComponentLinked");
        assertThat(compEvent.componentBatchId()).isEqualTo(compId);

        assertThat(transitEvent.eventType()).isEqualTo("TransitCheckpointRecorded");
        assertThat(transitEvent.stageId()).isEqualTo(4);
        assertThat(transitEvent.stationAddress()).isEqualTo(STATION);
        assertThat(transitEvent.reportHash()).isEqualTo(REPORT_HASH);
        assertThat(transitEvent.cid()).isEqualTo("bafy-rotterdam");

        assertThat(recallEvent.eventType()).isEqualTo("BatchRecalled");
        assertThat(recallEvent.recallReasonHash()).isEqualTo(recallHash);
        assertThat(recallEvent.recallReasonCid()).isEqualTo("bafy-recall-reason");
    }

    @Test
    void pollOnceAttachesCanonicalBlockTimestampsAndSortsByBlockTxAndLog() throws Exception {
        Web3j web3j = mock(Web3j.class);
        ChainEventStore store = mock(ChainEventStore.class);
        ChainEventIndexer liveIndexer = new ChainEventIndexer(
                web3j,
                new ChainProperties(31337, CONTRACT, "SupplyChain", "1", 3600),
                new ChainIndexerProperties(true, 1, 2000, 10000, 64, 10),
                store,
                new ObjectMapper());

        String hash1 = "0x" + "a1".repeat(32);
        String hash2 = "0x" + "a2".repeat(32);
        stubChainAndHead(web3j, 2L);
        when(store.findCheckpoint(DEPLOYMENT)).thenReturn(Optional.empty());
        stubBlock(web3j, 1L, hash1, 1_800_000_100L);
        stubBlock(web3j, 2L, hash2, 1_800_000_142L);

        Log createdLog = log(
                BATCH_CREATED,
                1L,
                hash1,
                0L,
                0L,
                List.of(bytes32(BATCH_ID)),
                List.of(new Utf8String("B-2026-0001")));
        Log rejectedLog = log(
                STAGE_REJECTED,
                2L,
                hash2,
                0L,
                1L,
                List.of(bytes32(BATCH_ID), new Address(STATION)),
                List.of(new Uint32(0), bytes32(REPORT_HASH), new Utf8String("bafy-rej")));
        Log completedLog = log(
                STAGE_COMPLETED,
                2L,
                hash2,
                1L,
                0L,
                List.of(bytes32(BATCH_ID), new Address(STATION)),
                List.of(
                        new Uint32(0),
                        new Address("0x0000000000000000000000000000000000000000"),
                        bytes32(REPORT_HASH),
                        new Utf8String("bafy-ok")));
        stubLogsByTopic(web3j, List.of(createdLog), List.of(completedLog), List.of(rejectedLog));

        liveIndexer.pollOnce();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ChainEvent>> eventsCaptor = ArgumentCaptor.forClass(List.class);
        verify(store).applyRange(
                eq(DEPLOYMENT),
                eventsCaptor.capture(),
                eq(2L),
                eq(hash2),
                eq(1_800_000_142L),
                any());

        List<ChainEvent> captured = eventsCaptor.getValue();
        assertThat(captured).extracting(ChainEvent::eventType)
                .containsExactly("BatchCreated", "StageRejected", "StageCompleted");
        assertThat(captured).extracting(ChainEvent::blockTimestamp)
                .containsExactly(1_800_000_100L, 1_800_000_142L, 1_800_000_142L);
    }

    @Test
    void pollOnceRewindsToCommonAnchorWithAncestorTimestampAndSkipsRevertedBlocksWithoutLogs()
            throws Exception {
        Web3j web3j = mock(Web3j.class);
        ChainEventStore store = mock(ChainEventStore.class);
        ChainEventIndexer liveIndexer = new ChainEventIndexer(
                web3j,
                new ChainProperties(31337, CONTRACT, "SupplyChain", "1", 3600),
                new ChainIndexerProperties(true, 1, 2000, 10000, 64, 10),
                store,
                new ObjectMapper());

        String hash1 = "0x" + "b1".repeat(32);
        String oldHash2 = "0x" + "b2".repeat(32);
        String newHash2 = "0x" + "c2".repeat(32);
        stubChainAndHead(web3j, 2L);
        when(store.findCheckpoint(DEPLOYMENT)).thenReturn(
                Optional.of(new IndexerCheckpoint(2L, oldHash2, 1_800_000_200L, Instant.EPOCH)));
        when(store.findRecentAnchors(DEPLOYMENT, 64)).thenReturn(
                List.of(new BlockAnchor(2L, oldHash2), new BlockAnchor(1L, hash1)));
        stubBlock(web3j, 1L, hash1, 1_800_000_100L);
        // Block 2 on the new branch contains only a reverted (expired deadline) tx -> zero logs.
        stubBlock(web3j, 2L, newHash2, 1_800_000_999L);
        stubLogsByTopic(web3j, List.of(), List.of(), List.of());

        liveIndexer.pollOnce();

        verify(store).rewind(DEPLOYMENT, 1L, hash1, 1_800_000_100L);
        verify(store).applyRange(
                eq(DEPLOYMENT),
                eq(List.of()),
                eq(2L),
                eq(newHash2),
                eq(1_800_000_999L),
                any());
    }

    @Test
    void pollOnceRescansFromDeploymentBlockWhenNoCommonAnchorExists() throws Exception {
        Web3j web3j = mock(Web3j.class);
        ChainEventStore store = mock(ChainEventStore.class);
        // deploymentBlock = 5, reorgWindowBlocks = 2 -> only anchors for blocks 7 and 8 exist.
        ChainEventIndexer liveIndexer = new ChainEventIndexer(
                web3j,
                new ChainProperties(31337, CONTRACT, "SupplyChain", "1", 3600),
                new ChainIndexerProperties(true, 5, 2000, 10000, 2, 10),
                store,
                new ObjectMapper());

        String ancestorHash4 = "0x" + "04".repeat(32);
        String oldHash7 = "0x" + "77".repeat(32);
        String oldHash8 = "0x" + "88".repeat(32);
        String newHash5 = "0x" + "55".repeat(32);
        String newHash6 = "0x" + "66".repeat(32);
        String newHash7 = "0x" + "97".repeat(32);
        String newHash8 = "0x" + "98".repeat(32);

        stubChainAndHead(web3j, 8L);
        when(store.findCheckpoint(DEPLOYMENT)).thenReturn(
                Optional.of(new IndexerCheckpoint(8L, oldHash8, 1_800_000_800L, Instant.EPOCH)));
        when(store.findRecentAnchors(DEPLOYMENT, 64)).thenReturn(
                List.of(new BlockAnchor(8L, oldHash8), new BlockAnchor(7L, oldHash7)));
        stubBlock(web3j, 4L, ancestorHash4, 1_800_000_400L);
        stubBlock(web3j, 5L, newHash5, 1_800_000_500L);
        stubBlock(web3j, 6L, newHash6, 1_800_000_600L);
        stubBlock(web3j, 7L, newHash7, 1_800_000_700L);
        stubBlock(web3j, 8L, newHash8, 1_800_000_850L);

        Log recreatedBatch = log(
                BATCH_CREATED,
                5L,
                newHash5,
                0L,
                0L,
                List.of(bytes32(BATCH_ID)),
                List.of(new Utf8String("B-2026-0001")));
        stubLogsByTopic(web3j, List.of(recreatedBatch), List.of(), List.of());

        liveIndexer.pollOnce();

        // Deep reorg beyond anchor window rewinds to deploymentBlock - 1 (block 4) and rescans 5..8!
        verify(store).rewind(DEPLOYMENT, 4L, ancestorHash4, 1_800_000_400L);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ChainEvent>> eventsCaptor = ArgumentCaptor.forClass(List.class);
        verify(store).applyRange(
                eq(DEPLOYMENT),
                eventsCaptor.capture(),
                eq(8L),
                eq(newHash8),
                eq(1_800_000_850L),
                any());
        assertThat(eventsCaptor.getValue())
                .extracting(ChainEvent::eventType, ChainEvent::blockNumber)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("BatchCreated", 5L));
    }

    @Test
    void rejectsUnknownEventTopics() {
        Log log = log(null, 1, "0x" + "11".repeat(32), 0, 0, List.of(), List.of());

        assertThatThrownBy(() -> indexer.decode(log))
                .isInstanceOf(java.io.IOException.class)
                .hasMessageContaining("unknown event topic");
    }

    @Test
    void refusesToRunOutsideTheLocalAnvilChain() {
        assertThatThrownBy(() -> new ChainEventIndexer(
                        mock(Web3j.class),
                        new ChainProperties(80002, CONTRACT, "SupplyChain", "1", 3600),
                        new ChainIndexerProperties(false, 1, 2000, 10000, 64, 10),
                        mock(JdbcChainEventStore.class),
                        new ObjectMapper()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @SuppressWarnings("unchecked")
    private static void stubChainAndHead(Web3j web3j, long head) throws Exception {
        Request<?, EthChainId> chainIdReq = mock(Request.class);
        EthChainId chainIdRes = new EthChainId();
        chainIdRes.setResult("0x7a69");
        when(chainIdReq.send()).thenReturn(chainIdRes);
        when(web3j.ethChainId()).thenReturn((Request) chainIdReq);

        Request<?, EthBlockNumber> headReq = mock(Request.class);
        EthBlockNumber headRes = new EthBlockNumber();
        headRes.setResult(Numeric.encodeQuantity(BigInteger.valueOf(head)));
        when(headReq.send()).thenReturn(headRes);
        when(web3j.ethBlockNumber()).thenReturn((Request) headReq);

        Request<?, EthGetCode> codeReq = mock(Request.class);
        EthGetCode codeRes = new EthGetCode();
        codeRes.setResult("0x60806040");
        when(codeReq.send()).thenReturn(codeRes);
        when(web3j.ethGetCode(eq(CONTRACT), any(DefaultBlockParameter.class)))
                .thenReturn((Request) codeReq);
    }

    @SuppressWarnings("unchecked")
    private static void stubBlock(Web3j web3j, long number, String hash, long timestamp)
            throws Exception {
        Request<?, EthBlock> req = mock(Request.class);
        EthBlock res = new EthBlock();
        EthBlock.Block block = new EthBlock.Block();
        String hexNumber = Numeric.encodeQuantity(BigInteger.valueOf(number));
        block.setNumber(hexNumber);
        block.setHash(hash);
        block.setTimestamp(Numeric.encodeQuantity(BigInteger.valueOf(timestamp)));
        res.setResult(block);
        when(req.send()).thenReturn(res);
        when(web3j.ethGetBlockByNumber(
                        argThat(param -> param != null && hexNumber.equalsIgnoreCase(param.getValue())),
                        anyBoolean()))
                .thenReturn((Request) req);
    }

    @SuppressWarnings("unchecked")
    private static void stubLogsByTopic(
            Web3j web3j, List<Log> created, List<Log> completed, List<Log> rejected) throws Exception {
        String createdTopic = EventEncoder.encode(BATCH_CREATED);
        String completedTopic = EventEncoder.encode(STAGE_COMPLETED);
        String rejectedTopic = EventEncoder.encode(STAGE_REJECTED);
        when(web3j.ethGetLogs(any(EthFilter.class))).thenAnswer(invocation -> {
            EthFilter filter = invocation.getArgument(0);
            String topic = String.valueOf(filter.getTopics().getFirst().getValue());
            List<Log> selected;
            if (createdTopic.equalsIgnoreCase(topic)) {
                selected = created;
            } else if (completedTopic.equalsIgnoreCase(topic)) {
                selected = completed;
            } else if (rejectedTopic.equalsIgnoreCase(topic)) {
                selected = rejected;
            } else {
                selected = List.of();
            }
            Request<?, EthLog> req = mock(Request.class);
            EthLog res = new EthLog();
            List<EthLog.LogResult<?>> results = new ArrayList<>();
            for (Log item : selected) {
                EthLog.LogObject logObj = new EthLog.LogObject();
                logObj.setAddress(item.getAddress());
                logObj.setBlockNumber(item.getBlockNumberRaw());
                logObj.setBlockHash(item.getBlockHash());
                logObj.setTransactionHash(item.getTransactionHash());
                logObj.setTransactionIndex(item.getTransactionIndexRaw());
                logObj.setLogIndex(item.getLogIndexRaw());
                logObj.setData(item.getData());
                logObj.setTopics(item.getTopics());
                logObj.setRemoved(false);
                results.add(logObj);
            }
            res.setResult(results);
            when(req.send()).thenReturn(res);
            return req;
        });
    }

    private static Log log(
            Event event,
            long blockNumber,
            String blockHash,
            long txIndex,
            long logIndex,
            List<Type> indexed,
            List<Type> data) {
        Log log = new Log();
        log.setAddress(CONTRACT);
        log.setBlockNumber(Numeric.encodeQuantity(BigInteger.valueOf(blockNumber)));
        log.setBlockHash(blockHash);
        log.setTransactionHash("0x" + "22".repeat(32));
        log.setTransactionIndex(Numeric.encodeQuantity(BigInteger.valueOf(txIndex)));
        log.setLogIndex(Numeric.encodeQuantity(BigInteger.valueOf(logIndex)));
        log.setData(FunctionEncoder.encodeConstructor(data));
        List<String> topics = new ArrayList<>();
        topics.add(event == null ? "0x" + "00".repeat(32) : EventEncoder.encode(event));
        for (Type value : indexed) {
            topics.add(FunctionEncoder.encodeConstructor(List.of(value)));
        }
        log.setTopics(topics);
        return log;
    }

    private static Bytes32 bytes32(String value) {
        return new Bytes32(Numeric.hexStringToByteArray(value));
    }
}
