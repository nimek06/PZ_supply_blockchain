package pl.pz.supplyblockchain.infrastructure.blockchain;

import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Component;
import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.datatypes.DynamicArray;
import org.web3j.abi.datatypes.Function;
import org.web3j.abi.datatypes.Type;
import org.web3j.abi.datatypes.generated.Bytes32;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;

@Component
public class LinkComponentsCallEncoder {

    public String encode(String batchId, List<String> componentBatchIds) {
        if (componentBatchIds == null || componentBatchIds.isEmpty()
                || componentBatchIds.size() > 50) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION,
                    "componentBatchIds must contain between 1 and 50 values");
        }
        List<Bytes32> components = Bytes32Support.bytes32List(
                componentBatchIds, "componentBatchIds");
        List<Type> inputs = List.of(
                Bytes32Support.bytes32(batchId, "batchId"),
                new DynamicArray<>(Bytes32.class, components));
        return FunctionEncoder.encode(new Function(
                "linkBatchComponents", inputs, Collections.emptyList()));
    }
}
