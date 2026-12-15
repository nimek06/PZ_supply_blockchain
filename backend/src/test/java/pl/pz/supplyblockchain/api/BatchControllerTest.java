package pl.pz.supplyblockchain.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.networknt.schema.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pl.pz.supplyblockchain.application.AuthService;
import pl.pz.supplyblockchain.application.BatchQueryService;
import pl.pz.supplyblockchain.application.CreateBatchService;
import pl.pz.supplyblockchain.application.batch.BatchGenealogyPageView;
import pl.pz.supplyblockchain.application.batch.BatchHistoryPageView;
import pl.pz.supplyblockchain.application.batch.BatchImpactView;
import pl.pz.supplyblockchain.application.batch.BatchRecallStatusView;
import pl.pz.supplyblockchain.application.batch.BatchView;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.support.OpenApiSpec;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(BatchController.class)
class BatchControllerTest {

    private static final Set<String> FORBIDDEN_PRIVATE_FIELDS = Set.of(
            "commandId",
            "commands",
            "ownerAddress",
            "signature",
            "stationSignature",
            "approvalSignature",
            "stationCertificate",
            "stationCertificateId",
            "certificateJson",
            "signedTx",
            "idempotencyKey",
            "report",
            "reportJson",
            "approvalState",
            "failureCode",
            "deadline",
            "approvalDeadline");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CreateBatchService createBatchService;

    @MockitoBean
    private BatchQueryService batchQueryService;

    @MockitoBean
    private AuthService authService;

    private final String station = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private final String qaOperator = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private final String operator = "0x90f79bf6eb2c4f870365e785982e1f101e93b906";
    private final String batchId = "0xbd23cd342e8d6764ba34c70b9da72967ec708e76f1acf807f196c4557b5e635b";
    private final String batchNumber = "B-2026-0001";

