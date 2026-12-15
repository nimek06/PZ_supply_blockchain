package pl.pz.supplyblockchain.infrastructure.blockchain;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Component;
import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.datatypes.DynamicBytes;
import org.web3j.abi.datatypes.Function;
import org.web3j.abi.datatypes.Type;
import org.web3j.abi.datatypes.Utf8String;
import org.web3j.abi.datatypes.generated.Uint256;
import org.web3j.abi.datatypes.generated.Uint32;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.ports.TransitCheckpointCall;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;

@Component
public class RecordTransitCheckpointCallEncoder {

    private static final int SIGNATURE_LENGTH = 65;

    public String encode(TransitCheckpointCall call) {
        if (call.stageId() < 0 || call.stageId() > 4) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "stageId must be between 0 and 4");
        }
        if (call.deadline() < 0) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "deadline must not be negative");
        }
        if (call.ipfsCid() == null || call.ipfsCid().isBlank()) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, "ipfsCid is required");
        }
        byte[] signature = signature(call.stationSignature());
        List<Type> inputs = List.of(
                Bytes32Support.bytes32(call.batchId(), "batchId"),
                new Uint32(BigInteger.valueOf(call.stageId())),
                Bytes32Support.bytes32(call.reportHash(), "reportHash"),
                new Uint256(BigInteger.valueOf(call.deadline())),
                new Utf8String(call.ipfsCid()),
                new DynamicBytes(signature));
        return FunctionEncoder.encode(new Function(
                "recordTransitCheckpoint", inputs, Collections.emptyList()));
    }

    private static byte[] signature(String value) {
        if (value == null) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "stationSignature is required");
        }
        byte[] bytes;
        try {
            bytes = Numeric.hexStringToByteArray(value);
        } catch (RuntimeException exception) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "stationSignature must be 65 bytes");
        }
        if (bytes.length != SIGNATURE_LENGTH) {
            throw new DomainException(
                    ErrorCode.SCHEMA_VIOLATION, "stationSignature must be 65 bytes");
        }
        return bytes;
    }
}
