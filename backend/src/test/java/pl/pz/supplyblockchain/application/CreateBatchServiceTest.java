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
import org.web3j.crypto.Hash;
import pl.pz.supplyblockchain.api.dto.CreateBatchRequest;
import pl.pz.supplyblockchain.application.ports.BatchIdempotency;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;

class CreateBatchServiceTest {

    private static final String OWNER = "0x90f79bf6eb2c4f870365e785982e1f101e93b906";
    private static final String KEY = "test-key-0001";
    private static final String EMPTY_HASH = Hash.sha3String("");

    private final CommandRepository commands = mock(CommandRepository.class);
    private final BatchNumberGenerator batchNumbers = mock(BatchNumberGenerator.class);
    private final RoleService roles = mock(RoleService.class);
    private final ChainProperties chainProperties = mock(ChainProperties.class);
    private CreateBatchService service;

    @BeforeEach
    void setUp() {
        when(chainProperties.deploymentId()).thenReturn(
                new DeploymentId(31337, "0x5fbdb2315678afecb367f032d93f642f64180aa3"));
        service = new CreateBatchService(
                commands,
                batchNumbers,
                roles,
                chainProperties,
                Clock.fixed(Instant.ofEpochSecond(1800000000L), ZoneOffset.UTC));
    }

    @Test
    void defaultBodyAndAbsentBodyReplayLegacyEmptyHash() {
        StageCommand command = command();
        existing(command, EMPTY_HASH);
        String defaultFingerprint = new CreateBatchRequest(null, null, null).requestFingerprint();

        assertThat(defaultFingerprint).isNull();
        assertThat(service.create(OWNER, KEY, null)).isSameAs(command);
        assertThat(service.create(OWNER, KEY, defaultFingerprint)).isSameAs(command);
        verify(commands, never()).saveNewCreateBatch(any());
    }

    @Test
    void changedBodyDoesNotReplayLegacyOrNewEmptyRequest() {
        existing(command(), EMPTY_HASH);
        String batteryFingerprint = new CreateBatchRequest("BATTERY", null, null).requestFingerprint();

        assertThatThrownBy(() -> service.create(OWNER, KEY, batteryFingerprint))
                .isInstanceOf(DomainException.class)
                .satisfies(error -> assertThat(((DomainException) error).code())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));
        verify(commands, never()).saveNewCreateBatch(any());
    }

    @Test
    void nonDefaultRequestReplaysOnlyAnIdenticalFingerprint() {
        String batteryFingerprint = new CreateBatchRequest("BATTERY", null, null).requestFingerprint();
        StageCommand command = command();
        existing(command, Hash.sha3String(batteryFingerprint));

        assertThat(service.create(OWNER, KEY, batteryFingerprint)).isSameAs(command);
        assertThatThrownBy(() -> service.create(
                OWNER, KEY, new CreateBatchRequest("SCREWS", null, null).requestFingerprint()))
                .isInstanceOf(DomainException.class)
                .satisfies(error -> assertThat(((DomainException) error).code())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));
        verify(commands, never()).saveNewCreateBatch(any());
    }

    private void existing(StageCommand command, String requestHash) {
        when(commands.findCreateBatchByIdempotency(any(), any(), any()))
                .thenReturn(Optional.of(new BatchIdempotency(command, requestHash)));
    }

    private static StageCommand command() {
        Instant createdAt = Instant.ofEpochSecond(1800000000L);
        return new StageCommand(
                UUID.randomUUID(),
                CommandType.CREATE_BATCH,
                OWNER,
                "0x" + "ab".repeat(32),
                "B-2026-0001",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                CommandStatus.ACCEPTED,
                null,
                null,
                null,
                null,
                null,
                createdAt,
                createdAt);
    }
}
