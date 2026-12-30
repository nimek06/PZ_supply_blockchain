"""Pełny łańcuch dostaw (DEC-18, tydzień 8): drzewo partii, dostawa i Instant Recall.

Runner wykonuje `SupplyChainScenario` (`scenario.py`): tworzy partie (metadane +
komponenty), dopina komponenty przyrostowo, zgłasza etapy produkcji (z bramką QA),
checkpointy transportu (`IN_TRANSIT`) i przystanki dostawy, a na końcu opcjonalnie
ogłasza akcję serwisową (recall). Numer partii `B-RRRR-NNNN` nadaje backend, więc
runner wiąże symboliczny `key` partii z numerem i `batchId` po odpowiedzi
`POST /batches` (referencje komponentów rozwiązuje z `keccak256(batchNumber)`).

Podział klientów: partie tworzy/dopina i recall ogłasza operator
(`OPERATOR_ROLE`, klient z tokenem), a etapy i checkpointy zgłasza stacja (sam
podpis `StageCompletion`, bez tokenu). Bramkę QA etapu 2 zamyka operator zmiany
(`StageApproval`, `--qa-key`). Stary `Runner` (jedna partia, etapy 0..4) zostaje
bez zmian - ten moduł obsługuje drzewo wielu partii.
"""

from __future__ import annotations

import time
import uuid
from collections.abc import Callable, Mapping
from dataclasses import dataclass

from supply_chain_simulator.canonical import report_hash
from supply_chain_simulator.client import (
    ApiError,
    CommandStatus,
    HistoryEntry,
    SimulatorApiClient,
    build_stage_submission,
)
from supply_chain_simulator.config import SimulatorConfig
from supply_chain_simulator.identity import StationKeyFile
from supply_chain_simulator.models import (
    DeliveryReport,
    Eip712Domain,
    Report,
    StageApprovalMessage,
    StageCompletionMessage,
    StationCertificate,
)
from supply_chain_simulator.runner import Approver, RunnerError, domain_for
from supply_chain_simulator.scenario import SupplyChainBatch, SupplyChainScenario, SupplyChainStep
from supply_chain_simulator.signing import sign_stage_completion
from supply_chain_simulator.telemetry import generate_delivery_report, generate_report

DEFAULT_DEADLINE_SECONDS = 600
DEFAULT_POLL_ATTEMPTS = 30
DEFAULT_POLL_INTERVAL_SECONDS = 1.0
EXPECTED_HTTP_STATUS_APPROVAL = 200


@dataclass(frozen=True)
class StepOutcome:
    """Wynik jednego kroku partii (etap produkcji albo checkpoint transportu)."""

    stage_id: int
    kind: str
    checkpoint_type: str | None
    delivered: bool
    report_hash: str
    command_id: str
    next_stage: int | None
    completed: bool


@dataclass(frozen=True)
class BatchOutcome:
    """Wynik jednej partii drzewa: numer, metadane i kroki."""

    key: str
    batch_number: str
    batch_id: str
    product_type: str
    component_count: int
    steps: tuple[StepOutcome, ...]
    recalled: bool = False


@dataclass(frozen=True)
class SupplyChainRunResult:
    """Wynik całego scenariusza łańcucha."""

    scenario: str
    batches: tuple[BatchOutcome, ...]


