package pl.pz.supplyblockchain.infrastructure.blockchain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.ECKeyPair;
import org.web3j.crypto.Hash;
import org.web3j.crypto.RawTransaction;
import org.web3j.crypto.TransactionDecoder;
import org.web3j.crypto.transaction.type.Transaction1559;
import org.web3j.crypto.transaction.type.TransactionType;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.ports.Eip1559Transaction;
import pl.pz.supplyblockchain.application.ports.SignedTransaction;

class Eip1559TransactionSignerTest {

    private static final String TO = "0x5fbdb2315678afecb367f032d93f642f64180aa3";
    private static final String DATA = "0x12345678";

    private final Eip1559TransactionSigner signer = new Eip1559TransactionSigner();

    @Test
    void signsEip1559Transaction() {
        Credentials credentials = Credentials.create(ECKeyPair.create(BigInteger.valueOf(1)));
        Eip1559Transaction transaction = new Eip1559Transaction(
                31337,
                BigInteger.ZERO,
                BigInteger.valueOf(100_000),
                BigInteger.valueOf(1_000_000_000),
                BigInteger.valueOf(2_000_000_000),
                TO,
                BigInteger.ZERO,
                DATA);

        SignedTransaction signed = signer.sign(transaction, credentials);

        assertThat(Numeric.cleanHexPrefix(signed.rawTransaction())).startsWith("02");
        assertThat(signed.transactionHash()).isEqualTo(
                Numeric.toHexString(Hash.sha3(Numeric.hexStringToByteArray(signed.rawTransaction()))));
    }

    @Test
    void encodesEip1559FieldsInTheRightOrder() {
        Credentials credentials = Credentials.create(ECKeyPair.create(BigInteger.valueOf(1)));
        Eip1559Transaction transaction = new Eip1559Transaction(
                31337,
                BigInteger.valueOf(7),
                BigInteger.valueOf(210_000),
                BigInteger.valueOf(30_000_000_000L),
                BigInteger.valueOf(45_000_000_000L),
                TO,
                BigInteger.valueOf(42),
                DATA);

        SignedTransaction signed = signer.sign(transaction, credentials);

        RawTransaction decoded = TransactionDecoder.decode(signed.rawTransaction());
        assertThat(decoded.getType()).isEqualTo(TransactionType.EIP1559);
        assertThat(decoded.getTransaction()).isInstanceOf(Transaction1559.class);
        Transaction1559 typed = (Transaction1559) decoded.getTransaction();
        assertThat(typed.getChainId()).isEqualTo(31337L);
        assertThat(typed.getNonce()).isEqualTo(BigInteger.valueOf(7));
        assertThat(typed.getGasLimit()).isEqualTo(BigInteger.valueOf(210_000));
        assertThat(typed.getMaxPriorityFeePerGas()).isEqualTo(BigInteger.valueOf(30_000_000_000L));
        assertThat(typed.getMaxFeePerGas()).isEqualTo(BigInteger.valueOf(45_000_000_000L));
        assertThat(typed.getTo()).isEqualTo(TO);
        assertThat(typed.getValue()).isEqualTo(BigInteger.valueOf(42));
        assertThat(Numeric.cleanHexPrefix(typed.getData())).isEqualTo(Numeric.cleanHexPrefix(DATA));
        assertThat(typed.getAccessList()).isEmpty();
    }
}
