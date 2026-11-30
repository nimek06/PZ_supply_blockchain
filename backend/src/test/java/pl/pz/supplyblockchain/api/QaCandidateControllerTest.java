package pl.pz.supplyblockchain.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pl.pz.supplyblockchain.application.AuthService;
import pl.pz.supplyblockchain.application.QaCandidateQueryService;
import pl.pz.supplyblockchain.application.qa.QaCandidatePageView;
import pl.pz.supplyblockchain.application.qa.QaCandidateView;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.support.OpenApiSpec;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(QaCandidateController.class)
class QaCandidateControllerTest {

    private static final OpenApiSpec SPEC = OpenApiSpec.load();
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String QA = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private static final String BATCH_ID = "0x" + "b".repeat(64);
    private static final String REPORT = """
            {"schemaVersion":1,"batchId":"%s","stageId":2,
             "stationAddress":"0x70997970c51812dc3a010c7d01b50e0d17dc79c8",
             "timestamp":1800000000,
             "measurements":{"inspectedUnits":1,"defectsFound":0,
                             "checklistItemsTotal":5,"checklistItemsPassed":5},
             "qaPassed":true}
            """.formatted(BATCH_ID);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private QaCandidateQueryService queryService;

    @MockitoBean
    private AuthService authService;

    @Test
    void listReturnsCandidatesThatMatchTheSpec() throws Exception {
        when(authService.authenticateRequired(any())).thenReturn(QA);
        when(queryService.list(QA, null, null)).thenReturn(new QaCandidatePageView(
                List.of(candidate()), null));

        MockHttpServletResponse response = mockMvc.perform(get("/api/v1/qa/candidates")
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].batchNumber").value("B-2026-0001"))
                .andExpect(jsonPath("$.items[0].approvalState").value("NONE"))
                .andExpect(jsonPath("$.items[0].stationSignature").doesNotExist())
                .andExpect(jsonPath("$.items[0].signedTx").doesNotExist())
                .andExpect(jsonPath("$.items[0].token").doesNotExist())
                .andReturn().getResponse();

        assertMatches(response, "QaCandidatePage");
    }

    @Test
    void detailReturnsACandidateThatMatchesTheSpec() throws Exception {
        QaCandidateView candidate = candidate();
        when(authService.authenticateRequired(any())).thenReturn(QA);
        when(queryService.get(candidate.commandId(), QA)).thenReturn(candidate);

        MockHttpServletResponse response = mockMvc.perform(
                        get("/api/v1/qa/candidates/{id}", candidate.commandId())
                                .header("Authorization", "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commandId").value(candidate.commandId().toString()))
                .andExpect(jsonPath("$.domain.name").value("SupplyChain"))
                .andReturn().getResponse();

        assertMatches(response, "QaCandidate");
    }

    @Test
    void missingTokenReturns401() throws Exception {
        when(authService.authenticateRequired(isNull())).thenThrow(
                new DomainException(ErrorCode.UNAUTHENTICATED, "bearer token is required"));

        mockMvc.perform(get("/api/v1/qa/candidates"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void callerWithoutQaRoleReturns403() throws Exception {
        when(authService.authenticateRequired(any())).thenReturn(QA);
        when(queryService.list(QA, null, null)).thenThrow(
                new DomainException(ErrorCode.ROLE_MISSING, "QA_INSPECTOR_ROLE is required"));

        mockMvc.perform(get("/api/v1/qa/candidates")
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROLE_MISSING"));
    }

    @Test
    void invalidLimitReturns400() throws Exception {
        when(authService.authenticateRequired(any())).thenReturn(QA);
        when(queryService.list(QA, 0, null)).thenThrow(
                new DomainException(ErrorCode.INVALID_REQUEST, "limit must be between 1 and 100"));

        mockMvc.perform(get("/api/v1/qa/candidates")
                        .header("Authorization", "Bearer token")
                        .param("limit", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void unknownCandidateReturns404() throws Exception {
        UUID id = UUID.randomUUID();
        when(authService.authenticateRequired(any())).thenReturn(QA);
        when(queryService.get(id, QA)).thenThrow(
                new DomainException(ErrorCode.NOT_FOUND, "QA candidate not found"));

        mockMvc.perform(get("/api/v1/qa/candidates/{id}", id)
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    private static QaCandidateView candidate() throws Exception {
        JsonNode report = MAPPER.readTree(REPORT);
        return new QaCandidateView(
                UUID.randomUUID(),
                BATCH_ID,
                "B-2026-0001",
                2,
                "0x70997970c51812dc3a010c7d01b50e0d17dc79c8",
                "0x" + "c".repeat(64),
                "bafy-test",
                report,
                1800000600L,
                1800000600L,
                new QaCandidateView.Eip712Domain(
                        "SupplyChain", "1", 31337,
                        "0x5fbdb2315678afecb367f032d93f642f64180aa3"),
                "NONE");
    }

    private static void assertMatches(MockHttpServletResponse response, String schemaName)
            throws Exception {
        Schema schema = SPEC.schema("#/components/schemas/" + schemaName);
        JsonNode body = MAPPER.readTree(response.getContentAsString());
        List<Error> errors = schema.validate(body);
        assertThat(errors).as("body %s", body).isEmpty();
    }
}
