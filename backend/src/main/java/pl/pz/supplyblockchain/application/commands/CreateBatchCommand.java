package pl.pz.supplyblockchain.application.commands;

import java.util.List;
import tools.jackson.databind.JsonNode;

public record CreateBatchCommand(
        String productType,
        List<String> componentBatchIds,
        JsonNode dppMetadata,
        String requestFingerprint) {

    public static final String DEFAULT_PRODUCT_TYPE = "EBIKE";

    public static CreateBatchCommand empty() {
        return new CreateBatchCommand(DEFAULT_PRODUCT_TYPE, null, null, null);
    }
}
