package pl.pz.supplyblockchain.infrastructure.blockchain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.web3j.crypto.Hash;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.ports.CreateBatchCall;
import pl.pz.supplyblockchain.application.ports.TransitCheckpointCall;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;

class Dec18CallEncodersTest {

    private static final String BATCH = "0x" + "aa".repeat(32);
    private static final String HASH = "0x" + "bb".repeat(32);
    private static final String CID = "bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi";
    private static final String SIGNATURE = "0x" + "11".repeat(65);
    private static final String COMPONENT_A = "0x" + "cc".repeat(32);
    private static final String COMPONENT_B = "0x" + "dd".repeat(32);

    @Test
    void createBatchWithMetadataUsesExpectedSelectorAndZeroDppDefaults() {
        CreateBatchCallEncoder encoder = new CreateBatchCallEncoder();
        String withDpp = encoder.encode(new CreateBatchCall(
                "B-2026-0006", "EBIKE", List.of(COMPONENT_A, COMPONENT_B), HASH, CID));
        String withoutDpp = encoder.encode(new CreateBatchCall(
                "B-2026-0006", "EBIKE", List.of(COMPONENT_A), null, null));

        assertThat(withDpp).startsWith(expectedSelector(
                "createBatchWithMetadata(string,string,bytes32[],bytes32,string)"));
        assertThat(withoutDpp).startsWith(expectedSelector(
                "createBatchWithMetadata(string,string,bytes32[],bytes32,string)"));
        assertThat(withDpp).isNotEqualTo(withoutDpp);
    }

    @Test
    void linkComponentsUsesExpectedSelectorAndRejectsEmptyOrOversizedLists() {
        LinkComponentsCallEncoder encoder = new LinkComponentsCallEncoder();
        String calldata = encoder.encode(BATCH, List.of(COMPONENT_A, COMPONENT_B));

        assertThat(calldata).startsWith(expectedSelector("linkBatchComponents(bytes32,bytes32[])"));
        assertThatThrownBy(() -> encoder.encode(BATCH, List.of()))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(ErrorCode.SCHEMA_VIOLATION));
        assertThatThrownBy(() -> encoder.encode(BATCH, java.util.Collections.nCopies(51, COMPONENT_A)))
                .isInstanceOf(DomainException.class);
    }

    @Test
    void recallBatchUsesExpectedSelectorAndValidatesCidLength() {
        RecallBatchCallEncoder encoder = new RecallBatchCallEncoder();
        String calldata = encoder.encode(BATCH, HASH, CID);

        assertThat(calldata).startsWith(expectedSelector("recallBatch(bytes32,bytes32,string)"));
        assertThatThrownBy(() -> encoder.encode(BATCH, HASH, ""))
                .isInstanceOf(DomainException.class);
    }

    @Test
    void transitCheckpointUsesExpectedSelectorAndValidatesSignatureAndStage() {
        RecordTransitCheckpointCallEncoder encoder = new RecordTransitCheckpointCallEncoder();
        String calldata = encoder.encode(new TransitCheckpointCall(
                BATCH, 4, HASH, 1800000600L, CID, SIGNATURE));

        assertThat(calldata).startsWith(expectedSelector(
                "recordTransitCheckpoint(bytes32,uint32,bytes32,uint256,string,bytes)"));
        assertThatThrownBy(() -> encoder.encode(new TransitCheckpointCall(
                BATCH, 5, HASH, 1800000600L, CID, SIGNATURE)))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> encoder.encode(new TransitCheckpointCall(
                BATCH, 0, HASH, 1800000600L, CID, "0x12")))
                .isInstanceOf(DomainException.class);
    }

    private static String expectedSelector(String signature) {
        return Numeric.toHexString(
                Hash.sha3(signature.getBytes(StandardCharsets.UTF_8))).substring(0, 10);
    }
}
