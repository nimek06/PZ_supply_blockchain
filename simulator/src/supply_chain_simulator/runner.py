"""Uruchamianie scenariusza: raport -> podpis -> backend -> stan (T020).

Kolejność kroku: wygeneruj deterministycznie raport (`telemetry`), podpisz
`StageCompletion` kluczem stacji, zbuduj zgłoszenie i wyślij `POST stages` dla
partii ze scenariusza, poczekaj na status polecenia i porównaj wynik z
oczekiwaniem. Na końcu opcjonalnie odczytaj stan partii przez RPC (`getBatch`,
DEC-10). `sleep`, klient API, czytnik łańcucha i zegar są wstrzykiwane, więc
testy nie używają sieci.

Zasada z `corrections.md`: `qaPassed=false` zgodne z profilem to `202` i
`outcome=REJECTED` (partia się nie przesuwa), a nie błąd uruchomienia.
"""

from __future__ import annotations

import time
from collections.abc import Callable, Mapping
from dataclasses import dataclass
from typing import Protocol

from supply_chain_simulator.canonical import report_hash
from supply_chain_simulator.chain import ChainReader
from supply_chain_simulator.client import (
    ApiError,
    CommandAccepted,
    CommandStatus,
    SimulatorApiClient,
    StageSubmission,
    build_stage_submission,
)
from supply_chain_simulator.config import SimulatorConfig
from supply_chain_simulator.identity import StationKeyFile
from supply_chain_simulator.models import (
    Eip712Domain,
    Report,
    StageApprovalMessage,
    StageCompletionMessage,
    StationCertificate,
)
from supply_chain_simulator.scenario import Scenario, ScenarioStep
from supply_chain_simulator.signing import sign_stage_completion
from supply_chain_simulator.telemetry import generate_report

DEFAULT_DEADLINE_SECONDS = 600
DEFAULT_POLL_ATTEMPTS = 6
DEFAULT_POLL_INTERVAL_SECONDS = 1.0
EXPECTED_HTTP_STATUS = 202
#: Approval operatora QA kończy się `200` (zapis lub idempotentne powtórzenie).
EXPECTED_HTTP_STATUS_APPROVAL = 200
DOMAIN_NAME = "SupplyChain"
DOMAIN_VERSION = "1"


def domain_for(chain_id: int, verifying_contract: str) -> Eip712Domain:
    """Domena EIP-712 z konfiguracji sieci (chainId i adres kontraktu).

    Wspólna dla podpisu stacji (`StageCompletion`) i operatora QA
    (`StageApproval`); domena wiąże podpis z siecią i konkretnym wdrożeniem.
    """
    return Eip712Domain(
        name=DOMAIN_NAME,
        version=DOMAIN_VERSION,
        chainId=chain_id,
        verifyingContract=verifying_contract,
    )


class RunnerError(ValueError):
    """Przebieg scenariusza odbiegł od oczekiwań (fail-closed)."""


class Approver(Protocol):
    """Operator zmiany, który podpisuje `StageApproval` i wysyła approval.

    Runner nie wie, jak powstaje podpis ani token: dostaje obiekt z metodą
    `approve(commandId, message)`. W CLI jest to `approval.QaOperator` (SIWE +
    podpis kluczem QA + `POST .../approval`), a w testach atrapa bez sieci.
    """

    def approve(self, command_id: str, message: StageApprovalMessage) -> CommandStatus:
        """Zapisuje approval dla kandydata i zwraca zaktualizowany status polecenia."""
        ...


@dataclass(frozen=True)
class StepResult:
    """Wynik jednego kroku scenariusza."""

    stage_id: int
    qa_passed: bool
    command_id: str
    status: str
    outcome: str | None
    next_stage: int | None
    #: Status HTTP odpowiedzi; dla kroku negatywnego różny od 202.
    http_status: int = EXPECTED_HTTP_STATUS
    #: Stabilny kod domenowy odrzucenia (dla kroków negatywnych).
    error_code: str | None = None


@dataclass(frozen=True)
class RunResult:
    """Wynik całego scenariusza."""

    scenario: str
    batch_id: str
    steps: tuple[StepResult, ...]

    @property
    def outcomes(self) -> tuple[str | None, ...]:
        """Wyniki kroków w kolejności (`ACCEPTED`/`REJECTED`)."""
        return tuple(step.outcome for step in self.steps)


