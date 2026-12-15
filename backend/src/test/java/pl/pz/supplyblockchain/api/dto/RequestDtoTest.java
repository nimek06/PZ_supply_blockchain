package pl.pz.supplyblockchain.api.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.TelemetryReport;
import tools.jackson.databind.json.JsonMapper;

class RequestDtoTest {

    private static final String BATCH_ID =
            "0xbd23cd342e8d6764ba34c70b9da72967ec708e76f1acf807f196c4557b5e635b";
    private static final String COMPONENT_ID =
            "0x" + "ab".repeat(32);

    private final JsonMapper mapper = JsonMapper.builder()
            .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    @Test
    void emptyCreateBatchRequestStaysValidAndDefaultsToEbike() throws Exception {
        CreateBatchRequest request = mapper.readValue("{}", CreateBatchRequest.class);

        assertThat(request.productType()).isEqualTo("EBIKE");
        assertThat(request.componentBatchIds()).isNull();
        assertThat(request.dppMetadata()).isNull();
    }

    @Test
    void defaultCreateBatchRequestsReuseTheLegacyEmptyFingerprint() throws Exception {
        CreateBatchRequest empty = mapper.readValue("{}", CreateBatchRequest.class);
        CreateBatchRequest explicitDefault = mapper.readValue(
                "{\"productType\":\"EBIKE\"}", CreateBatchRequest.class);

        assertThat(empty.requestFingerprint()).isNull();
        assertThat(explicitDefault.requestFingerprint()).isNull();
        assertThat(mapper.readValue("{\"productType\":\"BATTERY\"}", CreateBatchRequest.class)
                .requestFingerprint()).isNotNull();
    }

    @Test
    void createBatchRequestAcceptsDec18Fields() throws Exception {
        String json = """
                {
                  "productType": "BATTERY",
                  "componentBatchIds": ["%s"],
                  "dppMetadata": {
                    "dppSchemaVersion": 1,
                    "standard": "EU-BATTERY-2023-1542-LMT-DEMO",
                    "product": {"productType": "BATTERY", "name": "VeloPack LMT"},
                    "economicOperator": {"manufacturer": "Demo", "countryCode": "PL"}
                  }
                }
                """.formatted(COMPONENT_ID);

        CreateBatchRequest request = mapper.readValue(json, CreateBatchRequest.class);

        assertThat(request.productType()).isEqualTo("BATTERY");
        assertThat(request.componentBatchIds()).containsExactly(COMPONENT_ID);
        assertThat(request.dppMetadata().get("dppSchemaVersion").asInt()).isEqualTo(1);
    }