    @Test
    void createBatchReturns202WithBatchDetails() throws Exception {
        UUID commandId = UUID.randomUUID();
        StageCommand accepted = new StageCommand(
                commandId, CommandType.CREATE_BATCH, operator, batchId, batchNumber,
                null, null, null, null, null, null, null,
                CommandStatus.ACCEPTED, null, null, null, null, null,
                Instant.ofEpochSecond(1800000000L), Instant.ofEpochSecond(1800000000L));

        when(authService.authenticateRequired(any())).thenReturn(operator);
        when(createBatchService.create(any(), any(), any(pl.pz.supplyblockchain.application.commands.CreateBatchCommand.class))).thenReturn(accepted);

        mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer token")
                        .header("Idempotency-Key", "test-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/v1/commands/" + commandId))
                .andExpect(jsonPath("$.commandId").value(commandId.toString()))
                .andExpect(jsonPath("$.type").value("CREATE_BATCH"))
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.statusUrl").value("/api/v1/commands/" + commandId))
                .andExpect(jsonPath("$.batchId").value(batchId))
                .andExpect(jsonPath("$.batchNumber").value(batchNumber));
    }

    @Test
    void createBatchWithIncompleteDppMetadataReturns400() throws Exception {
        mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer token")
                        .header("Idempotency-Key", "test-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dppMetadata\":{}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SCHEMA_VIOLATION"));
    }

    @Test
    void createBatchWithoutIdempotencyKeyReturns400() throws Exception {
        when(authService.authenticateRequired(any())).thenReturn(operator);
        when(createBatchService.create(any(), any(), any(pl.pz.supplyblockchain.application.commands.CreateBatchCommand.class))).thenThrow(
                new DomainException(ErrorCode.INVALID_REQUEST, "Idempotency-Key header is required"));

        mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void createBatchWithoutAuthReturns401() throws Exception {
        when(authService.authenticateRequired(any())).thenThrow(
                new DomainException(ErrorCode.UNAUTHENTICATED, "bearer token is required"));

        mockMvc.perform(post("/api/v1/batches")
                        .header("Idempotency-Key", "test-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void idempotentCreateReturnsSameCommandId() throws Exception {
        UUID commandId = UUID.randomUUID();
        StageCommand accepted = new StageCommand(
                commandId, CommandType.CREATE_BATCH, operator, batchId, batchNumber,
                null, null, null, null, null, null, null,
                CommandStatus.ACCEPTED, null, null, null, null, null,
                Instant.ofEpochSecond(1800000000L), Instant.ofEpochSecond(1800000000L));

        when(authService.authenticateRequired(any())).thenReturn(operator);
        when(createBatchService.create(any(), any(), any(pl.pz.supplyblockchain.application.commands.CreateBatchCommand.class))).thenReturn(accepted);

        String path = "/api/v1/batches";
        String body = "{}";
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post(path)
                            .header("Authorization", "Bearer token")
                            .header("Idempotency-Key", "same-key")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.commandId").value(commandId.toString()));
        }
    }

    @Test
    void getBatchByIdReturnsProjection() throws Exception {
        BatchView view = new BatchView(
                batchId,
                batchNumber,
                false,
                0,
                new BatchView.ProjectionFreshness(0L, 1L, true));

        when(batchQueryService.findByBatchId(batchId)).thenReturn(view);

        mockMvc.perform(get("/api/v1/batches/{batchId}", batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchId").value(batchId))
                .andExpect(jsonPath("$.batchNumber").value(batchNumber))
                .andExpect(jsonPath("$.completed").value(false))
                .andExpect(jsonPath("$.nextStage").value(0))
                .andExpect(jsonPath("$.projection.lastIndexedBlock").value(0))
                .andExpect(jsonPath("$.projection.requiredConfirmations").value(1))
                .andExpect(jsonPath("$.projection.stale").value(true));
    }

    @Test
    void getCompletedBatchByNumberReturnsNullNextStageAndOnlyCanonicalPublicFields() throws Exception {
        BatchView completedView = new BatchView(
                batchId,
                batchNumber,
                true,
                null,
                new BatchView.ProjectionFreshness(14L, 1L, false));
        when(batchQueryService.findByBatchNumber(batchNumber)).thenReturn(completedView);

        String responseBody = mockMvc.perform(get("/api/v1/batch-numbers/{batchNumber}", batchNumber))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchId").value(batchId))
                .andExpect(jsonPath("$.batchNumber").value(batchNumber))
                .andExpect(jsonPath("$.completed").value(true))
                .andExpect(jsonPath("$.nextStage").value(nullValue()))
                .andReturn()
                .getResponse()
                .getContentAsString();

        OpenApiSpec spec = OpenApiSpec.load();
        Schema schema = spec.schema("#/components/schemas/BatchResponse");
        JsonNode json = JsonMapper.builder().build().readTree(responseBody);
        assertThat(schema.validate(json)).isEmpty();
        assertNoPrivateFields(json);
    }

    @Test
    void getBatchHistoryReturnsOpenApiCompliantPublicPageWithBlockTimestampAndNoPrivateFields()
            throws Exception {
        BatchHistoryPageView page = new BatchHistoryPageView(
                List.of(
                        new BatchHistoryPageView.HistoryEntryView(
                                0,
                                "PREPARATION",
                                "COMPLETED",
                                "0x" + "11".repeat(32),
                                "bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi",
                                station,
                                null,
                                "0x" + "22".repeat(32),
                                7L,
                                1_800_000_070L,
                                0L,
                                1L,
                                4L,
                                true),
                        new BatchHistoryPageView.HistoryEntryView(
                                2,
                                "QUALITY_CONTROL",
                                "REJECTED",
                                "0x" + "33".repeat(32),
                                "bafybeihkoviema7g3gxyt6la7vd5ho32ictqbilu3wnlo3rs7ewhnp7lly",
                                station,
                                null,
                                "0x" + "44".repeat(32),
                                9L,
                                1_800_000_090L,
                                0L,
                                0L,
                                2L,
                                true),
                        new BatchHistoryPageView.HistoryEntryView(
                                2,
                                "QUALITY_CONTROL",
                                "COMPLETED",
                                "0x" + "55".repeat(32),
                                "bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi",
                                station,
                                qaOperator,
                                "0x" + "66".repeat(32),
                                10L,
                                1_800_000_105L,
                                1L,
                                2L,
                                1L,
                                true)),
                "cursor-next-page",
                new BatchView.ProjectionFreshness(10L, 1L, false));
        when(batchQueryService.findHistory(batchId, 3, null)).thenReturn(page);

        String responseBody = mockMvc.perform(get("/api/v1/batches/{batchId}/history", batchId)
                        .queryParam("limit", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].stageCode").value("PREPARATION"))
                .andExpect(jsonPath("$.items[0].blockTimestamp").value(1_800_000_070L))
                .andExpect(jsonPath("$.items[0].qaOperator").value(nullValue()))
                .andExpect(jsonPath("$.items[1].outcome").value("REJECTED"))
                .andExpect(jsonPath("$.items[1].blockTimestamp").value(1_800_000_090L))
                .andExpect(jsonPath("$.items[1].qaOperator").value(nullValue()))
                .andExpect(jsonPath("$.items[2].outcome").value("COMPLETED"))
                .andExpect(jsonPath("$.items[2].blockTimestamp").value(1_800_000_105L))
                .andExpect(jsonPath("$.items[2].qaOperator").value(qaOperator))
                .andExpect(jsonPath("$.nextCursor").value("cursor-next-page"))
                .andExpect(jsonPath("$.projection.lastIndexedBlock").value(10))
                .andExpect(jsonPath("$.projection.requiredConfirmations").value(1))
                .andExpect(jsonPath("$.projection.stale").value(false))
                .andReturn()
                .getResponse()
                .getContentAsString();

        OpenApiSpec spec = OpenApiSpec.load();
        Schema schema = spec.schema("#/components/schemas/HistoryPage");
        JsonNode json = JsonMapper.builder().build().readTree(responseBody);
        assertThat(schema.validate(json)).isEmpty();
        assertNoPrivateFields(json);
    }

    @Test
    void getBatchHistoryReturns400CursorStaleAfterReorg() throws Exception {
        when(batchQueryService.findHistory(batchId, null, "stale-cursor"))
                .thenThrow(new DomainException(
                        ErrorCode.CURSOR_STALE, "cursor is no longer valid after chain reorganization"));

        mockMvc.perform(get("/api/v1/batches/{batchId}/history", batchId)
                        .queryParam("cursor", "stale-cursor"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CURSOR_STALE"));
    }

    @Test
    void getComponentsUsedInRecallStatusAndImpactArePublicWithoutAuthAndExposeNoPrivateFields()
            throws Exception {
        String compId = "0x" + "01".repeat(32);
        BatchGenealogyPageView page = new BatchGenealogyPageView(
                List.of(new BatchGenealogyPageView.Item(
                        compId,
                        "B-2026-0001",
                        "SCREWS",
                        true,
                        false,
                        "0x" + "aa".repeat(32),
                        10L,
                        1_800_000_100L)),
                null,
                new BatchView.ProjectionFreshness(12L, 1L, false));
        when(batchQueryService.findComponents(batchId, 10, null, "SCREWS")).thenReturn(page);
        when(batchQueryService.findUsedIn(compId, null, null, null)).thenReturn(page);

        BatchRecallStatusView recallStatus = new BatchRecallStatusView(
                batchId,
                batchNumber,
                false,
                true,
                null,
                null,
                null,
                null,
                null,
                List.of(new BatchRecallStatusView.RecalledComponent(
                        2,
                        compId,
                        "B-2026-0002",
                        "CELLS",
                        "0x" + "bb".repeat(32),
                        "bafy-recall",
                        11L,
                        1_800_000_200L,
                        "0x" + "cc".repeat(32))),
                new BatchView.ProjectionFreshness(12L, 1L, false));
        when(batchQueryService.findRecallStatus(batchId)).thenReturn(recallStatus);

        BatchImpactView impact = new BatchImpactView(
                compId,
                "B-2026-0002",
                "CELLS",
                true,
                List.of(new BatchImpactView.ImpactedBatch(
                        2,
                        batchId,
                        batchNumber,
                        "EBIKE",
                        true,
                        false,
                        4,
                        "DELIVERY",
                        "COMPLETED",
                        "bafy-shop",
                        1_800_000_300L)),
                new BatchView.ProjectionFreshness(12L, 1L, false));
        when(batchQueryService.findImpact(compId)).thenReturn(impact);

        String compBody = mockMvc.perform(get("/api/v1/batches/{batchId}/components", batchId)
                        .queryParam("limit", "10")
                        .queryParam("productType", "SCREWS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productType").value("SCREWS"))
                .andReturn().getResponse().getContentAsString();
        JsonNode compJson = JsonMapper.builder().build().readTree(compBody);
        assertNoPrivateFields(compJson);
        assertThat(OpenApiSpec.load().schema("#/components/schemas/ComponentPage").validate(compJson))
                .isEmpty();

        String usedInBody = mockMvc.perform(get("/api/v1/batches/{batchId}/used-in", compId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(OpenApiSpec.load().schema("#/components/schemas/ComponentPage")
                .validate(JsonMapper.builder().build().readTree(usedInBody))).isEmpty();

        String recallBody = mockMvc.perform(get("/api/v1/batches/{batchId}/recall-status", batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.directlyRecalled").value(false))
                .andExpect(jsonPath("$.anyComponentRecalled").value(true))
                .andExpect(jsonPath("$.recalledComponents[0].depth").value(2))
                .andReturn().getResponse().getContentAsString();
        JsonNode recallJson = JsonMapper.builder().build().readTree(recallBody);
        assertNoPrivateFields(recallJson);
        assertThat(OpenApiSpec.load().schema("#/components/schemas/RecallStatus").validate(recallJson))
                .isEmpty();

        String impactBody = mockMvc.perform(get("/api/v1/batches/{batchId}/impact", compId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceRecalled").value(true))
                .andExpect(jsonPath("$.impactedBatches[0].lastStageCode").value("DELIVERY"))
                .andReturn().getResponse().getContentAsString();
        JsonNode impactJson = JsonMapper.builder().build().readTree(impactBody);
        assertNoPrivateFields(impactJson);
        assertThat(OpenApiSpec.load().schema("#/components/schemas/RecallImpact").validate(impactJson))
                .isEmpty();
    }

    @Test
    void getBatchHistoryReturns404ForUnknownBatch() throws Exception {
        when(batchQueryService.findHistory(batchId, null, null))
                .thenThrow(new DomainException(ErrorCode.NOT_FOUND, "batch not found"));

        mockMvc.perform(get("/api/v1/batches/{batchId}/history", batchId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    private static void assertNoPrivateFields(JsonNode node) {
        if (node.isObject()) {
            node.properties().forEach(entry -> {
                assertThat(FORBIDDEN_PRIVATE_FIELDS).doesNotContain(entry.getKey());
                assertNoPrivateFields(entry.getValue());
            });
        } else if (node.isArray()) {
            node.values().forEach(BatchControllerTest::assertNoPrivateFields);
        }
    }
}
