package pl.pz.supplyblockchain.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import org.junit.jupiter.api.Test;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.TelemetryReport;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ProfileValidatorTest {

    private static final String DELIVERY_BATCH_ID =
            "0xbd23cd342e8d6764ba34c70b9da72967ec708e76f1acf807f196c4557b5e635b";
    private static final String STATION = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ProfileValidator validator = new ProfileValidator(mapper);

    @Test
    void acceptsValidStage2Report() throws Exception {
        TelemetryReport report = loadReport("/fixtures/signature-vector.json");

        assertThatNoException().isThrownBy(() -> validator.validate(report));
    }

    @Test
    void acceptsQaFailReportThatMatchesProfile() throws Exception {
        TelemetryReport report = loadReport("/fixtures/report-qa-fail.json");

        assertThatNoException().isThrownBy(() -> validator.validate(report));
    }

    @Test
    void rejectsStage0ReportWithIncompleteChecklist() throws Exception {
        TelemetryReport report = loadReport("/fixtures/report-profile-violation-stage0.json");

        assertThatThrownBy(() -> validator.validate(report))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.PROFILE_VIOLATION));
    }

    @Test
    void rejectsStage1ReportWithIncompleteOperations() throws Exception {
        TelemetryReport report = loadReport("/fixtures/report-profile-violation-stage1.json");

        assertThatThrownBy(() -> validator.validate(report))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.PROFILE_VIOLATION));
    }

    @Test
    void rejectsStage2ReportWithDefects() throws Exception {
        TelemetryReport report = loadReport("/fixtures/report-profile-violation-stage2.json");

        assertThatThrownBy(() -> validator.validate(report))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.PROFILE_VIOLATION));
    }

    @Test
    void rejectsStage3ReportWithMissingLabels() throws Exception {
        TelemetryReport report = loadReport("/fixtures/report-profile-violation-stage3.json");

        assertThatThrownBy(() -> validator.validate(report))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.PROFILE_VIOLATION));
    }

    @Test
    void rejectsReportWithUnknownMeasurementKey() {
        TelemetryReport report = new TelemetryReport(
                1,
                "0xbd23cd342e8d6764ba34c70b9da72967ec708e76f1acf807f196c4557b5e635b",
                0,
                "0x70997970c51812dc3a010c7d01b50e0d17dc79c8",
                1800000000L,
                java.util.Map.of(
                        "checklistItemsTotal", 12L,
                        "checklistItemsPassed", 12L,
                        "extraField", 1L),
                true);

        assertThatThrownBy(() -> validator.validate(report))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.PROFILE_VIOLATION));
    }

    @Test
    void rejectsReportWithValueOutsideRange() {
        TelemetryReport report = new TelemetryReport(
                1,
                "0xbd23cd342e8d6764ba34c70b9da72967ec708e76f1acf807f196c4557b5e635b",
                0,
                "0x70997970c51812dc3a010c7d01b50e0d17dc79c8",
                1800000000L,
                java.util.Map.of(
                        "checklistItemsTotal", 12L,
                        "checklistItemsPassed", 200L),
                true);

        assertThatThrownBy(() -> validator.validate(report))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.PROFILE_VIOLATION));
    }

    @Test
    void acceptsValidDeliveryCheckpointWithOptionalCoordinates() {
        TelemetryReport report = deliveryReport(true, 51.949, 4.025);

        assertThatNoException().isThrownBy(() -> validator.validate(report));
    }

    @Test
    void acceptsDeliveryCheckpointWithoutOptionalCoordinates() {
        TelemetryReport report = deliveryReport(true, null, null);

        assertThatNoException().isThrownBy(() -> validator.validate(report));
    }

    @Test
    void deliveryQaPassedIsIndependentOfDeliveredAndSealIntact() {
        TelemetryReport deliveredButQaFailed = new TelemetryReport(
                1, DELIVERY_BATCH_ID, 4, STATION, 1800000000L,
                deliveryMeasurements("SHOP_DELIVERY", true, true, 52.2297, 21.0122), false);

        assertThatNoException().isThrownBy(() -> validator.validate(deliveredButQaFailed));
    }

    @Test
    void acceptsInterFactoryTransitCheckpointOnProductionStage() {
        TelemetryReport report = new TelemetryReport(
                1, DELIVERY_BATCH_ID, 1, STATION, 1800000000L,
                deliveryMeasurements("INTER_FACTORY_TRANSFER", true, false, 51.949, 4.025), true);

        assertThatNoException().isThrownBy(() -> validator.validate(report));
    }

    @Test
    void rejectsDeliveredProfileOnProductionStage() {
        TelemetryReport report = new TelemetryReport(
                1, DELIVERY_BATCH_ID, 1, STATION, 1800000000L,
                deliveryMeasurements("SHOP_DELIVERY", true, true, 52.2297, 21.0122), true);

        assertProfileViolation(report);
    }

    @Test
    void rejectsMixedProductionAndDeliveryMeasurements() {
        java.util.Map<String, Object> measurements = deliveryMeasurements(
                "PORT_ARRIVAL", true, false, 51.949, 4.025);
        measurements.put("checklistItemsTotal", 12L);
        TelemetryReport report = new TelemetryReport(
                1, DELIVERY_BATCH_ID, 0, STATION, 1800000000L, measurements, true);

        assertProfileViolation(report);
    }

    @Test
    void rejectsDeliveryCheckpointMissingRequiredKey() {
        java.util.Map<String, Object> measurements = deliveryMeasurements(
                "PORT_ARRIVAL", true, false, 51.949, 4.025);
        measurements.remove("shipmentRef");
        TelemetryReport report = new TelemetryReport(
                1, DELIVERY_BATCH_ID, 4, STATION, 1800000000L, measurements, true);

        assertProfileViolation(report);
    }

    @Test
    void rejectsDeliveryCheckpointWithUnknownKey() {
        java.util.Map<String, Object> measurements = deliveryMeasurements(
                "PORT_ARRIVAL", true, false, 51.949, 4.025);
        measurements.put("extraField", 1L);
        TelemetryReport report = new TelemetryReport(
                1, DELIVERY_BATCH_ID, 4, STATION, 1800000000L, measurements, true);

        assertProfileViolation(report);
    }

    @Test
    void rejectsDeliveryCheckpointOutsideAllowedEnum() {
        TelemetryReport report = new TelemetryReport(
                1, DELIVERY_BATCH_ID, 4, STATION, 1800000000L,
                deliveryMeasurements("UNKNOWN_STOP", true, false, 51.949, 4.025), true);

        assertProfileViolation(report);
    }

    @Test
    void rejectsDeliveryCheckpointWithWrongScalarType() {
        java.util.Map<String, Object> measurements = deliveryMeasurements(
                "PORT_ARRIVAL", true, false, 51.949, 4.025);
        measurements.put("sealIntact", "true");
        TelemetryReport report = new TelemetryReport(
                1, DELIVERY_BATCH_ID, 4, STATION, 1800000000L, measurements, true);

        assertProfileViolation(report);
    }

    @Test
    void rejectsDeliveryCoordinatesThatAreNotNumbers() {
        TelemetryReport report = new TelemetryReport(
                1, DELIVERY_BATCH_ID, 4, STATION, 1800000000L,
                deliveryMeasurements("PORT_ARRIVAL", true, false, "51.949", 4.025), true);

        assertProfileViolation(report);
    }

    @Test
    void rejectsNonIntegerMeasurementsForFrozenStagesZeroToThree() {
        assertThatThrownBy(() -> new TelemetryReport(
                1, DELIVERY_BATCH_ID, 0, STATION, 1800000000L,
                java.util.Map.of(
                        "checklistItemsTotal", 12L,
                        "checklistItemsPassed", 12.5),
                true))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.SCHEMA_VIOLATION));
    }

    private void assertProfileViolation(TelemetryReport report) {
        assertThatThrownBy(() -> validator.validate(report))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.PROFILE_VIOLATION));
    }

    private static TelemetryReport deliveryReport(boolean qaPassed, Double lat, Double lng) {
        return new TelemetryReport(
                1, DELIVERY_BATCH_ID, 4, STATION, 1800000000L,
                deliveryMeasurements("PORT_ARRIVAL", true, false, lat, lng), qaPassed);
    }

    private static java.util.Map<String, Object> deliveryMeasurements(
            String checkpointType, boolean sealIntact, boolean delivered, Object lat, Object lng) {
        java.util.Map<String, Object> measurements = new java.util.LinkedHashMap<>();
        measurements.put("checkpointType", checkpointType);
        measurements.put("location", "Port of Rotterdam, Terminal Maasvlakte II");
        measurements.put("countryCode", "NL");
        measurements.put("carrier", "Maersk Line");
        measurements.put("shipmentRef", "MSKU-2026-88421");
        measurements.put("sealIntact", sealIntact);
        measurements.put("delivered", delivered);
        if (lat != null) {
            measurements.put("lat", lat);
        }
        if (lng != null) {
            measurements.put("lng", lng);
        }
        return measurements;
    }

    private TelemetryReport loadReport(String resource) throws Exception {
        try (InputStream input = getClass().getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalStateException("missing fixture " + resource);
            }
            JsonNode root = mapper.readTree(input);
            return mapper.treeToValue(root.get("report"), TelemetryReport.class);
        }
    }
}
