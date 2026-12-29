package pl.pz.supplyblockchain.infrastructure.blockchain;

import java.util.ArrayList;
import java.util.List;
import org.web3j.abi.datatypes.generated.Bytes32;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;

final class Bytes32Support {

    private Bytes32Support() {
    }

    static Bytes32 bytes32(String value, String field) {
        if (value == null) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, field + " is required");
        }
        byte[] bytes;
        try {
            bytes = Numeric.hexStringToByteArray(value);
        } catch (RuntimeException exception) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, field + " must be bytes32");
        }
        if (bytes.length != 32) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, field + " must be bytes32");
        }
        return new Bytes32(bytes);
    }

    static Bytes32 optionalBytes32(String value, String field) {
        if (value == null || Numeric.cleanHexPrefix(value).isEmpty()) {
            return new Bytes32(new byte[32]);
        }
        return bytes32(value, field);
    }

    static List<Bytes32> bytes32List(List<String> values, String field) {
        if (values == null) {
            return List.of();
        }
        List<Bytes32> result = new ArrayList<>(values.size());
        for (String value : values) {
            result.add(bytes32(value, field));
        }
        return result;
    }
}
