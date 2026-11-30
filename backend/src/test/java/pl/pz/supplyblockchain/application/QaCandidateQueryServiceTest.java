package pl.pz.supplyblockchain.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import pl.pz.supplyblockchain.application.ports.QaCandidateRecord;
import pl.pz.supplyblockchain.application.ports.QaCandidateRepository;
import pl.pz.supplyblockchain.application.qa.QaCandidatePageView;
import pl.pz.supplyblockchain.application.qa.QaCandidateView;
import pl.pz.supplyblockchain.config.ChainProperties;
import pl.pz.supplyblockchain.domain.CommandStatus;
import pl.pz.supplyblockchain.domain.CommandType;
import pl.pz.supplyblockchain.domain.DeploymentId;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.StageCommand;
import tools.jackson.databind.json.JsonMapper;

class QaCandidateQueryServiceTest {

    private static final String QA = "0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc";
    private static final String OWNER = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final String STATION = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final String BATCH_ID = "0x" + "b".repeat(64);
    private static final String REPORT = """
            {"schemaVersion":1,"batchId":"%s","stageId":2,"stationAddress":"%s",
             "timestamp":1800000000,
             "measurements":{"inspectedUnits":1,"defectsFound":0,
                             "checklistItemsTotal":5,"checklistItemsPassed":5},
             "qaPassed":true}
            """.formatted(BATCH_ID, STATION);

    private final QaCandidateRepository repository = mock(QaCandidateRepository.class);
    private final RoleService roleService = mock(RoleService.class);
    private final ChainProperties chainProperties = new ChainProperties(
            31337, "0x5fbdb2315678afecb367f032d93f642f64180aa3", "SupplyChain", "1", 3600);

    private QaCandidateQueryService service;

    @BeforeEach
    void setUp() {
        service = new QaCandidateQueryService(
                repository, roleService, chainProperties, JsonMapper.builder().build());
    }

