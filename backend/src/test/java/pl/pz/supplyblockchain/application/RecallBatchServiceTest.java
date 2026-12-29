package pl.pz.supplyblockchain.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.web3j.crypto.Hash;
import pl.pz.supplyblockchain.application.ports.BatchIdempotency;
import pl.pz.supplyblockchain.application.ports.BatchProjection;
import pl.pz.supplyblockchain.application.ports.BatchProjectionRepository;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.DuplicateCommandException;
import pl.pz.supplyblockchain.application.ports.NewCreateBatchCommand;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;

class RecallBatchServiceTest {

    private static final String OWNER = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private static final String KEY = "recall-key-0001";
    private static final String BATCH = "0x" + "aa".repeat(32);
    private static final String HASH = "0x" + "AB".repeat(32);
    private static final String CID = "bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi";
    private static final DeploymentId DEPLOYMENT = new DeploymentId(
            31337, "0x5fbdb2315678afecb367f032d93f642f64180aa3");

    private final CommandRepository commands = mock(CommandRepository.class);
    private final BatchProjectionRepository projections = mock(BatchProjectionRepository.class);
    private final RoleService roles = mock(RoleService.class);
    private final ChainProperties chainProperties = mock(ChainProperties.class);
    private RecallBatchService service;

    @BeforeEach
    void setUp() {
        when(chainProperties.deploymentId()).thenReturn(DEPLOYMENT);
        service = new RecallBatchService(
                commands, projections, roles, chainProperties,
                Clock.fixed(Instant.ofEpochSecond(1800000000L), ZoneOffset.UTC));
        when(projections.findByBatchId(DEPLOYMENT, BATCH)).thenReturn(Optional.of(projection(false, false)));
        when(commands.findByIdempotency(DEPLOYMENT, OWNER, KEY)).thenReturn(Optional.empty());
        org.mockito.Mockito.lenient().when(commands.saveNewCreateBatch(any())).thenAnswer(i -> i.<NewCreateBatchCommand>getArgument(0).command());
    }

    @Test
    void createsRecallCommandAllowedForCompletedBatchAndNormalizesHash() {
        when(projections.findByBatchId(DEPLOYMENT, BATCH)).thenReturn(Optional.of(projection(true, false)));

        StageCommand command = service.recall(OWNER, KEY, BATCH, HASH, CID);

        verify(roles).requireOperatorOrQaInspector(OWNER);
        ArgumentCaptor<NewCreateBatchCommand> captor = ArgumentCaptor.forClass(NewCreateBatchCommand.class);
        verify(commands).saveNewCreateBatch(captor.capture());
        NewCreateBatchCommand saved = captor.getValue();
        assertThat(command.type()).isEqualTo(CommandType.RECALL_BATCH);
        assertThat(command.status()).isEqualTo(CommandStatus.ACCEPTED);
        assertThat(command.batchId()).isEqualTo(BATCH);
        assertThat(command.batchNumber()).isEqualTo("B-2026-0005");
        assertThat(command.reportHash()).isEqualTo(HASH.toLowerCase());
        assertThat(command.cid()).isEqualTo(CID);
        assertThat(saved.reportJson()).contains(HASH.toLowerCase(), CID);
        assertThat(saved.requestHash()).hasSize(66);
    }

    @Test
    void rejectsUnknownInvalidAndAlreadyRecalledBatch() {
        assertCode(() -> service.recall(OWNER, KEY, "0x" + "dd".repeat(32), HASH, CID),
                ErrorCode.NOT_FOUND);
        assertCode(() -> service.recall(OWNER, KEY, BATCH, "0x1234", CID),
                ErrorCode.SCHEMA_VIOLATION);
        assertCode(() -> service.recall(OWNER, KEY, BATCH, HASH, " "),
                ErrorCode.SCHEMA_VIOLATION);
        assertCode(() -> service.recall(OWNER, KEY, BATCH, HASH, "https://ipfs.io/ipfs/bafy"),
                ErrorCode.SCHEMA_VIOLATION);
        assertCode(() -> service.recall(OWNER, KEY, BATCH, HASH, "not-a-cid"),
                ErrorCode.SCHEMA_VIOLATION);
        when(projections.findByBatchId(DEPLOYMENT, BATCH)).thenReturn(Optional.of(projection(false, true)));
        assertCode(() -> service.recall(OWNER, KEY, BATCH, HASH, CID),
                ErrorCode.IDEMPOTENCY_CONFLICT);
        verify(commands, never()).saveNewCreateBatch(any());
    }

    @Test
    void replaysSameKeyAndBodyAndRejectsDifferentBodyOrType() {
        StageCommand existing = new StageCommand(
                UUID.randomUUID(), CommandType.RECALL_BATCH, OWNER, BATCH, "B-2026-0005",
                null, null, null, HASH.toLowerCase(), null, null, null,
                CommandStatus.ACCEPTED, null, CID, null, null, null,
                Instant.ofEpochSecond(1800000000L), Instant.ofEpochSecond(1800000000L));
        String requestHash = Hash.sha3String(
                "RECALL_BATCH|" + BATCH + "|" + HASH.toLowerCase() + "|" + CID);
        when(commands.findByIdempotency(DEPLOYMENT, OWNER, KEY))
                .thenReturn(Optional.of(new BatchIdempotency(existing, requestHash)));

        assertThat(service.recall(OWNER, KEY, BATCH, HASH, CID)).isSameAs(existing);
        assertCode(() -> service.recall(OWNER, KEY, BATCH, "0x" + "11".repeat(32), CID),
                ErrorCode.IDEMPOTENCY_CONFLICT);
        verify(commands, never()).saveNewCreateBatch(any());
    }

    @Test
    void concurrentDuplicateResolvesToStoredCommand() {
        StageCommand existing = new StageCommand(
                UUID.randomUUID(), CommandType.RECALL_BATCH, OWNER, BATCH, "B-2026-0005",
                null, null, null, HASH.toLowerCase(), null, null, null,
                CommandStatus.ACCEPTED, null, CID, null, null, null,
                Instant.ofEpochSecond(1800000000L), Instant.ofEpochSecond(1800000000L));
        String requestHash = Hash.sha3String(
                "RECALL_BATCH|" + BATCH + "|" + HASH.toLowerCase() + "|" + CID);
        org.mockito.Mockito.doThrow(new DuplicateCommandException("duplicate", null))
                .when(commands).saveNewCreateBatch(any());
        when(commands.findByIdempotency(DEPLOYMENT, OWNER, KEY))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new BatchIdempotency(existing, requestHash)));

        assertThat(service.recall(OWNER, KEY, BATCH, HASH, CID)).isSameAs(existing);
    }

    private void assertCode(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(code));
    }

    private static BatchProjection projection(boolean completed, boolean recalled) {
        return new BatchProjection(
                BATCH, "B-2026-0005", completed ? 5 : 2, completed, "BATTERY", null, null,
                0, 0, recalled, recalled ? HASH.toLowerCase() : null,
                recalled ? CID : null, null, null, null, 1, false);
    }
}
