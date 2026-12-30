"""Klient HTTP backendu: wysyłka raportu etapu i odczyt statusu polecenia.

Pola i ścieżki pochodzą z `docs/protocol.md` („Planowane API”, „Status i błędy”)
oraz ze zmian v2: brak nonce stacji, brak cookie/CSRF, uwierzytelnienie tokenem
Bearer w nagłówku `Authorization`, a `qaPassed=false` też kończy się `202`.
`409 STAGE_ALREADY_PENDING` oznacza aktywne polecenie dla `(batchId, stageId)`.

Po timeout nie wolno wymyślać nowego raportu (DEC-09 zamknięta jako wariant C
uproszczony): ponawiamy **identyczne** żądanie, dlatego retry wysyła te same
bajty i nie zależy od czasu. Kody `4xx` (poza `429`) nie są ponawiane - błędny
podpis, nieaktywna stacja i konflikt etapu nie poprawią się same.

Modele odpowiedzi odpowiadają `shared/schemas/openapi.yaml` (`CommandAccepted`,
`CommandStatus`), a mimo to przyjmują dodatkowe pola (`extra="allow"`): nowe
pole w odpowiedzi nie może wyłączyć symulatora. Nazwa pola błędu to
`failureCode` (tak w OpenAPI i w `CommandStatusResponse` backendu), a lista
statusów polecenia jest walidowana wobec modelu stanów z `docs/data-model.md`
(fail-closed).
"""

from __future__ import annotations

import re
import time
from collections.abc import Callable, Mapping, Sequence
from typing import Annotated, Literal, TypeVar
from urllib.parse import urlencode

import httpx
from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    StringConstraints,
    ValidationError,
    field_validator,
)

from supply_chain_simulator import __version__
from supply_chain_simulator.canonical import report_hash
from supply_chain_simulator.models import (
    HEX_32_PATTERN,
    DeliveryReport,
    Report,
    SafeInt,
    Signature65,
    StageApprovalMessage,
    StageCompletionMessage,
    StationCertificate,
    StrictModel,
    Hex32,
    message_payload,
)
from supply_chain_simulator.signing import SignedTypedData

#: Domyślny timeout jednego żądania (sekundy).
DEFAULT_TIMEOUT_SECONDS = 10.0
#: Domyślna liczba prób wysyłki (1 + retry). Bez nieskończonego retry.
DEFAULT_MAX_ATTEMPTS = 3
#: Bazowe opóźnienie między próbami (sekundy); rośnie dwukrotnie.
DEFAULT_BACKOFF_SECONDS = 0.5
#: Górna granica opóźnienia, także dla nagłówka `Retry-After`.
DEFAULT_MAX_BACKOFF_SECONDS = 5.0

STAGES_PATH = "/api/v1/batches/{batch_id}/stages"
COMMANDS_PATH = "/api/v1/commands/{command_id}"
BATCHES_PATH = "/api/v1/batches"
BATCH_PATH = "/api/v1/batches/{batch_id}"
CHALLENGES_PATH = "/api/v1/auth/challenges"
SESSIONS_PATH = "/api/v1/auth/sessions"
QA_CANDIDATE_PATH = "/api/v1/qa/candidates/{command_id}"
QA_APPROVAL_PATH = "/api/v1/qa/candidates/{command_id}/approval"
COMPONENTS_PATH = "/api/v1/batches/{batch_id}/components"
RECALL_PATH = "/api/v1/batches/{batch_id}/recall"
USED_IN_PATH = "/api/v1/batches/{batch_id}/used-in"
RECALL_STATUS_PATH = "/api/v1/batches/{batch_id}/recall-status"
IMPACT_PATH = "/api/v1/batches/{batch_id}/impact"
HISTORY_PATH = "/api/v1/batches/{batch_id}/history"
ADDRESS_PATTERN = r"^0x[0-9a-fA-F]{40}$"
#: `productType` z DEC-18 (`^[A-Z0-9_-]{2,32}$`).
PRODUCT_TYPE_PATTERN = r"^[A-Z0-9_-]{2,32}$"

HTTP_OK = 200
HTTP_ACCEPTED = 202
#: Kody, które wolno ponowić identycznym żądaniem.
RETRY_STATUS_CODES = frozenset({429, 500, 502, 503, 504})

#: Statusy polecenia z `docs/data-model.md` (kolejność przepływu).
CommandState = Literal[
    "ACCEPTED",
    "PINNING",
    "WAITING_FOR_QA",
    "READY_TO_SUBMIT",
    "SUBMITTED",
    "CONFIRMED",
    "FAILED",
]
Outcome = Literal["ACCEPTED", "REJECTED"]
#: Statusy kończące życie polecenia.
TERMINAL_COMMAND_STATES = frozenset({"CONFIRMED", "FAILED"})


class ApiError(RuntimeError):
    """Błąd klienta API: odpowiedź błędu backendu albo brak trwałego przyjęcia.

    `code` to stabilny kod domenowy z `application/problem+json`, a
    `correlation_id` służy do znalezienia zdarzenia w logach backendu.
    Klasa nie zawiera treści raportu ani podpisu - te nie trafiają do logów.
    """

    def __init__(
        self,
        message: str,
        *,
        status: int | None = None,
        code: str | None = None,
        correlation_id: str | None = None,
    ) -> None:
        super().__init__(message)
        self.status = status
        self.code = code
        self.correlation_id = correlation_id


class SubmissionError(ValueError):
    """Treść żądania nie odpowiada podpisanemu zamiarowi stacji."""