    @Test
    void listMapsCandidateWithoutSensitiveFields() {
        StageCommand command = command();
        when(repository.findWaiting(any(), isNull(), isNull(), eq(51)))
                .thenReturn(List.of(new QaCandidateRecord(command, "B-2026-0001", REPORT)));

        QaCandidatePageView page = service.list(QA, null, null);

        assertThat(page.items()).hasSize(1);
        QaCandidateView candidate = page.items().getFirst();
        assertThat(candidate.commandId()).isEqualTo(command.id());
        assertThat(candidate.batchNumber()).isEqualTo("B-2026-0001");
        assertThat(candidate.stageId()).isEqualTo(2);
        assertThat(candidate.cid()).isEqualTo("bafy-test");
        assertThat(candidate.report().path("stageId").asInt()).isEqualTo(2);
        assertThat(candidate.deadline()).isEqualTo(1800000600L);
        assertThat(candidate.approvalDeadlineSuggested()).isEqualTo(1800000600L);
        assertThat(candidate.approvalState()).isEqualTo("NONE");
        assertThat(candidate.domain().name()).isEqualTo("SupplyChain");
        assertThat(candidate.domain().version()).isEqualTo("1");
        assertThat(candidate.domain().chainId()).isEqualTo(31337L);
        assertThat(candidate.domain().verifyingContract())
                .isEqualTo("0x5fbdb2315678afecb367f032d93f642f64180aa3");
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void listUsesKeysetCursorForTheNextPage() {
        StageCommand first = command();
        StageCommand second = command();
        StageCommand third = command();
        when(repository.findWaiting(any(), isNull(), isNull(), eq(3)))
                .thenReturn(List.of(
                        new QaCandidateRecord(first, "B-2026-0001", REPORT),
                        new QaCandidateRecord(second, "B-2026-0001", REPORT),
                        new QaCandidateRecord(third, "B-2026-0001", REPORT)));

        QaCandidatePageView page = service.list(QA, 2, null);

        assertThat(page.items()).hasSize(2);
        assertThat(page.nextCursor()).isNotBlank();
        service.list(QA, 2, page.nextCursor());

        ArgumentCaptor<Instant> createdAt = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<UUID> id = ArgumentCaptor.forClass(UUID.class);
        verify(repository, org.mockito.Mockito.times(2))
                .findWaiting(any(), createdAt.capture(), id.capture(), anyInt());
        assertThat(createdAt.getAllValues().get(1)).isEqualTo(second.createdAt());
        assertThat(id.getAllValues().get(1)).isEqualTo(second.id());
    }

    @Test
    void limitOutsideTheAllowedRangeIsRejected() {
        assertThatThrownBy(() -> service.list(QA, 0, null))
                .isInstanceOf(DomainException.class)
                .extracting(exception -> ((DomainException) exception).code())
                .isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThatThrownBy(() -> service.list(QA, 101, null))
                .isInstanceOf(DomainException.class)
                .extracting(exception -> ((DomainException) exception).code())
                .isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    @Test
    void malformedOrForeignCursorIsRejected() {
        assertThatThrownBy(() -> service.list(QA, null, "not-a-cursor"))
                .isInstanceOf(DomainException.class)
                .extracting(exception -> ((DomainException) exception).code())
                .isEqualTo(ErrorCode.INVALID_REQUEST);

        String foreign = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("v1|80002|0x5fbdb2315678afecb367f032d93f642f64180aa3|1|"
                        + UUID.randomUUID()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> service.list(QA, null, foreign))
                .isInstanceOf(DomainException.class)
                .extracting(exception -> ((DomainException) exception).code())
                .isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    @Test
    void nonQaCallerCannotListCandidates() {
        org.mockito.Mockito.doThrow(new DomainException(ErrorCode.ROLE_MISSING, "missing"))
                .when(roleService).requireQaInspectorOrAdmin(OWNER);

        assertThatThrownBy(() -> service.list(OWNER, null, null))
                .isInstanceOf(DomainException.class)
                .extracting(exception -> ((DomainException) exception).code())
                .isEqualTo(ErrorCode.ROLE_MISSING);
        verify(repository, never()).findWaiting(any(), any(), any(), anyInt());
    }

    @Test
    void ownerCanReadOwnCandidate() {
        StageCommand command = command();
        when(repository.findWaitingById(any(), eq(command.id())))
                .thenReturn(Optional.of(new QaCandidateRecord(command, "B-2026-0001", REPORT)));

        QaCandidateView response = service.get(command.id(), OWNER);

        assertThat(response.commandId()).isEqualTo(command.id());
        verify(roleService, never()).isQaInspectorOrAdmin(any());
    }

    @Test
    void foreignCandidateIsHiddenFromNonQaCaller() {
        String stranger = "0x1111111111111111111111111111111111111111";
        StageCommand command = command();
        when(repository.findWaitingById(any(), eq(command.id())))
                .thenReturn(Optional.of(new QaCandidateRecord(command, "B-2026-0001", REPORT)));
        when(roleService.isQaInspectorOrAdmin(stranger)).thenReturn(false);

        assertThatThrownBy(() -> service.get(command.id(), stranger))
                .isInstanceOf(DomainException.class)
                .extracting(exception -> ((DomainException) exception).code())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void missingCandidateReturnsNotFound() {
        when(repository.findWaitingById(any(), any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(UUID.randomUUID(), QA))
                .isInstanceOf(DomainException.class)
                .extracting(exception -> ((DomainException) exception).code())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void candidateWithoutDerivedBatchNumberIsAnInternalError() {
        StageCommand command = command();
        when(repository.findWaiting(any(), isNull(), isNull(), eq(51)))
                .thenReturn(List.of(new QaCandidateRecord(command, null, REPORT)));

        assertThatThrownBy(() -> service.list(QA, null, null))
                .isInstanceOf(DomainException.class)
                .extracting(exception -> ((DomainException) exception).code())
                .isEqualTo(ErrorCode.INTERNAL_ERROR);
    }

    private static StageCommand command() {
        return new StageCommand(
                UUID.randomUUID(), CommandType.STAGE, OWNER, BATCH_ID, null, 2, STATION,
                "0xd6337752b30f2464c72077439190dafc2d68d9f20fe3bdf436d6e9b2c1c3fd3e",
                "0x" + "c".repeat(64), "0x" + "d".repeat(64), 1800000600L, true,
                CommandStatus.WAITING_FOR_QA, null, "bafy-test", null, null, null,
                Instant.parse("2026-01-01T12:00:00Z"), Instant.parse("2026-01-01T12:00:00Z"));
    }
}
