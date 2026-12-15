package pl.pz.supplyblockchain.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pl.pz.supplyblockchain.application.AuthService;
import pl.pz.supplyblockchain.application.LinkComponentsService;
import pl.pz.supplyblockchain.application.RecallBatchService;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.support.OpenApiSpec;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest({LinkComponentsController.class, RecallBatchController.class})
class Dec18CommandControllersTest {

    private static final String OWNER = "0x90f79bf6eb2c4f870365e785982e1f101e93b906";
    private static final String BATCH_ID = "0x" + "aa".repeat(32);
    private static final String COMPONENT_ID = "0x" + "bb".repeat(32);
    private static final String CID = "bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LinkComponentsService linkComponentsService;

    @MockitoBean
    private RecallBatchService recallBatchService;

    @MockitoBean
    private AuthService authService;

    @Test
    void linkComponentsReturns202MatchingOpenApi() throws Exception {
        UUID commandId = UUID.randomUUID();
        when(authService.authenticateRequired(any())).thenReturn(OWNER);
        when(linkComponentsService.link(eq(OWNER), eq("link-key-0001"), eq(BATCH_ID), any()))
                .thenReturn(command(commandId, CommandType.LINK_COMPONENTS));

        MockHttpServletResponse response = mockMvc.perform(post(
                        "/api/v1/batches/{batchId}/components", BATCH_ID)
                        .header("Authorization", "Bearer token")
                        .header("Idempotency-Key", "link-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"componentBatchIds\":[\"" + COMPONENT_ID + "\"]}"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/v1/commands/" + commandId))
                .andExpect(jsonPath("$.type").value("LINK_COMPONENTS"))
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andReturn().getResponse();

        assertMatches(response, "CommandAccepted");
    }

    @Test
    void recallReturns202MatchingOpenApi() throws Exception {
        UUID commandId = UUID.randomUUID();
        when(authService.authenticateRequired(any())).thenReturn(OWNER);
        when(recallBatchService.recall(
                        eq(OWNER), eq("recall-key-0001"), eq(BATCH_ID),
                        eq("0x" + "11".repeat(32)), eq(CID)))
                .thenReturn(command(commandId, CommandType.RECALL_BATCH));

        MockHttpServletResponse response = mockMvc.perform(post(
                        "/api/v1/batches/{batchId}/recall", BATCH_ID)
                        .header("Authorization", "Bearer token")
                        .header("Idempotency-Key", "recall-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reasonHash\":\"0x" + "11".repeat(32)
                                + "\",\"reasonCid\":\"" + CID + "\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.type").value("RECALL_BATCH"))
                .andReturn().getResponse();

        assertMatches(response, "CommandAccepted");
    }

    @Test
    void missingTokenOnBothEndpointsReturns401() throws Exception {
        when(authService.authenticateRequired(any()))
                .thenThrow(new DomainException(ErrorCode.UNAUTHENTICATED, "token is required"));

        mockMvc.perform(post("/api/v1/batches/{batchId}/components", BATCH_ID)
                        .header("Idempotency-Key", "link-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"componentBatchIds\":[]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(post("/api/v1/batches/{batchId}/recall", BATCH_ID)
                        .header("Idempotency-Key", "recall-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reasonHash\":\"0x" + "11".repeat(32)
                                + "\",\"reasonCid\":\"" + CID + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownFieldsAreRejectedAndRoleErrorsReturn403() throws Exception {
        when(authService.authenticateRequired(any())).thenReturn(OWNER);
        when(linkComponentsService.link(eq(OWNER), eq("link-key-0001"), eq(BATCH_ID), any()))
                .thenThrow(new DomainException(ErrorCode.ROLE_MISSING, "OPERATOR_ROLE is required"));

        mockMvc.perform(post("/api/v1/batches/{batchId}/components", BATCH_ID)
                        .header("Authorization", "Bearer token")
                        .header("Idempotency-Key", "link-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"componentBatchIds\":[\"" + COMPONENT_ID + "\"],\"extra\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SCHEMA_VIOLATION"));

        mockMvc.perform(post("/api/v1/batches/{batchId}/components", BATCH_ID)
                        .header("Authorization", "Bearer token")
                        .header("Idempotency-Key", "link-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"componentBatchIds\":[\"" + COMPONENT_ID + "\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROLE_MISSING"));
    }

    private static StageCommand command(UUID id, CommandType type) {
        return new StageCommand(
                id, type, OWNER, BATCH_ID, "B-2026-0006", null, null, null,
                type == CommandType.RECALL_BATCH ? "0x" + "11".repeat(32) : null,
                null, null, null, CommandStatus.ACCEPTED, null,
                type == CommandType.RECALL_BATCH ? CID : null,
                null, null, null,
                Instant.ofEpochSecond(1800000000L), Instant.ofEpochSecond(1800000000L));
    }

    private static void assertMatches(MockHttpServletResponse response, String schemaName)
            throws Exception {
        var schema = OpenApiSpec.load().schema("#/components/schemas/" + schemaName);
        var body = JsonMapper.builder().build().readTree(response.getContentAsString());
        assertThat(schema.validate(body)).as("body %s", body).isEmpty();
    }
}
