package pl.pz.supplyblockchain.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * The contract allows an empty object; the batch number is assigned by the backend. Optional
 * DEC-18 fields and the required EU DPP sections are validated here before the week-8 services
 * persist them. Unknown top-level fields are still rejected.
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record CreateBatchRequest(
        String productType,
        List<String> componentBatchIds,
        JsonNode dppMetadata) {

    private static final String DEFAULT_PRODUCT_TYPE = "EBIKE";
    private static final Pattern PRODUCT_TYPE = Pattern.compile("^[A-Z0-9_-]{2,32}$");
    private static final Pattern BYTES32 = Pattern.compile("^0x[0-9a-fA-F]{64}$");
    private static final int MAX_COMPONENTS_PER_REQUEST = 50;

    public CreateBatchRequest {
        productType = productType == null ? DEFAULT_PRODUCT_TYPE : productType;
        if (!PRODUCT_TYPE.matcher(productType).matches()) {
            throw new IllegalArgumentException("productType must match ^[A-Z0-9_-]{2,32}$");
        }
        if (componentBatchIds != null) {
            if (componentBatchIds.isEmpty()
                    || componentBatchIds.size() > MAX_COMPONENTS_PER_REQUEST) {
                throw new IllegalArgumentException(
                        "componentBatchIds must contain between 1 and 50 values");
            }
            List<String> normalized = new ArrayList<>(componentBatchIds.size());
            Set<String> seen = new HashSet<>();
            for (String componentBatchId : componentBatchIds) {
                if (componentBatchId == null || !BYTES32.matcher(componentBatchId).matches()) {
                    throw new IllegalArgumentException("componentBatchIds must be bytes32 hex values");
                }
                String value = componentBatchId.toLowerCase(Locale.ROOT);
                if (!seen.add(value)) {
                    throw new IllegalArgumentException("componentBatchIds must be unique");
                }
                normalized.add(value);
            }
            componentBatchIds = List.copyOf(normalized);
        }
        if (dppMetadata != null) {
            validateDppMetadata(dppMetadata);
        }
    }

    private static void validateDppMetadata(JsonNode dppMetadata) {
        if (!dppMetadata.isObject()) {
            throw new IllegalArgumentException("dppMetadata must be a JSON object");
        }
        JsonNode schemaVersion = dppMetadata.get("dppSchemaVersion");
        if (schemaVersion == null
                || !schemaVersion.isIntegralNumber()
                || !"1".equals(schemaVersion.asText())) {
            throw new IllegalArgumentException("dppMetadata.dppSchemaVersion must be 1");
        }
        requireText(dppMetadata, "standard", "dppMetadata.standard");

        JsonNode product = dppMetadata.get("product");
        requireObject(product, "dppMetadata.product");
        String dppProductType = requireText(product, "productType", "dppMetadata.product.productType");
        if (!PRODUCT_TYPE.matcher(dppProductType).matches()) {
            throw new IllegalArgumentException(
                    "dppMetadata.product.productType must match ^[A-Z0-9_-]{2,32}$");
        }
        requireText(product, "name", "dppMetadata.product.name");

        JsonNode economicOperator = dppMetadata.get("economicOperator");
        requireObject(economicOperator, "dppMetadata.economicOperator");
        requireText(economicOperator, "manufacturer", "dppMetadata.economicOperator.manufacturer");
        requireText(economicOperator, "countryCode", "dppMetadata.economicOperator.countryCode");
    }

    private static void requireObject(JsonNode value, String field) {
        if (value == null || !value.isObject()) {
            throw new IllegalArgumentException(field + " must be a JSON object");
        }
    }

    private static String requireText(JsonNode parent, String name, String field) {
        JsonNode value = parent.get(name);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException(field + " must be a string");
        }
        return value.textValue();
    }

    /**
     * Stable fingerprint of the accepted request, used for Idempotency-Key conflict detection.
     * The default request maps to {@code null}, retaining the pre-DEC-18 empty-request hash for
     * both an absent body and an empty object.
     */
    public String requestFingerprint() {
        if (DEFAULT_PRODUCT_TYPE.equals(productType)
                && componentBatchIds == null
                && dppMetadata == null) {
            return null;
        }
        StringBuilder fingerprint = new StringBuilder("{\"productType\":\"")
                .append(productType)
                .append("\",\"componentBatchIds\":");
        if (componentBatchIds == null) {
            fingerprint.append("null");
        } else {
            fingerprint.append('[');
            for (int index = 0; index < componentBatchIds.size(); index++) {
                if (index > 0) {
                    fingerprint.append(',');
                }
                fingerprint.append('"').append(componentBatchIds.get(index)).append('"');
            }
            fingerprint.append(']');
        }
        fingerprint.append(",\"dppMetadata\":")
                .append(dppMetadata == null ? "null" : dppMetadata.toString())
                .append('}');
        return fingerprint.toString();
    }
}