class ResponseModel(BaseModel):
    """Baza modeli odpowiedzi: pozwalamy na dodatkowe pola backendu."""

    model_config = ConfigDict(extra="allow")


#: Typ modelu odpowiedzi używany w `SimulatorApiClient._parse`.
ResponseT = TypeVar("ResponseT", bound=ResponseModel)


class ProblemDetails(ResponseModel):
    """`application/problem+json`: stabilny kod domenowy i korelacja."""

    type: str | None = None
    title: str | None = None
    status: int | None = None
    code: str | None = None
    detail: str | None = None
    correlationId: str | None = None


class CommandAccepted(ResponseModel):
    """Odpowiedź `202`: polecenie przyjęte, jeszcze nie potwierdzone.

    Samo `202` nie jest zakończeniem etapu - status sprawdza `get_command`.
    OpenAPI wymaga pól `commandId`, `type`, `status` i `statusUrl`; trzymamy je
    opcjonalnie tylko po to, żeby dodatkowe/brakujące pole nie wyłączyło
    symulatora (odpowiedź należy do backendu).
    """

    commandId: str
    type: str | None = None
    status: str | None = None
    statusUrl: str | None = None
    #: Wypełniane tylko dla `CREATE_BATCH` (numer i skrót nowej partii).
    batchId: str | None = None
    batchNumber: str | None = None


class CommandStatus(ResponseModel):
    """`200 CommandStatus`: stan polecenia, wynik i terminy wznowienia."""

    commandId: str
    type: str | None = None
    status: CommandState
    outcome: Outcome | None = None
    retryAt: SafeInt | None = None
    retryAllowedAfter: SafeInt | None = None
    #: Powód zakończenia `FAILED`; nazwa jak w OpenAPI i backendzie (`failureCode`).
    failureCode: str | None = None

    def is_terminal(self) -> bool:
        """Czy polecenie się zakończyło (`CONFIRMED`/`FAILED`)?"""
        return self.status in TERMINAL_COMMAND_STATES

    def is_confirmed(self) -> bool:
        """Czy potwierdzone na łańcuchu (`CONFIRMED`), także z `REJECTED`?"""
        return self.status == "CONFIRMED"

    def is_rejected(self) -> bool:
        """Czy raport został odrzucony (`qaPassed=false`), czyli partia bez zmiany?"""
        return self.status == "CONFIRMED" and self.outcome == "REJECTED"


class AuthChallenge(ResponseModel):
    """`200 AuthChallenge`: wiadomość SIWE (EIP-4361) do podpisu EIP-191 i wygaśnięcie."""

    challengeId: str
    message: str
    expiresAt: SafeInt


class AuthSession(ResponseModel):
    """`200 AuthSession`: token Bearer wydany raz; w bazie tylko jego skrót SHA-256."""

    token: str
    tokenType: str | None = None
    address: str | None = None
    expiresAt: SafeInt | None = None
    idleTimeoutSeconds: SafeInt | None = None


class BatchProjection(ResponseModel):
    """Aktualność projekcji partii: ostatni zindeksowany blok i wymagane potwierdzenia."""

    lastIndexedBlock: SafeInt
    requiredConfirmations: SafeInt
    stale: bool | None = None


class BatchResponse(ResponseModel):
    """`200 BatchResponse`: publiczna projekcja partii (bez logowania)."""

    batchId: str
    batchNumber: str
    completed: bool
    nextStage: SafeInt | None = None
    projection: BatchProjection


class CandidateDomain(ResponseModel):
    """Domena EIP-712 z kandydata QA (`Eip712Domain` z OpenAPI; pola tolerancyjnie)."""

    name: str | None = None
    version: str | None = None
    chainId: SafeInt | None = None
    verifyingContract: str | None = None


class QaCandidate(ResponseModel):
    """`200 QaCandidate`: dane kandydata do decyzji operatora zmiany.

    Endpoint jest chroniony (`QA_INSPECTOR_ROLE`), a odpowiedź nie zawiera podpisu
    stacji ani diagnostyki relayera. Model przyjmuje dodatkowe pola (`extra=\"allow\"`),
    bo odpowiedź należy do backendu; do podpisania `StageApproval` potrzebujemy
    `batchId`, `stageId`, `reportHash` i `approvalDeadlineSuggested`.
    """

    commandId: str
    batchId: Hex32 | None = None
    batchNumber: str | None = None
    stageId: SafeInt | None = None
    station: str | None = None
    reportHash: Hex32 | None = None
    cid: str | None = None
    deadline: SafeInt | None = None
    approvalDeadlineSuggested: SafeInt | None = None
    approvalState: str | None = None
    domain: CandidateDomain | None = None


class QaApprovalRequest(StrictModel):
    """Treść `POST /api/v1/qa/candidates/{commandId}/approval`.

    Ścisła (`extra=\"forbid\"`), zgodna z `QaApprovalRequest` w OpenAPI: tylko
    `approvalDeadline` i 65-bajtowy podpis EIP-712 `StageApproval`. Buduj przez
    `build_qa_approval`, żeby podpisany `deadline` równał się `approvalDeadline`.
    """

    approvalDeadline: SafeInt
    signature: Signature65


class StageSubmission(StrictModel):
    """Treść `POST /api/v1/batches/{batchId}/stages`.

    Ścisła, bez nieznanych pól i bez niejawnych konwersji - wysyłamy dokładnie
    to, co zostało podpisane. Model buduj przez `build_stage_submission`, żeby
    `reportHash`, `deadline` i `signature` pochodziły z jednego podpisu. Raport to
    produkcja (`Report`, etapy 0..3) albo dostawa/checkpoint transportu
    (`DeliveryReport`, profil `profileDeliveryV1`, DEC-18).
    """

    report: Report | DeliveryReport
    stationCertificateId: Hex32
    reportHash: Hex32
    deadline: SafeInt
    signature: Signature65


