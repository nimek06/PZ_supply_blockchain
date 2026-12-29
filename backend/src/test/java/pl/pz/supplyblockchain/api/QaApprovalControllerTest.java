package pl.pz.supplyblockchain.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pl.pz.supplyblockchain.application.AuthService;
import pl.pz.supplyblockchain.application.QaApprovalService;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.support.OpenApiSpec;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(QaApprovalController.class)
class QaApprovalControllerTest {

    private static final OpenApiSpec SPEC = OpenApiSpec.load();
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String QA = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private static final UUID COMMAND_ID = UUID.randomUUID();
    private static final String BODY = """
            {"approvalDeadline":1800000600,"signature":"0x%s"}
            """.formatted("a".repeat(130));

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private QaApprovalService approvalService;

    @MockitoBean
    private AuthService authService;

    @Test
    void validApprovalReturnsCommandStatusMatchingOpenApi() throws Exception {
        when(authService.authenticateRequired(any())).thenReturn(QA);
        when(approvalService.approve(eq(COMMAND_ID), eq(QA), eq(1800000600L), any()))
                .thenReturn(command());

        MockHttpServletResponse response = mockMvc.perform(post(
                        "/api/v1/qa/candidates/{id}/approval", COMMAND_ID)
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commandId").value(COMMAND_ID.toString()))
                .andExpect(jsonPath("$.status").value("READY_TO_SUBMIT"))
                .andExpect(jsonPath("$.signature").doesNotExist())
                .andExpect(jsonPath("$.approvalSignature").doesNotExist())
                .andReturn().getResponse();

        assertMatches(response, "CommandStatus");
    }

    @Test
    void missingTokenReturns401() throws Exception {
        when(authService.authenticateRequired(isNull())).thenThrow(
                new DomainException(ErrorCode.UNAUTHENTICATED, "bearer token is required"));

        mockMvc.perform(post("/api/v1/qa/candidates/{id}/approval", COMMAND_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void unknownFieldsReturn400() throws Exception {
        when(authService.authenticateRequired(any())).thenReturn(QA);

        mockMvc.perform(post("/api/v1/qa/candidates/{id}/approval", COMMAND_ID)
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("}", ",\"operator\":\"" + QA + "\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SCHEMA_VIOLATION"));
    }

    @Test
    void sameStationAndOperatorReturns403() throws Exception {
        stubError(ErrorCode.SAME_STATION_AND_OPERATOR);

        mockMvc.perform(post("/api/v1/qa/candidates/{id}/approval", COMMAND_ID)
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SAME_STATION_AND_OPERATOR"));
    }

    @Test
    void approvalConflictReturns409() throws Exception {
        stubError(ErrorCode.APPROVAL_CONFLICT);

        mockMvc.perform(post("/api/v1/qa/candidates/{id}/approval", COMMAND_ID)
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("APPROVAL_CONFLICT"));
    }

    @Test
    void expiredCandidateReturns410() throws Exception {
        stubError(ErrorCode.CANDIDATE_EXPIRED);

        mockMvc.perform(post("/api/v1/qa/candidates/{id}/approval", COMMAND_ID)
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("CANDIDATE_EXPIRED"));
    }

    @Test
    void unknownCandidateReturns404() throws Exception {
        stubError(ErrorCode.NOT_FOUND);

        mockMvc.perform(post("/api/v1/qa/candidates/{id}/approval", COMMAND_ID)
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void missingQaInspectorRoleReturns403() throws Exception {
        stubError(ErrorCode.ROLE_MISSING);

        mockMvc.perform(post("/api/v1/qa/candidates/{id}/approval", COMMAND_ID)
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROLE_MISSING"));
    }

    @Test
    void unavailableRoleRegistryReturns503() throws Exception {
        stubError(ErrorCode.DEPENDENCY_UNAVAILABLE);

        mockMvc.perform(post("/api/v1/qa/candidates/{id}/approval", COMMAND_ID)
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"));
    }

    private void stubError(ErrorCode code) throws Exception {
        when(authService.authenticateRequired(any())).thenReturn(QA);
        when(approvalService.approve(any(), any(), any(), any()))
                .thenThrow(new DomainException(code, "rejected"));
    }

    private static StageCommand command() {
        return new StageCommand(
                COMMAND_ID, CommandType.STAGE, QA, "0x" + "b".repeat(64), "B-2026-0001", 2,
                "0x70997970c51812dc3a010c7d01b50e0d17dc79c8", "0xcert",
                "0x" + "c".repeat(64), "0xdigest", 1800000600L, true,
                CommandStatus.READY_TO_SUBMIT, null, "bafy-test", null, null, null,
                Instant.ofEpochSecond(1800000000L), Instant.ofEpochSecond(1800000000L));
    }

    private static void assertMatches(MockHttpServletResponse response, String schemaName)
            throws Exception {
        Schema schema = SPEC.schema("#/components/schemas/" + schemaName);
        JsonNode body = MAPPER.readTree(response.getContentAsString());
        List<Error> errors = schema.validate(body);
        assertThat(errors).as("body %s", body).isEmpty();
    }
}