class SupplyChainRunner:
    """Wykonuje scenariusz łańcucha na lokalnym backendzie (worker + indexer)."""

    def __init__(
        self,
        *,
        config: SimulatorConfig,
        scenario: SupplyChainScenario,
        station_key: StationKeyFile,
        certificate: StationCertificate,
        api: SimulatorApiClient,
        operator: SimulatorApiClient,
        approvers: Mapping[str, Approver] | None = None,
        clock: Callable[[], int] | None = None,
        deadline_seconds: int = DEFAULT_DEADLINE_SECONDS,
        poll_attempts: int = DEFAULT_POLL_ATTEMPTS,
        poll_interval: float = DEFAULT_POLL_INTERVAL_SECONDS,
        sleep: Callable[[float], None] = time.sleep,
    ) -> None:
        if deadline_seconds <= 0:
            raise RunnerError("deadline_seconds musi być dodatnie")
        if poll_attempts < 1:
            raise RunnerError("poll_attempts musi być co najmniej 1")
        if poll_interval < 0:
            raise RunnerError("poll_interval nie może być ujemny")
        self._config = config
        self._scenario = scenario
        self._station_key = station_key
        self._certificate = certificate
        self._api = api
        self._operator = operator
        self._clock = clock if clock is not None else (lambda: int(time.time()))
        self._deadline_seconds = deadline_seconds
        self._poll_attempts = poll_attempts
        self._poll_interval = poll_interval
        self._approvers = dict(approvers) if approvers else {}
        self._sleep = sleep

    def run(self) -> SupplyChainRunResult:
        """Tworzy i przeprowadza całe drzewo partii, zwraca wynik."""
        domain = domain_for(self._config.chain_id, self._config.verifying_contract)
        resolved: dict[str, tuple[str, str]] = {}
        outcomes: list[BatchOutcome] = []
        for batch in self._scenario.batches:
            outcomes.append(self._run_batch(batch, domain, resolved))
        return SupplyChainRunResult(self._scenario.name, tuple(outcomes))

    def _run_batch(
        self,
        batch: SupplyChainBatch,
        domain: Eip712Domain,
        resolved: dict[str, tuple[str, str]],
    ) -> BatchOutcome:
        """Tworzy jedną partię, dopina komponenty, wykonuje kroki i ewentualny recall."""
        component_ids = [self._resolve(resolved, key)[1] for key in batch.components]
        batch_number, batch_id = self._create_batch(batch, component_ids)
        resolved[batch.key] = (batch_number, batch_id)
        self._await_next_stage(batch_id, 0)

        for key in batch.link:
            self._link_components(batch_id, [self._resolve(resolved, key)[1]])

        steps = [self._run_step(batch_id, step, domain) for step in batch.steps]

        recalled = False
        if batch.recall is not None:
            self._recall(batch_id, batch.recall.reasonHash, batch.recall.reasonCid)
            recalled = True

        return BatchOutcome(
            key=batch.key,
            batch_number=batch_number,
            batch_id=batch_id,
            product_type=batch.productType,
            component_count=len(batch.components) + len(batch.link),
            steps=tuple(steps),
            recalled=recalled,
        )

    def _create_batch(
        self, batch: SupplyChainBatch, component_ids: list[str]
    ) -> tuple[str, str]:
        """Tworzy partię (operator) i czeka na potwierdzenie; zwraca numer i batchId."""
        accepted = self._operator.create_batch(
            f"sc-{batch.key}-{uuid.uuid4().hex[:16]}",
            product_type=batch.productType,
            component_batch_ids=component_ids or None,
            dpp_metadata=batch.dppMetadata,
        )
        command_id = getattr(accepted, "commandId", None)
        batch_number = getattr(accepted, "batchNumber", None)
        batch_id = getattr(accepted, "batchId", None)
        if not command_id or not batch_number or not batch_id:
            raise RunnerError(
                f"partia {batch.key}: odpowiedź CREATE_BATCH bez commandId/batchNumber/batchId"
            )
        self._await_operator_command(command_id, f"CREATE_BATCH {batch.key}")
        return batch_number, str(batch_id).lower()

    def _link_components(self, batch_id: str, component_ids: list[str]) -> None:
        """Dopina komponenty przyrostowo (operator) i czeka na potwierdzenie."""
        accepted = self._operator.link_components(
            batch_id, component_ids, idempotency_key=f"link-{uuid.uuid4().hex[:16]}"
        )
        self._await_operator_command(accepted.commandId, f"LINK_COMPONENTS {batch_id[:10]}…")

    def _recall(self, batch_id: str, reason_hash: str, reason_cid: str) -> None:
        """Ogłasza akcję serwisową (operator) i czeka na potwierdzenie."""
        accepted = self._operator.recall_batch(
            batch_id,
            reason_hash=reason_hash,
            reason_cid=reason_cid,
            idempotency_key=f"recall-{uuid.uuid4().hex[:16]}",
        )
        self._await_operator_command(accepted.commandId, f"RECALL_BATCH {batch_id[:10]}…")

    def _run_step(
        self, batch_id: str, step: SupplyChainStep, domain: Eip712Domain
    ) -> StepOutcome:
        """Zgłasza jeden krok (etap albo checkpoint), obsługuje QA i czeka na wynik."""
        timestamp = self._clock()
        report = self._build_report(batch_id, step, timestamp)
        deadline = timestamp + self._deadline_seconds
        signed = sign_stage_completion(
            domain,
            StageCompletionMessage(
                batchId=batch_id,
                stageId=report.stageId,
                reportHash=report_hash(report),
                qaPassed=report.qaPassed,
                deadline=deadline,
            ),
            self._station_key.private_key,
        )
        submission = build_stage_submission(
            report, self._certificate, deadline=deadline, signed=signed
        )
        accepted = self._api.submit_stage(batch_id, submission)
        if step.approve is not None:
            self._run_approvals(step, accepted.commandId, report, deadline)

        next_stage, completed = self._await_step(batch_id, report, step)
        return StepOutcome(
            stage_id=step.stageId,
            kind="checkpoint" if step.checkpoint is not None else "stage",
            checkpoint_type=step.checkpoint.checkpointType if step.checkpoint else None,
            delivered=bool(step.checkpoint.delivered) if step.checkpoint else False,
            report_hash=report_hash(report),
            command_id=accepted.commandId,
            next_stage=next_stage,
            completed=completed,
        )

    def _build_report(
        self, batch_id: str, step: SupplyChainStep, timestamp: int
    ) -> Report | DeliveryReport:
        """Buduje raport produkcji (etap 0..3) albo raport dostawy/checkpointu."""
        if step.checkpoint is None:
            return generate_report(
                step.stageId,
                batch_id=batch_id,
                station_address=self._station_key.address,
                timestamp=timestamp,
                seed=self._scenario.seed,
                force_qa_fail=step.forceQaFail,
            )
        checkpoint = step.checkpoint
        return generate_delivery_report(
            batch_id=batch_id,
            station_address=self._station_key.address,
            timestamp=timestamp,
            stage_id=step.stageId,
            checkpoint_type=checkpoint.checkpointType,
            location=checkpoint.location,
            country_code=checkpoint.countryCode,
            carrier=checkpoint.carrier,
            shipment_ref=checkpoint.shipmentRef,
            delivered=checkpoint.delivered,
            seal_intact=checkpoint.sealIntact,
            lat=checkpoint.lat,
            lng=checkpoint.lng,
        )

    def _run_approvals(
        self,
        step: SupplyChainStep,
        command_id: str,
        report: Report | DeliveryReport,
        approval_deadline: int,
    ) -> None:
        """Wykonuje podejścia approval operatora zmiany dla etapu kontroli.

        Po `202` worker najpierw pinuje raport, więc kandydat bywa chwilę przed
        `WAITING_FOR_QA`; backend zwraca wtedy `409 NOT_WAITING_FOR_QA`. To stan
        przejściowy - ponawiamy approval do limitu prób, zamiast zgłaszać błąd.
        """
        assert step.approve is not None
        for attempt in step.approve:
            approver = self._approvers.get(attempt.operator)
            if approver is None:
                raise RunnerError(
                    f"etap {step.stageId}: brak klucza operatora {attempt.operator!r} "
                    "dla kroku approve (podaj --qa-key albo --qa-key-alt)"
                )
            message = StageApprovalMessage(
                batchId=report.batchId,
                stageId=step.stageId,
                reportHash=report_hash(report),
                deadline=approval_deadline,
            )
            self._approve_with_retry(step, attempt, approver, command_id, message)

    def _approve_with_retry(
        self,
        step: SupplyChainStep,
        attempt: object,
        approver: Approver,
        command_id: str,
        message: StageApprovalMessage,
    ) -> None:
        """Zatwierdza kandydata; ponawia tylko przejściowy `409 NOT_WAITING_FOR_QA`."""
        expect = attempt.expect
        for _ in range(self._poll_attempts):
            try:
                approver.approve(command_id, message)
            except ApiError as exc:
                transient = (
                    expect.httpStatus == EXPECTED_HTTP_STATUS_APPROVAL
                    and exc.status == 409
                    and exc.code == "NOT_WAITING_FOR_QA"
                )
                if transient:
                    self._sleep(self._poll_interval)
                    continue
                if expect.httpStatus == EXPECTED_HTTP_STATUS_APPROVAL:
                    raise RunnerError(
                        f"etap {step.stageId}: approval odrzucone (HTTP {exc.status}, "
                        f"kod {exc.code}), a oczekiwano zapisu (200)"
                    ) from exc
                if exc.status != expect.httpStatus:
                    raise RunnerError(
                        f"etap {step.stageId}: approval zwróciło HTTP {exc.status} "
                        f"({exc.code}), a oczekiwano {expect.httpStatus}"
                    ) from exc
                return
            else:
                if expect.httpStatus != EXPECTED_HTTP_STATUS_APPROVAL:
                    raise RunnerError(
                        f"etap {step.stageId}: approval przyjęte (HTTP 200), "
                        f"a oczekiwano HTTP {expect.httpStatus}"
                    )
                return
        raise RunnerError(
            f"etap {step.stageId}: kandydat QA nie był gotowy (WAITING_FOR_QA) w limicie prób"
        )

    def _await_step(
        self, batch_id: str, report: Report | DeliveryReport, step: SupplyChainStep
    ) -> tuple[int | None, bool]:
        """Czeka na potwierdzenie kroku i zwraca `(nextStage, completed)`.

        Etap produkcji: projekcja pokazuje `nextStage = stageId + 1`. Checkpoint
        transportu (`delivered=false`): wpis `IN_TRANSIT` w historii partii. Ostatni
        przystanek dostawy (`delivered=true`): `completed=true`.
        """
        if step.checkpoint is None:
            return self._await_next_stage(batch_id, step.stageId + 1), False
        if step.checkpoint.delivered:
            self._await_completed(batch_id)
            return None, True
        entry = self._await_history_entry(batch_id, report_hash(report))
        return None, entry.outcome == "COMPLETED"

    def _await_operator_command(self, command_id: str, label: str) -> CommandStatus:
        """Czeka, aż polecenie operatora będzie terminalne i potwierdzone."""
        for _ in range(self._poll_attempts):
            status = self._operator.get_command(command_id)
            if status.is_terminal():
                if not status.is_confirmed():
                    raise RunnerError(
                        f"{label}: polecenie {command_id} zakończone jako {status.status} "
                        f"(failureCode={status.failureCode})"
                    )
                return status
            self._sleep(self._poll_interval)
        raise RunnerError(f"{label}: polecenie {command_id} nie zakończyło się w limicie prób")

    def _await_next_stage(self, batch_id: str, expected: int) -> int:
        """Czeka, aż publiczna projekcja pokaże `nextStage == expected`."""
        last_seen: int | None = None
        for _ in range(self._poll_attempts):
            try:
                batch = self._api.get_batch_projection(batch_id)
            except ApiError as exc:
                if exc.status != 404:
                    raise
            else:
                if batch.completed:
                    raise RunnerError(
                        f"partia {batch_id[:10]}… jest zakończona, a oczekiwano etapu {expected}"
                    )
                last_seen = batch.nextStage
                if batch.nextStage == expected:
                    return expected
            self._sleep(self._poll_interval)
        raise RunnerError(
            f"etap {expected} nie został potwierdzony w limicie prób "
            f"(ostatni nextStage={last_seen})"
        )

    def _await_completed(self, batch_id: str) -> None:
        """Czeka, aż publiczna projekcja pokaże `completed=true`."""
        for _ in range(self._poll_attempts):
            try:
                batch = self._api.get_batch_projection(batch_id)
            except ApiError as exc:
                if exc.status != 404:
                    raise
            else:
                if batch.completed:
                    return
            self._sleep(self._poll_interval)
        raise RunnerError(
            f"partia {batch_id[:10]}… nie została potwierdzona jako zakończona w limicie prób"
        )

    def _await_history_entry(self, batch_id: str, expected_hash: str) -> HistoryEntry:
        """Czeka na wpis historii partii o danym `reportHash` (checkpoint `IN_TRANSIT`)."""
        for _ in range(self._poll_attempts):
            page = self._api.get_batch_history(batch_id, limit=100)
            for entry in page.items:
                if entry.reportHash and entry.reportHash.lower() == expected_hash.lower():
                    return entry
            self._sleep(self._poll_interval)
        raise RunnerError(
            f"checkpoint {expected_hash[:10]}… nie pojawił się w historii partii w limicie prób"
        )

    @staticmethod
    def _resolve(resolved: Mapping[str, tuple[str, str]], key: str) -> tuple[str, str]:
        """Zwraca `(batchNumber, batchId)` partii o danym `key`."""
        if key not in resolved:
            raise RunnerError(f"partia {key!r} nie została jeszcze utworzona")
        return resolved[key]