#: Maksymalna liczba komponentów w jednym żądaniu (`linkBatchComponents` ≤ 50/tx).
MAX_COMPONENT_BATCH_IDS = 50


class ComponentLinkRequest(StrictModel):
    """Treść `POST /api/v1/batches/{batchId}/components` (DEC-18).

    Ścisła: 1..50 unikalnych `componentBatchIds` (`bytes32`). Backend dopina je
    przyrostowo (`linkBatchComponents` ≤ 50/tx); łączny limit części nie istnieje.
    """

    componentBatchIds: Annotated[
        list[Hex32], Field(min_length=1, max_length=MAX_COMPONENT_BATCH_IDS)
    ]

    @field_validator("componentBatchIds")
    @classmethod
    def _unique(cls, value: list[str]) -> list[str]:
        if len(set(value)) != len(value):
            raise ValueError("componentBatchIds muszą być unikalne")
        return value


class RecallRequest(StrictModel):
    """Treść `POST /api/v1/batches/{batchId}/recall` (DEC-18).

    Uzasadnienie akcji serwisowej: `reasonHash` (`bytes32`) i `reasonCid` (dokument
    powodu w IPFS). Ścisła, zgodna z `RecallRequest` w OpenAPI.
    """

    reasonHash: Hex32
    reasonCid: Annotated[str, StringConstraints(min_length=1, max_length=128)]


class GenealogyItem(ResponseModel):
    """Wpis listy komponentów albo „użyta w partiach” (DEC-18).

    Wspólny kształt `BatchComponentPageResponse.Item` dla `GET .../components`
    i `GET .../used-in`.
    """

    batchId: str | None = None
    batchNumber: str | None = None
    productType: str | None = None
    completed: bool | None = None
    recalled: bool | None = None
    txHash: str | None = None
    blockNumber: SafeInt | None = None
    blockTimestamp: SafeInt | None = None


class GenealogyPage(ResponseModel):
    """`200 ComponentPage`: strona genealogii (komponenty albo partie nadrzędne)."""

    items: list[GenealogyItem] = Field(default_factory=list)
    nextCursor: str | None = None
    projection: BatchProjection | None = None


class RecalledComponent(ResponseModel):
    """Pojedynczy komponent dotknięty akcją serwisową (`recalledComponents`, DEC-18)."""

    depth: int | None = None
    batchId: str | None = None
    batchNumber: str | None = None
    productType: str | None = None
    recallReasonHash: str | None = None
    recallReasonCid: str | None = None
    recallBlockNumber: SafeInt | None = None
    recallBlockTimestamp: SafeInt | None = None
    recallTxHash: str | None = None


class RecallStatus(ResponseModel):
    """`200 RecallStatus`: status wycofania partii, bezpośredni i przez komponenty."""

    batchId: str | None = None
    batchNumber: str | None = None
    directlyRecalled: bool | None = None
    anyComponentRecalled: bool | None = None
    recallReasonHash: str | None = None
    recallReasonCid: str | None = None
    recallBlockNumber: SafeInt | None = None
    recallBlockTimestamp: SafeInt | None = None
    recallTxHash: str | None = None
    recalledComponents: list[RecalledComponent] = Field(default_factory=list)
    projection: BatchProjection | None = None


class ImpactedBatch(ResponseModel):
    """Partia nadrzędna dotknięta wycofaniem komponentu (`impactedBatches`, DEC-18)."""

    depth: int | None = None
    batchId: str | None = None
    batchNumber: str | None = None
    productType: str | None = None
    completed: bool | None = None
    recalled: bool | None = None
    lastStageId: SafeInt | None = None
    lastStageCode: str | None = None
    lastOutcome: str | None = None
    lastCid: str | None = None
    lastBlockTimestamp: SafeInt | None = None


class RecallImpact(ResponseModel):
    """`200 RecallImpact`: propagacja akcji serwisowej w górę drzewa komponentów."""

    sourceBatchId: str | None = None
    sourceBatchNumber: str | None = None
    sourceProductType: str | None = None
    sourceRecalled: bool | None = None
    impactedBatches: list[ImpactedBatch] = Field(default_factory=list)
    projection: BatchProjection | None = None


class HistoryEntry(ResponseModel):
    """Wpis `GET /api/v1/batches/{batchId}/history` (publiczny).

    `outcome` to `COMPLETED`, `REJECTED` albo `IN_TRANSIT` (checkpoint transportu,
    DEC-18). `reportHash` i `cid` pozwalają powiązać wpis z raportem IPFS.
    """

    stageId: int
    stageCode: str | None = None
    outcome: str | None = None
    reportHash: str | None = None
    cid: str | None = None
    station: str | None = None
    qaOperator: str | None = None
    txHash: str | None = None
    blockNumber: SafeInt | None = None
    blockTimestamp: SafeInt | None = None
    txIndex: SafeInt | None = None
    logIndex: SafeInt | None = None
    confirmations: SafeInt | None = None
    confirmed: bool | None = None


class HistoryPage(ResponseModel):
    """`200 HistoryPage`: strona historii potwierdzonych etapów partii."""

    items: list[HistoryEntry] = Field(default_factory=list)
    nextCursor: str | None = None
    projection: BatchProjection | None = None


