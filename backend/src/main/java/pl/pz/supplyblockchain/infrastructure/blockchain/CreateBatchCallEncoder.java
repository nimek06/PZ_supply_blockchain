package pl.pz.supplyblockchain.infrastructure.blockchain;

import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.datatypes.DynamicArray;
import org.web3j.abi.datatypes.Function;
import org.web3j.abi.datatypes.Type;
import org.web3j.abi.datatypes.Utf8String;
import org.web3j.abi.datatypes.generated.Bytes32;
import pl.pz.supplyblockchain.application.ports.CreateBatchCall;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;

@Component
public class CreateBatchCallEncoder {

    private static final Pattern PRODUCT_TYPE = Pattern.compile("^[A-Z0-9_-]{2,32}$");

    public String encode(String batchNumber) {
        if (batchNumber == null || batchNumber.isBlank()) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, "batchNumber is required");
        }
        Function function = new Function(
                "createBatch", List.of(new Utf8String(batchNumber)), Collections.emptyList());
        return FunctionEncoder.encode(function);
    }

    public String encode(CreateBatchCall call) {
        if (call.batchNumber() == null || call.batchNumber().isBlank()) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, "batchNumber is required");
        }
        String productType = call.productType() == null ? "EBIKE" : call.productType();
        if (!PRODUCT_TYPE.matcher(productType).matches()) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "productType must match ^[A-Z0-9_-]{2,32}$");
        }
        List<String> components = call.componentBatchIds() == null
                ? List.of()
                : call.componentBatchIds();
        if (components.size() > 50) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "componentBatchIds must contain at most 50 values");
        }
        List<Bytes32> encodedComponents = Bytes32Support.bytes32List(
                components, "componentBatchIds");
        DynamicArray<Bytes32> componentArray =
                new DynamicArray<>(Bytes32.class, encodedComponents);
        List<Type> inputs = List.of(
                new Utf8String(call.batchNumber()),
                new Utf8String(productType),
                componentArray,
                Bytes32Support.optionalBytes32(call.dppMetadataHash(), "dppMetadataHash"),
                new Utf8String(call.dppIpfsCid() == null ? "" : call.dppIpfsCid()));
        Function function = new Function(
                "createBatchWithMetadata", inputs, Collections.emptyList());
        return FunctionEncoder.encode(function);
    }
}
