package pl.pz.supplyblockchain.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public record TelemetryReport(
        int schemaVersion,
        String batchId,
        int stageId,
        String stationAddress,
        long timestamp,
        Map<String, Object> measurements,
        boolean qaPassed) {

    private static final Pattern BYTES32 = Pattern.compile("^0x[0-9a-f]{64}$");
    private static final Pattern ADDRESS = Pattern.compile("^0x[0-9a-f]{40}$");
    private static final Set<String> DELIVERY_KEYS = Set.of(
            "checkpointType", "location", "countryCode", "carrier", "shipmentRef",
            "sealIntact", "delivered", "lat", "lng");

    public TelemetryReport {
        if (schemaVersion != 1) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, "schemaVersion must be 1");
        }
        if (batchId == null || !BYTES32.matcher(batchId).matches()) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION,
                    "report.batchId must be a lowercase bytes32 hex value");
        }
        if (stageId < 0 || stageId > 4) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, "report.stageId must be between 0 and 4");
        }
        if (stationAddress == null || !ADDRESS.matcher(stationAddress).matches()) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION,
                    "report.stationAddress must be a lowercase 20-byte hex address");
        }
        if (timestamp < 0) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, "report.timestamp must not be negative");
        }
        if (measurements == null || measurements.isEmpty()) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, "report.measurements must not be empty");
        }
        boolean deliveryCandidate = measurements.keySet().stream()
                .anyMatch(DELIVERY_KEYS::contains);
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : measurements.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                throw new DomainException(ErrorCode.SCHEMA_VIOLATION,
                        "report.measurements keys must not be blank");
            }
            copy.put(entry.getKey(), normalize(
                    entry.getKey(), entry.getValue(), stageId, deliveryCandidate));
        }
        measurements = Collections.unmodifiableMap(copy);
    }

    /**
     * Stages 0..3 keep their frozen integer-only measurement profiles. Stage 4 (DELIVERY) uses
     * profileDeliveryV1, so its measurements may be strings, booleans or numbers.
     */
    private static Object normalize(
            String key, Object value, int stageId, boolean deliveryCandidate) {
        if (value == null) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION,
                    "report.measurements values must not be null");
        }
        if (value instanceof Integer integer) {
            return integer.longValue();
        }
        if (value instanceof Long) {
            return value;
        }
        if (stageId <= 3 && !deliveryCandidate) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION,
                    "report.measurements." + key + " must be an integer for stages 0..3");
        }
        if (value instanceof Boolean || value instanceof String) {
            return value;
        }
        if (value instanceof Double number && Double.isFinite(number)) {
            return number;
        }
        throw new DomainException(ErrorCode.SCHEMA_VIOLATION,
                "report.measurements." + key + " has an unsupported value type");
    }

    public String normalizedBatchId() {
        return batchId.toLowerCase(Locale.ROOT);
    }
}