def build_stage_submission(
    report: Report | DeliveryReport,
    certificate: StationCertificate,
    *,
    deadline: int,
    signed: SignedTypedData,
) -> StageSubmission:
    """Buduje zgłoszenie etapu i sprawdza, że odpowiada podpisanemu zamiarowi.

    Zamiar stacji to digest EIP-712 `StageCompletion` (`docs/protocol.md`,
    „Idempotencja”). Dlatego przed wysłaniem sprawdzamy: typ podpisu, adres
    podpisującego, zgodność certyfikatu z raportem, etap w dozwolonych etapach
    certyfikatu oraz każdą podpisaną wartość (`batchId`, `stageId`, `reportHash`,
    `qaPassed`, `deadline`). Rozbieżność to `SubmissionError` - nie wysyłamy
    treści, która nie jest tym, co podpisano.
    """
    if signed.primaryType != "StageCompletion":
        raise SubmissionError(
            f"zgłoszenie etapu wymaga podpisu StageCompletion, a otrzymano {signed.primaryType}"
        )

    if signed.signer.lower() != report.stationAddress:
        raise SubmissionError("podpis pochodzi z innego adresu niż stationAddress w raporcie")

    if certificate.payload.stationAddress != report.stationAddress:
        raise SubmissionError("certyfikat dotyczy innej stacji niż raport")

    if report.stageId not in certificate.payload.allowedStageIds:
        raise SubmissionError(
            f"etap {report.stageId} nie jest dozwolony w certyfikacie "
            f"({certificate.payload.allowedStageIds})"
        )

    expected = StageCompletionMessage(
        batchId=report.batchId,
        stageId=report.stageId,
        reportHash=report_hash(report),
        qaPassed=report.qaPassed,
        deadline=deadline,
    )
    signed_fields = message_payload(expected)
    for field, value in signed_fields.items():
        if signed.message.get(field) != value:
            raise SubmissionError(
                f"podpisany {field}={signed.message.get(field)!r} nie odpowiada "
                f"raportowi ({value!r})"
            )

    return StageSubmission(
        report=report,
        stationCertificateId=certificate.payload.certificateId,
        reportHash=expected.reportHash,
        deadline=deadline,
        signature=signed.signature,
    )


def build_qa_approval(
    signed: SignedTypedData,
    *,
    batch_id: str,
    stage_id: int,
    report_hash: str,
    approval_deadline: int,
) -> QaApprovalRequest:
    """Buduje approval operatora i sprawdza, że odpowiada podpisanemu zamiarowi.

    Zamiar operatora to digest EIP-712 `StageApproval`. Approval dotyczy
    konkretnego raportu (hash), więc przed wysłaniem sprawdzamy typ podpisu i
    każdą podpisaną wartość (`batchId`, `stageId`, `reportHash`, `deadline`).
    `approvalDeadline` w żądaniu musi równać się podpisanemu `deadline`
    (`docs/protocol.md`, `docs/quality-approval.md`). Nie buduj approval z
    podpisu stacji (`StageCompletion`) ani z innego etapu.
    """
    if signed.primaryType != "StageApproval":
        raise SubmissionError(
            f"approval wymaga podpisu StageApproval, a otrzymano {signed.primaryType}"
        )

    expected = StageApprovalMessage(
        batchId=batch_id,
        stageId=stage_id,
        reportHash=report_hash,
        deadline=approval_deadline,
    )
    for field, value in message_payload(expected).items():
        if signed.message.get(field) != value:
            raise SubmissionError(
                f"podpisany {field}={signed.message.get(field)!r} nie odpowiada "
                f"kandydatowi ({value!r})"
            )

    return QaApprovalRequest(
        approvalDeadline=approval_deadline,
        signature=signed.signature,
    )


def _normalize_base_url(base_url: str) -> str:
    """Sprawdza adres backendu i usuwa końcowe ukośniki."""
    if not isinstance(base_url, str) or not base_url.startswith(("http://", "https://")):
        raise ValueError("adres backendu musi zaczynać się od http:// albo https://")
    normalized = base_url.rstrip("/")
    if normalized in {"http:", "https:"}:
        raise ValueError("adres backendu nie może być pusty")
    return normalized


