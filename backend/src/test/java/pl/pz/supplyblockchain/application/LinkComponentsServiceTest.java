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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import pl.pz.supplyblockchain.application.ports.BatchGenealogyRepository;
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

class LinkComponentsServiceTest {

    private static final String OWNER = "0x90f79bf6eb2c4f870365e785982e1f101e93b906";
    private static final String KEY = "link-key-0001";
    private static final String PARENT = "0x" + "aa".repeat(32);
    private static final String COMPONENT_A = "0x" + "bb".repeat(32);
    private static final String COMPONENT_B = "0x" + "cc".repeat(32);
    private static final DeploymentId DEPLOYMENT = new DeploymentId(
            31337, "0x5fbdb2315678afecb367f032d93f642f64180aa3");

    private final CommandRepository commands = mock(CommandRepository.class);
    private final BatchProjectionRepository projections = mock(BatchProjectionRepository.class);
    private final BatchGenealogyRepository genealogy = mock(BatchGenealogyRepository.class);
    private final RoleService roles = mock(RoleService.class);
    private final ChainProperties chainProperties = mock(ChainProperties.class);
    private LinkComponentsService service;

    @BeforeEach
    void setUp() {
        when(chainProperties.deploymentId()).thenReturn(DEPLOYMENT);
        service = new LinkComponentsService(
                commands, projections, genealogy, roles, chainProperties,
                Clock.fixed(Instant.ofEpochSecond(1800000000L), ZoneOffset.UTC));
        when(projections.findByBatchId(DEPLOYMENT, PARENT)).thenReturn(Optional.of(projection(PARENT, "B-2026-0006", false)));
        when(projections.findByBatchId(DEPLOYMENT, COMPONENT_A)).thenReturn(Optional.of(projection(COMPONENT_A, "B-2026-0001", true)));
        when(projections.findByBatchId(DEPLOYMENT, COMPONENT_B)).thenReturn(Optional.of(projection(COMPONENT_B, "B-2026-0002", true)));
        when(commands.findByIdempotency(DEPLOYMENT, OWNER, KEY)).thenReturn(Optional.empty());
        org.mockito.Mockito.lenient().when(commands.saveNewCreateBatch(any())).thenAnswer(i -> i.<NewCreateBatchCommand>getArgument(0).command());
    }

    @Test
    void createsIdempotentLinkCommandWithComponentPayload() {
        StageCommand command = service.link(OWNER, KEY, PARENT, List.of(COMPONENT_A, COMPONENT_B));

        verify(roles).requireOperator(OWNER);
        ArgumentCaptor<NewCreateBatchCommand> captor = ArgumentCaptor.forClass(NewCreateBatchCommand.class);
        verify(commands).saveNewCreateBatch(captor.capture());
        NewCreateBatchCommand saved = captor.getValue();
        assertThat(command.type()).isEqualTo(CommandType.LINK_COMPONENTS);
        assertThat(command.status()).isEqualTo(CommandStatus.ACCEPTED);
        assertThat(command.batchId()).isEqualTo(PARENT);
        assertThat(command.batchNumber()).isEqualTo("B-2026-0006");
        assertThat(command.stageId()).isNull();
        assertThat(saved.idempotencyKey()).isEqualTo(KEY);
        assertThat(saved.requestHash()).hasSize(66);
        assertThat(saved.reportJson()).contains(COMPONENT_A, COMPONENT_B);
    }

    @Test
    void acceptsExactlyFiftyComponents() {
        List<String> components = java.util.stream.IntStream.range(0, 50)
                .mapToObj(i -> "0x" + String.format("%064x", i + 1))
                .toList();
        for (String component : components) {
            when(projections.findByBatchId(DEPLOYMENT, component))
                    .thenReturn(Optional.of(projection(component, "B-2026-0001", true)));
        }

        service.link(OWNER, KEY, PARENT, components);
        verify(commands).saveNewCreateBatch(any());
    }

    @Test
    void rejectsFiftyOneEmptyDuplicateSelfOrMalformedComponents() {
        assertCode(() -> service.link(OWNER, KEY, PARENT, List.of()), ErrorCode.SCHEMA_VIOLATION);
        assertCode(() -> service.link(OWNER, KEY, PARENT, List.of(PARENT)), ErrorCode.SCHEMA_VIOLATION);
        assertCode(() -> service.link(OWNER, KEY, PARENT, List.of(COMPONENT_A, COMPONENT_A.toUpperCase())),
                ErrorCode.SCHEMA_VIOLATION);
        assertCode(() -> service.link(OWNER, KEY, PARENT, List.of("0x1234")), ErrorCode.SCHEMA_VIOLATION);
        List<String> tooMany = java.util.stream.IntStream.range(0, 51)
                .mapToObj(i -> "0x" + String.format("%064x", i + 1))
                .toList();
        assertCode(() -> service.link(OWNER, KEY, PARENT, tooMany), ErrorCode.SCHEMA_VIOLATION);
        verify(commands, never()).saveNewCreateBatch(any());
    }

