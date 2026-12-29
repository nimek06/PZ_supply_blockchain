package pl.pz.supplyblockchain.infrastructure.blockchain;

import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Component;
import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.datatypes.Function;
import org.web3j.abi.datatypes.Type;
import org.web3j.abi.datatypes.Utf8String;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;

@Component
public class RecallBatchCallEncoder {

    public String encode(String batchId, String reasonHash, String reasonCid) {
        if (reasonCid == null || reasonCid.isBlank() || reasonCid.length() > 128) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "reasonCid must contain 1..128 characters");
        }
        List<Type> inputs = List.of(
                Bytes32Support.bytes32(batchId, "batchId"),
                Bytes32Support.bytes32(reasonHash, "reasonHash"),
                new Utf8String(reasonCid));
        return FunctionEncoder.encode(new Function(
                "recallBatch", inputs, Collections.emptyList()));
    }
}
