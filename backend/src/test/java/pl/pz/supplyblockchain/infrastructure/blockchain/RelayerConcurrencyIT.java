package pl.pz.supplyblockchain.infrastructure.blockchain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.Hash;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.ports.BatchState;
import pl.pz.supplyblockchain.application.ports.ChainReceipt;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.CommandSubmissionRepository;
import pl.pz.supplyblockchain.application.ports.RelayerChainGateway;
import pl.pz.supplyblockchain.application.ports.TransactionAttemptRepository;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.config.RelayerProperties;
import pl.pz.supplyblockchain.config.RelayerWorkerProperties;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.domain.TransactionAttempt;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class RelayerConcurrencyIT {

    private static final String CONTRACT = "0x5fbdb2315678afecb367f032d93f642f64180aa3";
    private static final String RELAYER_KEY =
            "0xac0974bec39a17e36ba4a6b4d238ff944bacb478cbed5efcae784d7bf4f2ff80";
    private static final String STATION = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final String SECOND_STATION = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private static final Instant NOW = Instant.ofEpochSecond(1800000000L);

    @Autowired
    private CommandRepository commands;

    @Autowired
    private CommandSubmissionRepository submissions;

    @Autowired
    private TransactionAttemptRepository attempts;

    @Autowired
    private ChainProperties chainProperties;

    @Autowired
    private RelayerProperties relayerProperties;

    @Autowired
    private RelayerWorkerProperties workerProperties;

    @Autowired
    private JdbcTemplate jdbc;

    private RelayerTransactionSender sender;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM qa_approvals");
        jdbc.update("DELETE FROM transaction_attempts");
        jdbc.update("DELETE FROM commands");

        AtomicInteger nonce = new AtomicInteger(7);
        // The RPC pending nonce advances after broadcast, not when it is read.
        RelayerChainGateway gateway = new RelayerChainGateway() {
            @Override
            public BigInteger pendingNonce(String address) {
                return BigInteger.valueOf(nonce.get());
            }

            @Override
            public BigInteger maxPriorityFeePerGas() {
                return BigInteger.valueOf(2_000_000_000L);
            }

            @Override
            public BigInteger latestBaseFeePerGas() {
                return BigInteger.valueOf(10_000_000_000L);
            }

            @Override
            public BigInteger estimateGas(String from, String to, String data) {
                return BigInteger.valueOf(100_000L);
            }

            @Override
            public String sendRawTransaction(String rawTransaction) {
                nonce.incrementAndGet();
                return Numeric.toHexString(Hash.sha3(Numeric.hexStringToByteArray(rawTransaction)));
            }

            @Override
            public Optional<ChainReceipt> findReceipt(String txHash) {
                return Optional.empty();
            }

            @Override
            public BatchState getBatch(String batchId) {
                return new BatchState(true, 0, false);
            }
        };

        sender = new RelayerTransactionSender(
                gateway,
                new Eip1559TransactionSigner(),
                new CreateBatchCallEncoder(),
                new CompleteStageCallEncoder(),
                submissions,
                attempts,
                chainProperties,
                relayerProperties,
                workerProperties,
                Credentials.create(RELAYER_KEY));
    }

    @Test
    void twoStationsSubmitDistinctNoncesAndHashesWithOneAttemptPerCommand() throws Exception {
        UUID first = insertReadyCommand("worker-1", 0, STATION);
        UUID second = insertReadyCommand("worker-2", 1, SECOND_STATION);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<TransactionAttempt>> results = new ArrayList<>();
            results.add(executor.submit(send(first, "worker-1", start)));
            results.add(executor.submit(send(second, "worker-2", start)));
            start.countDown();

            for (Future<TransactionAttempt> result : results) {
                assertThat(result.get().txHash()).isNotBlank();
            }
        } finally {
            executor.shutdownNow();
        }

        List<TransactionAttempt> stored = jdbc.query("""
                SELECT command_id, tx_nonce, tx_hash, signed_tx
                  FROM transaction_attempts
                 ORDER BY tx_nonce
                """, (resultSet, row) -> new TransactionAttempt(
                UUID.randomUUID(),
                resultSet.getObject("command_id", UUID.class),
                "",
                resultSet.getBigDecimal("tx_nonce"),
                resultSet.getString("tx_hash"),
                resultSet.getString("signed_tx"),
                "",
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                null, null, null, null, null, null));

        assertThat(stored).hasSize(2);
        assertThat(stored).extracting(attempt -> attempt.txNonce().intValue())
                .containsExactly(7, 8);
        assertThat(stored).extracting(TransactionAttempt::txHash).doesNotHaveDuplicates();
        assertThat(stored).extracting(TransactionAttempt::commandId)
                .containsExactlyInAnyOrder(first, second);
        for (TransactionAttempt attempt : stored) {
            assertThat(attempt.txHash()).isEqualTo(
                    Numeric.toHexString(Hash.sha3(Numeric.hexStringToByteArray(attempt.signedTx()))));
        }

        assertThat(commands.findById(first).orElseThrow().status().name()).isEqualTo("SUBMITTED");
        assertThat(commands.findById(second).orElseThrow().status().name()).isEqualTo("SUBMITTED");
        assertThat(attempts.findByCommandId(first)).hasSize(1);
        assertThat(attempts.findByCommandId(second)).hasSize(1);
    }

    private Callable<TransactionAttempt> send(UUID commandId, String owner, CountDownLatch start) {
        return () -> {
            start.await();
            StageCommand command = commands.findById(commandId).orElseThrow();
            return sender.send(command, "0x" + "11".repeat(65), null, owner, NOW);
        };
    }

    private UUID insertReadyCommand(String leaseOwner, int stageId, String station) {
        UUID id = UUID.randomUUID();
        String suffix = Integer.toHexString(stageId + 1);
        jdbc.update("""
                INSERT INTO commands (
                    id, chain_id, contract_address, type, owner_address, batch_id, stage_id,
                    station_address, station_certificate_id, report_hash, station_signature,
                    signed_payload_digest, deadline, qa_passed, status, lease_owner, lease_until,
                    version, created_at, updated_at)
                VALUES (?, 31337, ?, 'STAGE', ?, ?, ?, ?, ?, ?, '0xsig', ?, 1800000600,
                        TRUE, 'READY_TO_SUBMIT', ?, ?, 0, ?, ?)
                """,
                id,
                CONTRACT,
                station,
                "0x" + suffix.repeat(64),
                stageId,
                station,
                "0x" + suffix.repeat(64),
                "0x" + suffix.repeat(64),
                "0x" + suffix.repeat(64),
                leaseOwner,
                Timestamp.from(NOW.plusSeconds(30)),
                Timestamp.from(NOW.minusSeconds(10)),
                Timestamp.from(NOW.minusSeconds(10)));
        jdbc.update("UPDATE commands SET cid = ? WHERE id = ?", "bafyconcurrent" + suffix, id);
        return id;
    }
}
