package pl.pz.supplyblockchain.infrastructure.blockchain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.web3j.crypto.Credentials;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameterName;
import org.web3j.protocol.core.methods.response.EthSendTransaction;
import org.web3j.protocol.core.methods.response.EthTransaction;
import org.web3j.protocol.core.methods.response.TransactionReceipt;
import org.web3j.protocol.http.HttpService;
import pl.pz.supplyblockchain.application.ports.Eip1559Transaction;
import pl.pz.supplyblockchain.application.ports.SignedTransaction;

/**
 * Opt-in proof that Anvil accepts the signed bytes as an EIP-1559 transaction. It runs only when
 * {@code TEST_RPC_URL} points at a development node with the first Anvil account unlocked/funded.
 */
@EnabledIfEnvironmentVariable(named = "TEST_RPC_URL", matches = ".+")
class Eip1559TransactionSignerAnvilIT {

    private static final String ANVIL_ACCOUNT_0_PRIVATE_KEY =
            "0xac0974bec39a17e36ba4a6b4d238ff944bacb478cbed5efcae784d7bf4f2ff80";

    private final Eip1559TransactionSigner signer = new Eip1559TransactionSigner();

    @Test
    void anvilAcceptsTheSignedTransactionAsEip1559() throws Exception {
        Web3j web3j = Web3j.build(new HttpService(System.getenv("TEST_RPC_URL")));
        try {
            Credentials credentials = Credentials.create(ANVIL_ACCOUNT_0_PRIVATE_KEY);
            long chainId = web3j.ethChainId().send().getChainId().longValueExact();
            BigInteger nonce = web3j
                    .ethGetTransactionCount(credentials.getAddress(), DefaultBlockParameterName.PENDING)
                    .send()
                    .getTransactionCount();
            BigInteger baseFee = web3j.ethGetBlockByNumber(DefaultBlockParameterName.LATEST, false)
                    .send()
                    .getBlock()
                    .getBaseFeePerGas();
            BigInteger priorityFee = BigInteger.valueOf(1_000_000_000L);
            BigInteger maxFee = baseFee.multiply(BigInteger.TWO).add(priorityFee);

            SignedTransaction signed = signer.sign(new Eip1559Transaction(
                    chainId,
                    nonce,
                    BigInteger.valueOf(21_000),
                    priorityFee,
                    maxFee,
                    credentials.getAddress(),
                    BigInteger.ZERO,
                    "0x"), credentials);

            EthSendTransaction sent = web3j.ethSendRawTransaction(signed.rawTransaction()).send();
            assertThat(sent.hasError()).as("send error: %s", sent.getError()).isFalse();
            assertThat(sent.getTransactionHash()).isEqualToIgnoringCase(signed.transactionHash());

            TransactionReceipt receipt = awaitReceipt(web3j, sent.getTransactionHash());
            assertThat(receipt.isStatusOK()).isTrue();

            EthTransaction mined = web3j.ethGetTransactionByHash(sent.getTransactionHash()).send();
            assertThat(mined.getTransaction()).isPresent();
            assertThat(mined.getTransaction().orElseThrow().getType()).isEqualTo("0x2");
        } finally {
            web3j.shutdown();
        }
    }

    private static TransactionReceipt awaitReceipt(Web3j web3j, String hash) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            var response = web3j.ethGetTransactionReceipt(hash).send();
            if (response.getTransactionReceipt().isPresent()) {
                return response.getTransactionReceipt().orElseThrow();
            }
            Thread.sleep(200);
        }
        throw new AssertionError("transaction " + hash + " was not mined in time");
    }
}
