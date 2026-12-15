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
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.web3j.crypto.Hash;
import pl.pz.supplyblockchain.api.dto.CreateBatchRequest;
import pl.pz.supplyblockchain.application.commands.CreateBatchCommand;
import pl.pz.supplyblockchain.application.ports.BatchIdempotency;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.NewCreateBatchCommand;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.BatchNumber;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;
import pl.pz.supplyblockchain.infrastructure.json.JcsDocumentCanonicalizer;
import tools.jackson.databind.json.JsonMapper;

class CreateBatchServiceTest {

    private static final String OWNER = "0x90f79bf6eb2c4f870365e785982e1f101e93b906";
    private static final String KEY = "test-key-0001";
    private static final String EMPTY_HASH = Hash.sha3String("");

    private final CommandRepository commands = mock(CommandRepository.class);
    private final BatchNumberGenerator batchNumbers = mock(BatchNumberGenerator.class);
    private final RoleService roles = mock(RoleService.class);
    private final ChainProperties chainProperties = mock(ChainProperties.class);
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final JcsDocumentCanonicalizer canonicalizer = new JcsDocumentCanonicalizer(mapper);
    private CreateBatchService service;

    @BeforeEach
    void setUp() {
        when(chainProperties.deploymentId()).thenReturn(
                new DeploymentId(31337, "0x5fbdb2315678afecb367f032d93f642f64180aa3"));
        when(batchNumbers.next(any())).thenReturn(new BatchNumber("B-2026-0001"));
        service = new CreateBatchService(
                commands,
                batchNumbers,
                roles,
                chainProperties,
                canonicalizer,
                Clock.fixed(Instant.ofEpochSecond(1800000000L), ZoneOffset.UTC));
    }

    @Test
    void defaultBodyAndAbsentBodyReplayLegacyEmptyHash() {
        StageCommand command = command();
        existing(command, EMPTY_HASH);

        assertThat(command(CreateBatchCommand.empty())).isSameAs(command);
        assertThat(command(fromRequest(new CreateBatchRequest(null, null, null)))).isSameAs(command);
        verify(commands, never()).saveNewCreateBatch(any());
    }

    @Test
    void changedBodyDoesNotReplayLegacyOrNewEmptyRequest() {
        existing(command(), EMPTY_HASH);

        assertThatThrownBy(() -> service.create(
                OWNER, KEY, fromRequest(new CreateBatchRequest("BATTERY", null, null))))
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

        CreateBatchCommand battery = new CreateBatchCommand("BATTERY", null, null, batteryFingerprint);
        assertThat(service.create(OWNER, KEY, battery)).isSameAs(command);
        assertThatThrownBy(() -> service.create(
                OWNER, KEY, fromRequest(new CreateBatchRequest("SCREWS", null, null))))
                .isInstanceOf(DomainException.class)
                .satisfies(error -> assertThat(((DomainException) error).code())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));
        verify(commands, never()).saveNewCreateBatch(any());
    }

    @Test
    void storesCanonicalDppBytesHashAndPayload() throws Exception {
        when(commands.findByIdempotency(any(), any(), any())).thenReturn(Optional.empty());
        when(commands.saveNewCreateBatch(any())).thenAnswer(invocation -> {
            NewCreateBatchCommand saved = invocation.getArgument(0);
            return saved.command();
        });
        var metadata = mapper.readTree("""
                {"dppSchemaVersion":1,"standard":"EU-ESPR-2024-1781-DEMO",
                 "product":{"productType":"EBIKE","name":"CityPro"},
                 "economicOperator":{"manufacturer":"Demo","countryCode":"PL"}}
                """);

        service.create(OWNER, KEY, new CreateBatchCommand(
                "EBIKE", List.of("0x" + "ab".repeat(32)), metadata,
                new CreateBatchRequest("EBIKE", List.of("0x" + "ab".repeat(32)), metadata)
                        .requestFingerprint()));

        ArgumentCaptor<NewCreateBatchCommand> captor =
                ArgumentCaptor.forClass(NewCreateBatchCommand.class);
        verify(commands).saveNewCreateBatch(captor.capture());
        NewCreateBatchCommand saved = captor.getValue();
        assertThat(saved.canonicalJcs()).isNotEmpty();
        assertThat(saved.command().reportHash())
                .isEqualTo(canonicalizer.canonicalize(metadata).reportHash());
        assertThat(saved.reportJson())
                .contains("\"productType\":\"EBIKE\"")
                .contains("0x" + "ab".repeat(32));
    }

    private StageCommand command(CreateBatchCommand request) {
        return service.create(OWNER, KEY, request);
    }

    private static CreateBatchCommand fromRequest(CreateBatchRequest request) {
        return new CreateBatchCommand(
                request.productType(),
                request.componentBatchIds(),
                request.dppMetadata(),
                request.requestFingerprint());
    }

    private void existing(StageCommand command, String requestHash) {
        when(commands.findByIdempotency(any(), any(), any()))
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