class SimulatorApiClient:
    """Synchroniczny klient backendu dla jednego przebiegu symulacji.

    ``client`` i ``sleep`` służą do wstrzykiwania w testach (transport bez sieci
    i atrapa zegara). Klient wstrzyknięty nie jest zamykany przez ``close()`` -
    zamykamy tylko ten, który sami utworzyliśmy.

    Logi i komunikaty błędów nie zawierają tokenu, klucza prywatnego ani treści
    raportu; podajemy ścieżkę, status HTTP, kod domenowy i `correlationId`.
    """

    def __init__(
        self,
        base_url: str,
        *,
        token: str | None = None,
        timeout: float = DEFAULT_TIMEOUT_SECONDS,
        max_attempts: int = DEFAULT_MAX_ATTEMPTS,
        backoff_seconds: float = DEFAULT_BACKOFF_SECONDS,
        max_backoff_seconds: float = DEFAULT_MAX_BACKOFF_SECONDS,
        client: httpx.Client | None = None,
        sleep: Callable[[float], None] = time.sleep,
    ) -> None:
        self._base_url = _normalize_base_url(base_url)
        if token is not None and not token.strip():
            raise ValueError("token Bearer nie może być pusty; użyj None, gdy go nie ma")
        self._token = token
        if timeout <= 0:
            raise ValueError("timeout musi być dodatni")
        if max_attempts < 1:
            raise ValueError("max_attempts musi być co najmniej 1")
        if backoff_seconds < 0 or max_backoff_seconds < 0:
            raise ValueError("opóźnienia retry nie mogą być ujemne")
        self._timeout = timeout
        self._max_attempts = max_attempts
        self._backoff_seconds = backoff_seconds
        self._max_backoff_seconds = max_backoff_seconds
        self._sleep = sleep
        self._owns_client = client is None
        self._client = client if client is not None else httpx.Client(timeout=timeout)

    @property
    def base_url(self) -> str:
        """Adres backendu bez końcowego ukośnika."""
        return self._base_url

    def command_status_url(self, command_id: str) -> str:
        """Adres odczytu statusu polecenia (`GET /api/v1/commands/{commandId}`)."""
        return self._base_url + COMMANDS_PATH.format(command_id=command_id)

    def submit_stage(self, batch_id: str, submission: StageSubmission) -> CommandAccepted:
        """Wysyła podpisany raport etapu i zwraca przyjęte polecenie (`202`).

        Sprawdza spójność ścieżki z raportem, bo `batchId` w URL musi zgadzać
        się z raportem. Backend odpowiada `202` także dla `qaPassed=false`.
        """
        path_batch_id = batch_id.strip().lower() if isinstance(batch_id, str) else ""
        if not re.fullmatch(HEX_32_PATTERN, path_batch_id):
            raise ValueError("batchId w ścieżce musi być 0x + 64 znaki hex")
        if submission.report.batchId != path_batch_id:
            raise SubmissionError("batchId w ścieżce nie zgadza się z raportem")

        response = self._request(
            "POST",
            STAGES_PATH.format(batch_id=path_batch_id),
            body=submission.model_dump(mode="json"),
            expected_status=HTTP_ACCEPTED,
        )
        return self._parse(response, CommandAccepted, "202 CommandAccepted")

    def get_command(self, command_id: str) -> CommandStatus:
        """Odczytuje status polecenia (`GET /api/v1/commands/{commandId}`).

        Endpoint jest prywatny (właściciel albo Admin), więc potrzebny jest
        token Bearer. `404` oznacza nieznane polecenie.
        """
        response = self._request(
            "GET",
            COMMANDS_PATH.format(command_id=self._require_command_id(command_id)),
            expected_status=HTTP_OK,
        )
        return self._parse(response, CommandStatus, "200 CommandStatus")

    def create_challenge(self, address: str) -> AuthChallenge:
        """Pobiera wiadomość SIWE do podpisu (`POST /api/v1/auth/challenges`).

        Challenge jest jednorazowy; adres podajemy małymi literami, tak jak
        zapisuje go backend. Podpis tworzy `signing.sign_siwe_message` (EIP-191).
        """
        normalized = address.strip().lower() if isinstance(address, str) else ""
        if not re.fullmatch(ADDRESS_PATTERN, normalized):
            raise ValueError("address musi być adresem 0x + 40 znaków hex")
        response = self._request(
            "POST",
            CHALLENGES_PATH,
            body={"address": normalized},
            expected_status=HTTP_OK,
        )
        return self._parse(response, AuthChallenge, "200 AuthChallenge")

    def create_session(self, challenge_id: str, message: str, signature: str) -> AuthSession:
        """Wymienia podpisany challenge na token Bearer (`POST /api/v1/auth/sessions`).

        Token zwracamy raz; klient trzyma go w pamięci (nie w plikach ani logach).
        """
        text = challenge_id.strip() if isinstance(challenge_id, str) else ""
        if not text:
            raise ValueError("challengeId nie może być pusty")
        if not isinstance(message, str) or not message:
            raise ValueError("message nie może być puste")
        response = self._request(
            "POST",
            SESSIONS_PATH,
            body={"challengeId": text, "message": message, "signature": signature},
            expected_status=HTTP_OK,
        )
        return self._parse(response, AuthSession, "200 AuthSession")

    def create_batch(
        self,
        idempotency_key: str,
        *,
        product_type: str | None = None,
        component_batch_ids: Sequence[str] | None = None,
        dpp_metadata: Mapping[str, object] | None = None,
    ) -> CommandAccepted:
        """Tworzy partię (`POST /api/v1/batches`); wymaga tokenu i `Idempotency-Key`.

        Backend sam nadaje numer `B-RRRR-NNNN`; odpowiedź `202` zawiera `batchNumber`
        i `batchId`. Ponowienie tego samego klucza z tą samą treścią zwraca to samo
        polecenie, a z inną treścią - `409 IDEMPOTENCY_CONFLICT`.

        Pola DEC-18 są opcjonalne (starsze żądania `{}` pozostają ważne): `productType`
        (`^[A-Z0-9_-]{2,32}$`), początkowe `componentBatchIds` (1..50, unikalne) oraz
        `dppMetadata` (dokument paszportu produktu; backend kanonizuje JCS, przypina
        w IPFS i zapisuje `dppMetadataHash`/`dppIpfsCid`).
        """
        if self._token is None:
            raise ValueError("tworzenie partii wymaga tokenu Bearer operatora")
        key = self._require_idempotency_key(idempotency_key)
        body: dict[str, object] = {}
        if product_type is not None:
            body["productType"] = self._require_product_type(product_type)
        if component_batch_ids is not None:
            body["componentBatchIds"] = self._require_component_ids(component_batch_ids)
        if dpp_metadata is not None:
            body["dppMetadata"] = dict(dpp_metadata)
        response = self._request(
            "POST",
            BATCHES_PATH,
            body=body,
            expected_status=HTTP_ACCEPTED,
            extra_headers={"Idempotency-Key": key},
        )
        return self._parse(response, CommandAccepted, "202 CommandAccepted")

    def link_components(
        self,
        batch_id: str,
        component_batch_ids: Sequence[str],
        *,
        idempotency_key: str,
    ) -> CommandAccepted:
        """Dopina komponenty do partii (`POST .../components`, DEC-18).

        Wymaga tokenu operatora (`OPERATOR_ROLE`) i `Idempotency-Key`. `202` oznacza
        przyjęcie polecenia `LINK_COMPONENTS`, nie zmianę projekcji - potwierdza ją
        indexer po zdarzeniu łańcuchowym.
        """
        if self._token is None:
            raise ValueError("dopięcie komponentów wymaga tokenu Bearer operatora")
        text = self._require_batch_id(batch_id)
        request = ComponentLinkRequest(
            componentBatchIds=self._require_component_ids(component_batch_ids)
        )
        response = self._request(
            "POST",
            COMPONENTS_PATH.format(batch_id=text),
            body=request.model_dump(mode="json"),
            expected_status=HTTP_ACCEPTED,
            extra_headers={"Idempotency-Key": self._require_idempotency_key(idempotency_key)},
        )
        return self._parse(response, CommandAccepted, "202 CommandAccepted")

    def recall_batch(
        self,
        batch_id: str,
        *,
        reason_hash: str,
        reason_cid: str,
        idempotency_key: str,
    ) -> CommandAccepted:
        """Ogłasza akcję serwisową (`POST .../recall`, DEC-18).

        Wymaga tokenu (`OPERATOR_ROLE` albo `QA_INSPECTOR_ROLE`) i `Idempotency-Key`.
        Uzasadnienie: `reasonHash` (`bytes32`) i `reasonCid` (dokument powodu w IPFS).
        """
        if self._token is None:
            raise ValueError("akcja serwisowa wymaga tokenu Bearer")
        text = self._require_batch_id(batch_id)
        request = RecallRequest(reasonHash=reason_hash.lower(), reasonCid=reason_cid)
        response = self._request(
            "POST",
            RECALL_PATH.format(batch_id=text),
            body=request.model_dump(mode="json"),
            expected_status=HTTP_ACCEPTED,
            extra_headers={"Idempotency-Key": self._require_idempotency_key(idempotency_key)},
        )
        return self._parse(response, CommandAccepted, "202 CommandAccepted")

    def get_batch_projection(self, batch_id: str) -> BatchResponse:
        """Odczytuje publiczną projekcję partii (`GET /api/v1/batches/{batchId}`).

        Endpoint nie wymaga tokenu. `nextStage` jest `None` dla zakończonej partii,
        a `projection.stale` mówi, czy indexer nadąża - na tej podstawie runner
        czeka na potwierdzenie bez oznaczania niezweryfikowanego stanu jako gotowego.
        """
        text = batch_id.strip().lower() if isinstance(batch_id, str) else ""
        if not re.fullmatch(HEX_32_PATTERN, text):
            raise ValueError("batchId musi być 0x + 64 znaki hex")
        response = self._request(
            "GET",
            BATCH_PATH.format(batch_id=text),
            expected_status=HTTP_OK,
        )
        return self._parse(response, BatchResponse, "200 BatchResponse")

    def get_batch_components(
        self,
        batch_id: str,
        *,
        product_type: str | None = None,
        limit: int | None = None,
        cursor: str | None = None,
    ) -> GenealogyPage:
        """Strona komponentów partii (`GET .../components`, publiczna, DEC-18).

        Relacja wiele-do-wielu; opcjonalny filtr `productType` i paginacja
        (`limit`/`cursor`). Zwraca stronę `GenealogyPage`.
        """
        return self._genealogy_page(
            COMPONENTS_PATH, batch_id, product_type=product_type, limit=limit, cursor=cursor
        )

    def get_batch_used_in(
        self,
        batch_id: str,
        *,
        product_type: str | None = None,
        limit: int | None = None,
        cursor: str | None = None,
    ) -> GenealogyPage:
        """Strona partii nadrzędnych (`GET .../used-in`, publiczna, DEC-18).

        Genealogia odwrotna: `batch_id` to identyfikator komponentu, a wynik to
        partie, w których go użyto.
        """
        return self._genealogy_page(
            USED_IN_PATH, batch_id, product_type=product_type, limit=limit, cursor=cursor
        )

    def get_recall_status(self, batch_id: str) -> RecallStatus:
        """Status wycofania partii (`GET .../recall-status`, publiczna, DEC-18).

        `directlyRecalled` mówi o bezpośrednim wycofaniu, `anyComponentRecalled`
        o wycofaniu dowolnego komponentu podrzędnego.
        """
        text = self._require_public_batch_id(batch_id)
        response = self._request(
            "GET", RECALL_STATUS_PATH.format(batch_id=text), expected_status=HTTP_OK
        )
        return self._parse(response, RecallStatus, "200 RecallStatus")

    def get_batch_impact(self, batch_id: str) -> RecallImpact:
        """Wpływ wycofania komponentu (`GET .../impact`, publiczna, DEC-18).

        Rekurencyjna propagacja akcji serwisowej w górę drzewa komponentów.
        """
        text = self._require_public_batch_id(batch_id)
        response = self._request(
            "GET", IMPACT_PATH.format(batch_id=text), expected_status=HTTP_OK
        )
        return self._parse(response, RecallImpact, "200 RecallImpact")

    def get_batch_history(
        self, batch_id: str, *, limit: int | None = None, cursor: str | None = None
    ) -> HistoryPage:
        """Historia potwierdzonych etapów partii (`GET .../history`, publiczna).

        Wpisy `IN_TRANSIT` (checkpointy transportu, DEC-18) mają `outcome=IN_TRANSIT`.
        """
        text = self._require_public_batch_id(batch_id)
        response = self._request(
            "GET",
            self._with_query(HISTORY_PATH.format(batch_id=text), limit=limit, cursor=cursor),
            expected_status=HTTP_OK,
        )
        return self._parse(response, HistoryPage, "200 HistoryPage")

    def _genealogy_page(
        self,
        path: str,
        batch_id: str,
        *,
        product_type: str | None,
        limit: int | None,
        cursor: str | None,
    ) -> GenealogyPage:
        """Wspólny odczyt stron genealogii (`components`/`used-in`)."""
        text = self._require_public_batch_id(batch_id)
        if product_type is not None:
            product_type = self._require_product_type(product_type)
        response = self._request(
            "GET",
            self._with_query(
                path.format(batch_id=text),
                limit=limit,
                cursor=cursor,
                productType=product_type,
            ),
            expected_status=HTTP_OK,
        )
        return self._parse(response, GenealogyPage, "200 ComponentPage")

    @staticmethod
    def _require_public_batch_id(batch_id: str) -> str:
        """Waliduje `batchId` dla publicznego odczytu (`0x` + 64 hex)."""
        text = batch_id.strip().lower() if isinstance(batch_id, str) else ""
        if not re.fullmatch(HEX_32_PATTERN, text):
            raise ValueError("batchId musi być 0x + 64 znaki hex")
        return text

    @staticmethod
    def _with_query(path: str, **params: object) -> str:
        """Dokleja do ścieżki niepuste parametry zapytania (paginacja, filtr)."""
        pairs = {
            key: value
            for key, value in params.items()
            if value is not None and value != ""
        }
        if not pairs:
            return path
        return f"{path}?{urlencode(pairs)}"

    def get_qa_candidate(self, command_id: str) -> QaCandidate:
        """Odczytuje kandydata QA (`GET /api/v1/qa/candidates/{commandId}`).

        Endpoint jest chroniony (`QA_INSPECTOR_ROLE`), więc potrzebny token Bearer
        operatora zmiany. Odpowiedź nie zawiera podpisu stacji ani diagnostyki
        relayera; `404` oznacza nieznane polecenie.
        """
        if self._token is None:
            raise ValueError("odczyt kandydata QA wymaga tokenu Bearer operatora")
        response = self._request(
            "GET",
            QA_CANDIDATE_PATH.format(command_id=self._require_command_id(command_id)),
            expected_status=HTTP_OK,
        )
        return self._parse(response, QaCandidate, "200 QaCandidate")

    def submit_qa_approval(
        self, command_id: str, approval: QaApprovalRequest
    ) -> CommandStatus:
        """Wysyła approval operatora (`POST .../approval`) i zwraca status polecenia.

        Backend odzyskuje adres z podpisu i sprawdza sesję, aktualną rolę QA oraz
        deadline. `200` zwraca też idempotentne powtórzenie tego samego operatora;
        `403` (brak roli / zły podpis / adres stacji), `409` (konflikt approval) i
        `410` (wygasły kandydat) opisują odrzucenie. Approval dotyczy raportu
        (hash), nie pojedynczej próby; retry wysyła identyczne bajty.
        """
        if self._token is None:
            raise ValueError("approval wymaga tokenu Bearer operatora zmiany (rola QA)")
        response = self._request(
            "POST",
            QA_APPROVAL_PATH.format(command_id=self._require_command_id(command_id)),
            body=approval.model_dump(mode="json"),
            expected_status=HTTP_OK,
        )
        return self._parse(response, CommandStatus, "200 CommandStatus")

    def close(self) -> None:
        """Zamyka klienta HTTP, jeśli należy do tego obiektu."""
        if self._owns_client:
            self._client.close()

    def __enter__(self) -> SimulatorApiClient:
        return self

    def __exit__(self, *exc_info: object) -> None:
        self.close()

    # --- wewnętrzne ---

    @staticmethod
    def _require_command_id(command_id: str) -> str:
        """Waliduje `commandId`: niepusty identyfikator bez spacji i `/`."""
        text = command_id.strip() if isinstance(command_id, str) else ""
        if not text or "/" in text or any(character.isspace() for character in text):
            raise ValueError("commandId musi być niepustym identyfikatorem bez spacji i '/'")
        return text

    @staticmethod
    def _require_idempotency_key(idempotency_key: str) -> str:
        """Waliduje `Idempotency-Key`: 8..128 znaków po przycięciu."""
        key = idempotency_key.strip() if isinstance(idempotency_key, str) else ""
        if not 8 <= len(key) <= 128:
            raise ValueError("Idempotency-Key musi mieć 8..128 znaków")
        return key

    @staticmethod
    def _require_batch_id(batch_id: str) -> str:
        """Waliduje `batchId` w ścieżce: `0x` + 64 znaki hex (małymi literami)."""
        text = batch_id.strip().lower() if isinstance(batch_id, str) else ""
        if not re.fullmatch(HEX_32_PATTERN, text):
            raise ValueError("batchId musi być 0x + 64 znaki hex")
        return text

    @staticmethod
    def _require_product_type(product_type: str) -> str:
        """Waliduje `productType` (`^[A-Z0-9_-]{2,32}$`, DEC-18)."""
        if not isinstance(product_type, str) or not re.fullmatch(
            PRODUCT_TYPE_PATTERN, product_type
        ):
            raise ValueError("productType musi pasować do ^[A-Z0-9_-]{2,32}$")
        return product_type

    @staticmethod
    def _require_component_ids(component_batch_ids: Sequence[str]) -> list[str]:
        """Waliduje listę `componentBatchIds`: 1..50 unikalnych `bytes32` (małe litery)."""
        if isinstance(component_batch_ids, (str, bytes)):
            raise ValueError("componentBatchIds musi być listą identyfikatorów bytes32")
        ids = [str(item).lower() for item in component_batch_ids]
        if not 1 <= len(ids) <= MAX_COMPONENT_BATCH_IDS:
            raise ValueError(
                f"componentBatchIds musi mieć 1..{MAX_COMPONENT_BATCH_IDS} pozycji"
            )
        if len(set(ids)) != len(ids):
            raise ValueError("componentBatchIds muszą być unikalne")
        for item in ids:
            if not re.fullmatch(HEX_32_PATTERN, item):
                raise ValueError("componentBatchIds muszą być bytes32 (0x + 64 hex)")
        return ids

    def _headers(self) -> dict[str, str]:
        """Nagłówki żądania: JSON, User-Agent i opcjonalny token Bearer."""
        headers = {
            "Accept": "application/json",
            "Content-Type": "application/json",
            "User-Agent": f"supply-chain-simulator/{__version__}",
        }
        if self._token is not None:
            headers["Authorization"] = f"Bearer {self._token}"
        return headers

    def _retry_delay(self, attempt: int, response: httpx.Response | None = None) -> float:
        """Opóźnienie przed kolejną próbą; `Retry-After` ma pierwszeństwo."""
        if response is not None:
            header = response.headers.get("Retry-After", "").strip()
            if header.isdigit():
                return min(float(header), self._max_backoff_seconds)
        return min(self._backoff_seconds * 2 ** (attempt - 1), self._max_backoff_seconds)

    def _request(
        self,
        method: str,
        path: str,
        *,
        body: dict[str, object] | None = None,
        expected_status: int,
        extra_headers: dict[str, str] | None = None,
    ) -> httpx.Response:
        """Wykonuje żądanie i ponawia je identycznie po awarii przejściowej.

        Te same bajty w każdej próbie: podpis jest tożsamością zamiaru stacji
        (brak nonce), więc retry nie może zmienić raportu ani deadline'u.
        """
        attempt = 0
        while True:
            attempt += 1
            try:
                headers = self._headers()
                if extra_headers:
                    headers.update(extra_headers)
                response = self._client.request(
                    method,
                    self._base_url + path,
                    json=body,
                    headers=headers,
                )
            except httpx.TimeoutException:
                failure = f"timeout {self._timeout:g}s na {path}"
            except httpx.TransportError as exc:
                failure = f"błąd transportu na {path}: {exc}"
            else:
                if response.status_code == expected_status:
                    return response
                if response.status_code in RETRY_STATUS_CODES and attempt < self._max_attempts:
                    self._sleep(self._retry_delay(attempt, response))
                    continue
                raise self._api_error(response, path)

            if attempt >= self._max_attempts:
                raise ApiError(
                    f"{failure}; odczytaj status polecenia albo ponów to samo żądanie "
                    "(identyczna treść i podpis, bez nowego raportu)",
                )
            self._sleep(self._retry_delay(attempt))

    def _problem(self, response: httpx.Response) -> ProblemDetails:
        """Odczytuje `application/problem+json`; brak treści to pusty model."""
        content_type = response.headers.get("Content-Type", "").lower()
        if "json" not in content_type:
            return ProblemDetails()
        try:
            return ProblemDetails(**response.json())
        except (TypeError, ValueError, ValidationError):
            return ProblemDetails()

    def _api_error(self, response: httpx.Response, path: str) -> ApiError:
        """Zamienia odpowiedź błędu na `ApiError` z kodem i korelacją."""
        problem = self._problem(response)
        parts = [f"backend zwrócił {response.status_code} na {path}"]
        if problem.code:
            parts.append(problem.code)
        if problem.detail:
            parts.append(str(problem.detail))
        if problem.correlationId:
            parts.append(f"correlationId={problem.correlationId}")
        if response.status_code == 409 and problem.code == "STAGE_ALREADY_PENDING":
            parts.append(
                "dla tego (batchId, stageId) jest aktywne polecenie: powtórz identyczne "
                "żądanie albo odczytaj status, nie twórz nowego raportu"
            )
        if response.status_code == 429:
            parts.append("limit żądań: ponów po terminie z retryAllowedAfter")
        if response.status_code == 503:
            parts.append("backend nie przyjął polecenia trwale; bez nowego raportu")
        return ApiError(
            "; ".join(parts),
            status=response.status_code,
            code=problem.code,
            correlation_id=problem.correlationId,
        )

    def _parse(
        self,
        response: httpx.Response,
        model: type[ResponseT],
        label: str,
    ) -> ResponseT:
        """Waliduje odpowiedź modelem; niezgodność to `ApiError` (fail-closed)."""
        try:
            return model(**response.json())
        except (TypeError, ValueError, ValidationError) as exc:
            raise ApiError(
                f"odpowiedź {label} niezgodna z modelem: {exc}",
                status=response.status_code,
            ) from exc