class Runner:
    """Wykonuje scenariusz na lokalnym backendzie i (opcjonalnie) łańcuchu."""

    def __init__(
        self,
        *,
        config: SimulatorConfig,
        scenario: Scenario,
        station_key: StationKeyFile,
        certificate: StationCertificate,
        api: SimulatorApiClient,
        chain: ChainReader | None = None,
        clock: Callable[[], int] | None = None,
        deadline_seconds: int = DEFAULT_DEADLINE_SECONDS,
        poll_attempts: int = DEFAULT_POLL_ATTEMPTS,
        poll_interval: float = DEFAULT_POLL_INTERVAL_SECONDS,
        approvers: Mapping[str, Approver] | None = None,
        submit_repeats: int = 1,
        sleep: Callable[[float], None] = time.sleep,
    ) -> None:
        if deadline_seconds <= 0:
            raise RunnerError("deadline_seconds musi być dodatnie")
        if poll_attempts < 1:
            raise RunnerError("poll_attempts musi być co najmniej 1")
        if poll_interval < 0:
            raise RunnerError("poll_interval nie może być ujemny")
        if submit_repeats < 1:
            raise RunnerError("submit_repeats musi być co najmniej 1")
        self._config = config
        self._scenario = scenario
        self._station_key = station_key
        self._certificate = certificate
        self._api = api
        self._chain = chain
        self._clock = clock if clock is not None else (lambda: int(time.time()))
        self._deadline_seconds = deadline_seconds
        self._poll_attempts = poll_attempts
        self._poll_interval = poll_interval
        self._approvers = dict(approvers) if approvers else {}
        self._submit_repeats = submit_repeats
        self._sleep = sleep

    def run(self) -> RunResult:
        """Wykonuje wszystkie kroki scenariusza i zwraca ich wyniki.

        Krok ze `expect.httpStatus != 202` jest krokiem negatywnym: zgłoszenie ma
        zostać odrzucone (opcjonalnie konkretnym `errorCode`) i nie czeka na
        potwierdzenie. Krok pozytywny może po `202` czekać na `nextStage`
        (tryb E2E), na wynik polecenia (`outcome`, wymaga tokenu) albo zakończyć
        się na samym przyjęciu (accept-only). Krok z `approve` (etap kontroli)
        po przyjęciu zgłoszenia wykonuje podejścia operatora QA; krok `resume`
        zgłasza nowy raport tego samego etapu według reguły zastępowania.
        """
        batch_id = self._scenario.batch_id()
        domain = self._domain()
        results: list[StepResult] = []

        for step in self._scenario.steps:
            timestamp = self._clock()
            report = generate_report(
                step.stageId,
                batch_id=batch_id,
                station_address=self._station_key.address,
                timestamp=timestamp,
                seed=self._scenario.seed,
                force_qa_fail=step.forceQaFail,
            )
            deadline = timestamp + self._deadline_seconds
            signed = sign_stage_completion(
                domain,
                StageCompletionMessage(
                    batchId=batch_id,
                    stageId=step.stageId,
                    reportHash=report_hash(report),
                    qaPassed=report.qaPassed,
                    deadline=deadline,
                ),
                self._station_key.private_key,
            )
            submission = build_stage_submission(
                report, self._certificate, deadline=deadline, signed=signed
            )

            if step.expect.httpStatus != EXPECTED_HTTP_STATUS:
                results.append(self._expect_rejection(step, batch_id, submission, report))
                continue

            # Samodzielny krok (`startStage > 0`, np. etap 1 partii z GUI): zanim
            # wyślemy zgłoszenie, sprawdzamy, że partia oczekuje właśnie tego etapu.
            # Bez tego pomylony numer partii albo zła kolejność kończyłyby się
            # błędem backendu, a nie jasnym komunikatem runnera. `resume` celowo
            # pomijamy: ponowienie po `FAILED`/`REJECTED` rozstrzyga backend
            # (reguła zastępowania), a nie precheck stanu.
            if (
                step.action == "submit"
                and self._scenario.startStage > 0
                and step.stageId == self._scenario.startStage
            ):
                self._require_batch_at_stage(batch_id, step.stageId)

            accepted = self._submit(batch_id, submission)
            command_id = accepted.commandId
            # Bramka QA (etap kontroli): po przyjęciu zgłoszenia operator zmiany
            # zatwierdza kandydata `WAITING_FOR_QA` podpisem `StageApproval`.
            if step.approve is not None:
                self._run_approvals(step, command_id, report, deadline)

            if step.expect.outcome is None:
                self._check_accept_only(step, report.qaPassed)
                status_text, outcome = "ACCEPTED", None
            else:
                status = self._await_command(command_id)
                self._check(step, report.qaPassed, status)
                status_text, outcome = status.status, status.outcome

            next_stage = None
            if step.expect.nextStage is not None:
                next_stage = self._await_next_stage(batch_id, step.expect.nextStage)
            elif step.expect.completed:
                self._await_completed(batch_id)
            elif self._chain is not None:
                next_stage = self._chain.get_batch(batch_id).next_stage

            results.append(
                StepResult(
                    stage_id=step.stageId,
                    qa_passed=report.qaPassed,
                    command_id=command_id,
                    status=status_text,
                    outcome=outcome,
                    next_stage=next_stage,
                )
            )

        return RunResult(self._scenario.name, batch_id, tuple(results))

    def _submit(self, batch_id: str, submission: StageSubmission) -> CommandAccepted:
        """Wysyła zgłoszenie etapu; przy `submit_repeats > 1` ponawia identyczne bajty.

        Retry po timeout/awarii wysyła **te same** bajty (brak nonce, DEC-09), więc
        backend musi zwrócić to samo `commandId` (idempotencja po digescie). Inny
        `commandId` oznacza, że zgłoszenie nie było identyczne - to błąd, a nie
        „nowy raport”. Krok negatywny (`_expect_rejection`) nie jest ponawiany.
        """
        first = self._api.submit_stage(batch_id, submission)
        for _ in range(self._submit_repeats - 1):
            again = self._api.submit_stage(batch_id, submission)
            if again.commandId != first.commandId:
                raise RunnerError(
                    f"powtórzone zgłoszenie zwróciło inny commandId "
                    f"({again.commandId} != {first.commandId}); treść nie jest identyczna"
                )
        return first

    def _run_approvals(
        self,
        step: ScenarioStep,
        command_id: str,
        report: Report,
        approval_deadline: int,
    ) -> None:
        """Wykonuje podejścia approval dla przyjętego etapu kontroli.

        Dla każdego podejścia wybiera klucz operatora QA (`primary`/`secondary`),
        podpisuje `StageApproval` dla dokładnie tego `reportHash` (z
        `approvalDeadline` = deadline stacji, DEC-11) i wysyła
        `POST .../approval`. Brak klucza operatora to `RunnerError` (fail-closed),
        tak samo jak przyjęcie approval tam, gdzie oczekiwano odrzucenia, albo
        odrzucenie tam, gdzie oczekiwano zapisu. Kolejność podejść jest zachowana
        - scenariusz może opisać dwóch operatorów (konflikt).
        """
        assert step.approve is not None  # wołane tylko, gdy approve jest ustawione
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
            try:
                approver.approve(command_id, message)
            except ApiError as exc:
                if attempt.expect.httpStatus == EXPECTED_HTTP_STATUS_APPROVAL:
                    raise RunnerError(
                        f"etap {step.stageId}: approval odrzucone (HTTP {exc.status}, "
                        f"kod {exc.code}), a oczekiwano zapisu (200)"
                    ) from exc
                if exc.status != attempt.expect.httpStatus:
                    raise RunnerError(
                        f"etap {step.stageId}: approval zwróciło HTTP {exc.status} "
                        f"({exc.code}), a oczekiwano {attempt.expect.httpStatus}"
                    ) from exc
                if (
                    attempt.expect.errorCode is not None
                    and exc.code != attempt.expect.errorCode
                ):
                    raise RunnerError(
                        f"etap {step.stageId}: approval zwróciło kod {exc.code}, "
                        f"a oczekiwano {attempt.expect.errorCode}"
                    ) from exc
            else:
                if attempt.expect.httpStatus != EXPECTED_HTTP_STATUS_APPROVAL:
                    raise RunnerError(
                        f"etap {step.stageId}: approval przyjęte (HTTP 200), "
                        f"a oczekiwano HTTP {attempt.expect.httpStatus}"
                    )

    def _await_command(self, command_id: str) -> CommandStatus:
        """Czeka, aż polecenie będzie terminalne (`CONFIRMED`/`FAILED`)."""
        for _ in range(self._poll_attempts):
            status = self._api.get_command(command_id)
            if status.is_terminal():
                return status
            self._sleep(self._poll_interval)
        raise RunnerError(f"polecenie {command_id} nie zakończyło się w limicie prób")

    def _check(self, step: ScenarioStep, qa_passed: bool, status: CommandStatus) -> None:
        """Weryfikuje wynik backendu wobec oczekiwania scenariusza i `qaPassed`."""
        expected_outcome = "REJECTED" if not qa_passed else "ACCEPTED"
        if step.expect.outcome != expected_outcome:
            raise RunnerError(
                f"etap {step.stageId}: scenariusz oczekuje {step.expect.outcome}, "
                f"a raport ma qaPassed={qa_passed}"
            )
        if not status.is_confirmed():
            raise RunnerError(
                f"etap {step.stageId}: polecenie {status.commandId} zakończone jako "
                f"{status.status} (failureCode={status.failureCode})"
            )
        if status.outcome != expected_outcome:
            raise RunnerError(
                f"etap {step.stageId}: backend zwrócił outcome={status.outcome}, "
                f"oczekiwano {expected_outcome}"
            )

    def _check_accept_only(self, step: ScenarioStep, qa_passed: bool) -> None:
        """Tryb bez workera: wystarcza `202`; `qaPassed` musi pasować do trybu kroku."""
        if qa_passed == step.forceQaFail:
            raise RunnerError(
                f"etap {step.stageId}: qaPassed={qa_passed} nie odpowiada trybowi "
                f"forceQaFail={step.forceQaFail}"
            )

    def _expect_rejection(
        self, step: ScenarioStep, batch_id: str, submission: StageSubmission, report: Report
    ) -> StepResult:
        """Krok negatywny: zgłoszenie ma zostać odrzucone podanym statusem i kodem.

        Sprawdzamy, że backend faktycznie odrzucił zgłoszenie (a nie je przyjął),
        i że kod domenowy zgadza się z oczekiwaniem. Krok negatywny nie czeka na
        potwierdzenie i nie przesuwa partii.
        """
        expected_status = step.expect.httpStatus
        try:
            self._api.submit_stage(batch_id, submission)
        except ApiError as exc:
            if exc.status != expected_status:
                raise RunnerError(
                    f"etap {step.stageId}: oczekiwano HTTP {expected_status}, "
                    f"a backend zwrócił {exc.status} ({exc.code})"
                ) from exc
            if step.expect.errorCode is not None and exc.code != step.expect.errorCode:
                raise RunnerError(
                    f"etap {step.stageId}: oczekiwano kodu {step.expect.errorCode}, "
                    f"a backend zwrócił {exc.code}"
                ) from exc
            return StepResult(
                stage_id=step.stageId,
                qa_passed=report.qaPassed,
                command_id="",
                status="ERROR",
                outcome=None,
                next_stage=None,
                http_status=exc.status,
                error_code=exc.code,
            )
        raise RunnerError(
            f"etap {step.stageId}: oczekiwano odrzucenia HTTP {expected_status}, "
            "a backend przyjął zgłoszenie"
        )

    def _require_batch_at_stage(self, batch_id: str, expected: int) -> None:
        """Sprawdza przed zgłoszeniem, że partia oczekuje właśnie tego etapu.

        Używane dla samodzielnego kroku (`startStage > 0`, np. etap 1 partii
        utworzonej w GUI). Czytamy publiczną projekcję (`GET /batches/{id}`),
        więc `404` (indexer nie widzi jeszcze partii) i `stale` nie zatrzymują
        pętli - czekamy do limitu prób. Gdy partia jest zakończona albo jej
        `nextStage` nie zgadza się z etapem kroku, kończymy `RunnerError` z
        jasnym komunikatem zamiast wysyłać zgłoszenie, które backend i tak odrzuci.
        """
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
                        f"partia {batch_id} jest zakończona, nie można zgłosić etapu {expected}"
                    )
                last_seen = batch.nextStage
                if batch.nextStage == expected:
                    return
            self._sleep(self._poll_interval)
        raise RunnerError(
            f"stan partii nie pozwala na etap {expected} "
            f"(ostatni nextStage={last_seen}); sprawdź numer partii i kolejność etapów"
        )

    def _await_next_stage(self, batch_id: str, expected: int) -> int:
        """Czeka na potwierdzenie etapu w publicznej projekcji partii.

        `GET /api/v1/batches/{batchId}` nie wymaga tokenu. `404` oznacza, że
        indexer nie widzi jeszcze partii (np. `CREATE_BATCH` nie został jeszcze
        potwierdzony) - ponawiamy do limitu prób. Flaga `stale` nie zatrzymuje
        pętli; czekamy, aż projekcja pokaże oczekiwany `nextStage`.
        """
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
                        f"partia {batch_id} jest zakończona, a oczekiwano etapu {expected}"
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
        """Czeka, aż publiczna projekcja pokaże `completed=true` (ostatni etap).

        Dla ukończonej partii API zwraca `nextStage=null`, więc nie da się czekać
        na `nextStage=4`. `404` (indexer nie widzi partii) ponawiamy do limitu prób.
        """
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
            f"partia {batch_id} nie została potwierdzona jako zakończona w limicie prób"
        )

    def _domain(self) -> Eip712Domain:
        """Domena EIP-712 z konfiguracji sieci (chainId i kontrakt wdrożenia)."""
        return domain_for(self._config.chain_id, self._config.verifying_contract)