    @Test
    void createBatchRequestRejectsInvalidProductType() {
        assertThatThrownBy(() -> mapper.readValue(
                "{\"productType\":\"bike\"}", CreateBatchRequest.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createBatchRequestRejectsDuplicateComponentIdsCaseInsensitively() {
        String upper = "0x" + "AB".repeat(32);
        String json = "{\"componentBatchIds\":[\"" + COMPONENT_ID + "\",\"" + upper + "\"]}";

        assertThatThrownBy(() -> mapper.readValue(json, CreateBatchRequest.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createBatchRequestRejectsEmptyOrOversizedComponentList() {
        assertThatThrownBy(() -> mapper.readValue(
                "{\"componentBatchIds\":[]}", CreateBatchRequest.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);

        String tooMany = "{\"componentBatchIds\":["
                + String.join(",", java.util.stream.IntStream.range(0, 51)
                        .mapToObj(i -> "\"0x" + String.format("%064x", i) + "\"")
                        .toList())
                + "]}";
        assertThatThrownBy(() -> mapper.readValue(tooMany, CreateBatchRequest.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createBatchRequestRejectsMalformedComponentId() {
        assertThatThrownBy(() -> mapper.readValue(
                "{\"componentBatchIds\":[\"0x1234\"]}", CreateBatchRequest.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createBatchRequestRejectsNonObjectDppMetadata() {
        assertThatThrownBy(() -> mapper.readValue(
                "{\"dppMetadata\":[]}", CreateBatchRequest.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createBatchRequestRejectsIncompleteDppMetadata() {
        List<String> invalidBodies = List.of(
                "{\"dppMetadata\":{}}",
                "{\"dppMetadata\":{\"dppSchemaVersion\":2}}",
                "{\"dppMetadata\":{"
                        + "\"dppSchemaVersion\":1,\"standard\":\"EU-ESPR-2024-1781-DEMO\"}}",
                "{\"dppMetadata\":{"
                        + "\"dppSchemaVersion\":1,\"standard\":\"EU-ESPR-2024-1781-DEMO\","
                        + "\"product\":{\"productType\":\"EBIKE\"},"
                        + "\"economicOperator\":{\"manufacturer\":\"Demo\",\"countryCode\":\"PL\"}}}",
                "{\"dppMetadata\":{"
                        + "\"dppSchemaVersion\":1,\"standard\":\"EU-ESPR-2024-1781-DEMO\","
                        + "\"product\":{\"productType\":\"EBIKE\",\"name\":\"CityPro\"},"
                        + "\"economicOperator\":{\"manufacturer\":\"Demo\"}}}");

        for (String body : invalidBodies) {
            assertThatThrownBy(() -> mapper.readValue(body, CreateBatchRequest.class))
                    .hasRootCauseInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void createBatchRequestRejectsUnknownTopLevelField() {
        assertThatThrownBy(() -> mapper.readValue(
                "{\"unknown\":1}", CreateBatchRequest.class))
                .isInstanceOf(tools.jackson.core.JacksonException.class);
    }

    @Test
    void deliveryReportKeepsMixedScalarTypes() throws Exception {
        String json = deliveryRequestJson();

        TelemetryReportRequest request = mapper.readValue(json, TelemetryReportRequest.class);

        assertThat(request.measurements())
                .containsEntry("checkpointType", "PORT_ARRIVAL")
                .containsEntry("sealIntact", Boolean.TRUE)
                .containsEntry("delivered", Boolean.FALSE)
                .containsEntry("lat", 51.949)
                .containsEntry("lng", 4.025);
        TelemetryReport report = new TelemetryReport(
                request.schemaVersion(), request.batchId(), request.stageId(),
                request.stationAddress(), request.timestamp(), request.measurements(), request.qaPassed());
        assertThat(report.measurements().get("checkpointType")).isEqualTo("PORT_ARRIVAL");
    }

    @Test
    void stagesZeroToThreeStillRejectNonIntegerMeasurements() throws Exception {
        String json = """
                {
                  "schemaVersion": 1,
                  "batchId": "%s",
                  "stageId": 2,
                  "stationAddress": "0x70997970c51812dc3a010c7d01b50e0d17dc79c8",
                  "timestamp": 1800000000,
                  "measurements": {
                    "inspectedUnits": 10,
                    "defectsFound": 0,
                    "checklistItemsTotal": 12,
                    "checklistItemsPassed": 12.5
                  },
                  "qaPassed": true
                }
                """.formatted(BATCH_ID);

        TelemetryReportRequest request = mapper.readValue(json, TelemetryReportRequest.class);

        assertThatThrownBy(() -> new TelemetryReport(
                request.schemaVersion(), request.batchId(), request.stageId(),
                request.stationAddress(), request.timestamp(), request.measurements(), request.qaPassed()))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.SCHEMA_VIOLATION));
    }

    private static String deliveryRequestJson() {
        return """
                {
                  "schemaVersion": 1,
                  "batchId": "%s",
                  "stageId": 4,
                  "stationAddress": "0x70997970c51812dc3a010c7d01b50e0d17dc79c8",
                  "timestamp": 1796745600,
                  "measurements": {
                    "checkpointType": "PORT_ARRIVAL",
                    "location": "Port of Rotterdam, Terminal Maasvlakte II",
                    "countryCode": "NL",
                    "lat": 51.949,
                    "lng": 4.025,
                    "carrier": "Maersk Line",
                    "shipmentRef": "MSKU-2026-88421",
                    "sealIntact": true,
                    "delivered": false
                  },
                  "qaPassed": true
                }
                """.formatted(BATCH_ID);
    }
}