    @Test
    void rejectsUnknownCompletedAlreadyLinkedAndCyclicLinks() {
        assertCode(() -> service.link(OWNER, KEY, "0x" + "dd".repeat(32), List.of(COMPONENT_A)),
                ErrorCode.NOT_FOUND);
        assertCode(() -> service.link(OWNER, KEY, PARENT, List.of("0x" + "ee".repeat(32))),
                ErrorCode.NOT_FOUND);
        when(projections.findByBatchId(DEPLOYMENT, PARENT))
                .thenReturn(Optional.of(projection(PARENT, "B-2026-0006", true)));
        assertCode(() -> service.link(OWNER, KEY, PARENT, List.of(COMPONENT_A)),
                ErrorCode.STAGE_ALREADY_COMPLETED);

        when(projections.findByBatchId(DEPLOYMENT, PARENT))
                .thenReturn(Optional.of(projection(PARENT, "B-2026-0006", false)));
        when(genealogy.isComponentLinked(DEPLOYMENT, PARENT, COMPONENT_A)).thenReturn(true);
        assertCode(() -> service.link(OWNER, KEY, PARENT, List.of(COMPONENT_A)),
                ErrorCode.IDEMPOTENCY_CONFLICT);

        when(genealogy.isComponentLinked(DEPLOYMENT, PARENT, COMPONENT_A)).thenReturn(false);
        when(genealogy.wouldCreateCycle(DEPLOYMENT, PARENT, COMPONENT_A)).thenReturn(true);
        assertCode(() -> service.link(OWNER, KEY, PARENT, List.of(COMPONENT_A)),
                ErrorCode.SCHEMA_VIOLATION);
        verify(commands, never()).saveNewCreateBatch(any());
    }

    @Test
    void replaysSameKeyAndBodyAndRejectsDifferentBodyOrType() {
        StageCommand existing = new StageCommand(
                java.util.UUID.randomUUID(), CommandType.LINK_COMPONENTS, OWNER, PARENT,
                "B-2026-0006", null, null, null, null, null, null, null,
                CommandStatus.ACCEPTED, null, null, null, null, null,
                Instant.ofEpochSecond(1800000000L), Instant.ofEpochSecond(1800000000L));
        String requestHash = org.web3j.crypto.Hash.sha3String(
                "LINK_COMPONENTS|" + PARENT + "|" + COMPONENT_A);
        when(commands.findByIdempotency(DEPLOYMENT, OWNER, KEY))
                .thenReturn(Optional.of(new BatchIdempotency(existing, requestHash)));

        assertThat(service.link(OWNER, KEY, PARENT, List.of(COMPONENT_A))).isSameAs(existing);
        assertCode(() -> service.link(OWNER, KEY, PARENT, List.of(COMPONENT_B)),
                ErrorCode.IDEMPOTENCY_CONFLICT);
        verify(commands, never()).saveNewCreateBatch(any());
    }

    @Test
    void concurrentDuplicateResolvesToStoredCommand() {
        StageCommand existing = new StageCommand(
                java.util.UUID.randomUUID(), CommandType.LINK_COMPONENTS, OWNER, PARENT,
                "B-2026-0006", null, null, null, null, null, null, null,
                CommandStatus.ACCEPTED, null, null, null, null, null,
                Instant.ofEpochSecond(1800000000L), Instant.ofEpochSecond(1800000000L));
        String requestHash = org.web3j.crypto.Hash.sha3String(
                "LINK_COMPONENTS|" + PARENT + "|" + COMPONENT_A);
        org.mockito.Mockito.doThrow(new DuplicateCommandException("duplicate", null))
                .when(commands).saveNewCreateBatch(any());
        when(commands.findByIdempotency(DEPLOYMENT, OWNER, KEY))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new BatchIdempotency(existing, requestHash)));

        assertThat(service.link(OWNER, KEY, PARENT, List.of(COMPONENT_A))).isSameAs(existing);
    }

    private void assertCode(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(code));
    }

    private static BatchProjection projection(String batchId, String number, boolean completed) {
        return new BatchProjection(
                batchId, number, completed ? 5 : 0, completed, "EBIKE", null, null,
                0, 0, false, null, null, null, null, null, 1, false);
    }
}
