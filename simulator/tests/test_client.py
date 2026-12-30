"""Testy klienta HTTP i budowy zgłoszenia etapu (szkic klienta, T010).

Testy nie używają sieci: transport jest atrapą (`httpx.MockTransport`), a zegar
retry wstrzykujemy, więc testy nie śpią. Sprawdzają metodę, ścieżkę, nagłówki,
treść JSON, liczbę żądań oraz to, że retry wysyła **identyczne bajty**
(brak nonce stacji, `docs/protocol.md`).
"""

from __future__ import annotations

import json

import httpx
import pytest
from pydantic import ValidationError
from supply_chain_simulator.canonical import report_hash
from supply_chain_simulator.client import (
    DEFAULT_MAX_BACKOFF_SECONDS,
    DEFAULT_BACKOFF_SECONDS,
    ApiError,
    QaApprovalRequest,
    SimulatorApiClient,
    StageSubmission,
    SubmissionError,
    build_qa_approval,
    build_stage_submission,
)
from supply_chain_simulator.models import Report
from supply_chain_simulator.vector import (
    ANVIL_ADDRESS_2,
    VECTOR_CONTRACT,
    VECTOR_DEADLINE,
    load_certificate_fixture,
    signed_stage_approval,
    signed_station_completion,
    vector_domain,
    vector_report,
)

BASE_URL = "https://backend.test"
BATCH_ID = vector_report().batchId
STAGES_PATH = f"/api/v1/batches/{BATCH_ID}/stages"
COMMAND_ID = "6f1b0f0e-6a5f-4a1f-9f8f-2b9c1d2e3f40"


class FakeBackend:
    """Atrapa backendu: zapisuje żądania i zwraca przygotowane odpowiedzi.

    Kolejne wywołania dostają kolejne odpowiedzi z listy; ostatnia powtarza się
    dalej, żeby dało się sprawdzić limit prób. `Exception` na liście jest
    podnoszony (timeout transportu bez sieci).
    """

    def __init__(self, *responses: httpx.Response | Exception) -> None:
        if not responses:
            raise ValueError("potrzebna co najmniej jedna odpowiedź")
        self.requests: list[httpx.Request] = []
        self.sleeps: list[float] = []
        self._responses = list(responses)

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        index = min(len(self.requests) - 1, len(self._responses) - 1)
        response = self._responses[index]
        if isinstance(response, Exception):
            raise response
        return response

    @property
    def bodies(self) -> list[bytes]:
        """Treści kolejnych żądań - dowód, że retry nie zmienia bajtów."""
        return [request.content for request in self.requests]

    def client(self, **overrides: object) -> SimulatorApiClient:
        """Klient wskazujący na atrapę: bez sieci i bez prawdziwego snu."""
        return SimulatorApiClient(
            BASE_URL,
            token="test-token",
            client=httpx.Client(transport=httpx.MockTransport(self)),
            sleep=self.sleeps.append,
            **overrides,
        )


def accepted(command_id: str = COMMAND_ID) -> httpx.Response:
    """Odpowiedź `202 CommandAccepted`."""
    return httpx.Response(
        202,
        json={"commandId": command_id, "statusUrl": f"/api/v1/commands/{command_id}"},
    )


def problem(status: int, code: str, detail: str = "szczegół błędu") -> httpx.Response:
    """Odpowiedź błędu jako `application/problem+json`."""
    return httpx.Response(
        status,
        json={
            "type": f"https://errors.test/{code}",
            "title": "Blad domenowy",
            "status": status,
            "code": code,
            "detail": detail,
            "correlationId": "corr-123",
        },
        headers={"Content-Type": "application/problem+json"},
    )


def command_status(status: str = "CONFIRMED", **extra: object) -> httpx.Response:
    """Odpowiedź `200 CommandStatus`."""
    return httpx.Response(200, json={"commandId": COMMAND_ID, "status": status, **extra})


def submission(deadline: int = VECTOR_DEADLINE) -> StageSubmission:
    """Zgłoszenie etapu zbudowane z wektora podpisu (stacja Anvil #1)."""
    report = vector_report()
    return build_stage_submission(
        report,
        load_certificate_fixture(),
        deadline=deadline,
        signed=signed_station_completion(vector_domain(), report),
    )


def test_submit_stage_sends_signed_report_once() -> None:
    backend = FakeBackend(accepted())
    with backend.client() as client:
        result = client.submit_stage(BATCH_ID, submission())

    assert result.commandId == COMMAND_ID
    assert len(backend.requests) == 1

    request = backend.requests[0]
    assert request.method == "POST"
    assert str(request.url) == BASE_URL + STAGES_PATH
    assert request.headers["Authorization"] == "Bearer test-token"
    assert request.headers["Content-Type"] == "application/json"

    body = json.loads(backend.bodies[0])
    assert set(body) == {"report", "stationCertificateId", "reportHash", "deadline", "signature"}
    assert body["report"] == vector_report().model_dump(mode="json")
    assert body["reportHash"] == report_hash(vector_report())
    assert body["deadline"] == VECTOR_DEADLINE
    assert body["signature"] == submission().signature
    # W treści żądania nie ma klucza prywatnego ani pliku klucza stacji.
    assert "privateKey" not in backend.bodies[0].decode("utf-8")


def test_submit_stage_rejects_path_batch_id_mismatch() -> None:
    backend = FakeBackend(accepted())
    with pytest.raises(SubmissionError):
        backend.client().submit_stage("0x" + "11" * 32, submission())
    assert backend.requests == []


def test_submit_stage_rejects_invalid_path_batch_id() -> None:
    backend = FakeBackend(accepted())
    with pytest.raises(ValueError):
        backend.client().submit_stage("B-2026-0001", submission())
    assert backend.requests == []


def test_retry_after_unavailable_repeats_identical_bytes() -> None:
    backend = FakeBackend(problem(503, "TEMPORARY_UNAVAILABLE"), accepted())
    with backend.client() as client:
        result = client.submit_stage(BATCH_ID, submission())

    assert result.commandId == COMMAND_ID
    assert len(backend.requests) == 2
    assert backend.bodies[0] == backend.bodies[1]
    assert backend.sleeps == [DEFAULT_BACKOFF_SECONDS]


def test_retry_honours_retry_after_header() -> None:
    limited = problem(429, "RATE_LIMITED")
    limited.headers["Retry-After"] = "2"
    backend = FakeBackend(limited, accepted())

    with backend.client() as client:
        client.submit_stage(BATCH_ID, submission())

    assert backend.sleeps == [2.0]
    assert len(backend.requests) == 2


def test_retry_delay_is_capped_by_max_backoff() -> None:
    limited = problem(429, "RATE_LIMITED")
    limited.headers["Retry-After"] = "999"
    backend = FakeBackend(limited, accepted())

    with backend.client() as client:
        client.submit_stage(BATCH_ID, submission())

    assert backend.sleeps == [DEFAULT_MAX_BACKOFF_SECONDS]


def test_retry_stops_after_max_attempts() -> None:
    backend = FakeBackend(problem(503, "TEMPORARY_UNAVAILABLE"))
    with pytest.raises(ApiError) as excinfo:
        backend.client(max_attempts=3).submit_stage(BATCH_ID, submission())

    error = excinfo.value
    assert error.status == 503
    assert error.code == "TEMPORARY_UNAVAILABLE"
    assert error.correlation_id == "corr-123"
    assert len(backend.requests) == 3
    assert len(backend.sleeps) == 2
    assert "TEMPORARY_UNAVAILABLE" in str(error)
    assert "trwale" in str(error)


def test_timeout_is_retried_with_same_bytes_and_no_new_report() -> None:
    timeout = httpx.TimeoutException("timeout transportu")
    backend = FakeBackend(timeout, timeout, timeout)

    with pytest.raises(ApiError) as excinfo:
        backend.client(max_attempts=3).submit_stage(BATCH_ID, submission())

    assert len(backend.requests) == 3
    assert len({body for body in backend.bodies}) == 1
    message = str(excinfo.value)
    assert "timeout" in message
    assert "identyczna" in message
    assert excinfo.value.status is None


def test_station_not_active_is_not_retried() -> None:
    backend = FakeBackend(problem(403, "STATION_NOT_ACTIVE"))

    with pytest.raises(ApiError) as excinfo:
        backend.client().submit_stage(BATCH_ID, submission())

    assert excinfo.value.status == 403
    assert excinfo.value.code == "STATION_NOT_ACTIVE"
    assert len(backend.requests) == 1
    assert backend.sleeps == []


def test_stage_already_pending_explains_the_rule() -> None:
    backend = FakeBackend(problem(409, "STAGE_ALREADY_PENDING"))

    with pytest.raises(ApiError) as excinfo:
        backend.client().submit_stage(BATCH_ID, submission())

    assert excinfo.value.status == 409
    assert "aktywne polecenie" in str(excinfo.value)
    assert len(backend.requests) == 1


def test_invalid_submission_is_rejected_before_request() -> None:
    backend = FakeBackend(accepted())

    with pytest.raises(ValidationError):
        StageSubmission(
            report=vector_report(),
            stationCertificateId="0x" + "22" * 32,
            reportHash=report_hash(vector_report()),
            deadline=VECTOR_DEADLINE,
            signature="0x" + "33" * 65,
            extraField=1,
        )
    assert backend.requests == []


def test_get_command_reads_status_from_protocol_path() -> None:
    backend = FakeBackend(command_status("READY_TO_SUBMIT", retryAllowedAfter=1_800_000_700))

    with backend.client() as client:
        status = client.get_command(COMMAND_ID)

    assert status.commandId == COMMAND_ID
    assert status.status == "READY_TO_SUBMIT"
    assert status.retryAllowedAfter == 1_800_000_700
    assert status.is_terminal() is False
    assert status.is_confirmed() is False
    assert status.is_rejected() is False

    request = backend.requests[0]
    assert request.method == "GET"
    assert str(request.url) == f"{BASE_URL}/api/v1/commands/{COMMAND_ID}"


def test_command_status_reads_failure_code() -> None:
    """`FAILED` niesie powód w polu `failureCode` (nazwa z OpenAPI i backendu)."""
    backend = FakeBackend(command_status("FAILED", failureCode="REVERT"))

    with backend.client() as client:
        status = client.get_command(COMMAND_ID)

    assert status.status == "FAILED"
    assert status.failureCode == "REVERT"
    assert status.is_terminal() is True


def test_command_accepted_reads_type_and_status() -> None:
    """`202` niesie `type` i `status` zgodnie z OpenAPI."""
    response = httpx.Response(
        202,
        json={
            "commandId": COMMAND_ID,
            "type": "STAGE",
            "status": "ACCEPTED",
            "statusUrl": f"/api/v1/commands/{COMMAND_ID}",
        },
    )
    backend = FakeBackend(response)

    with backend.client() as client:
        result = client.submit_stage(BATCH_ID, submission())

    assert result.type == "STAGE"
    assert result.status == "ACCEPTED"


def test_confirmed_rejected_command_is_terminal_and_does_not_move_batch() -> None:
    backend = FakeBackend(command_status("CONFIRMED", outcome="REJECTED"))

    with backend.client() as client:
        status = client.get_command(COMMAND_ID)

    assert status.is_terminal() is True
    assert status.is_confirmed() is True
    assert status.is_rejected() is True


def test_unknown_command_status_is_rejected() -> None:
    backend = FakeBackend(command_status("CANCELLED"))

    with pytest.raises(ApiError) as excinfo:
        backend.client().get_command(COMMAND_ID)

    assert excinfo.value.status == 200
    assert "niezgodna z modelem" in str(excinfo.value)
    assert len(backend.requests) == 1


def test_missing_command_returns_not_found_error() -> None:
    backend = FakeBackend(problem(404, "COMMAND_NOT_FOUND"))

    with pytest.raises(ApiError) as excinfo:
        backend.client().get_command(COMMAND_ID)

    assert excinfo.value.status == 404
    assert excinfo.value.code == "COMMAND_NOT_FOUND"


def test_command_id_with_slash_is_rejected() -> None:
    backend = FakeBackend(command_status())

    with pytest.raises(ValueError):
        backend.client().get_command("../commands/1")
    assert backend.requests == []


def test_extra_response_fields_do_not_break_the_client() -> None:
    response = httpx.Response(
        202,
        json={
            "commandId": COMMAND_ID,
            "status": "ACCEPTED",
            "statusUrl": f"/api/v1/commands/{COMMAND_ID}",
            "correlationId": "corr-999",
            "nowePole": {"przyszle": True},
        },
    )
    backend = FakeBackend(response)

    with backend.client() as client:
        result = client.submit_stage(BATCH_ID, submission())

    assert result.commandId == COMMAND_ID
    assert result.statusUrl == f"/api/v1/commands/{COMMAND_ID}"


def test_command_status_url_uses_protocol_path() -> None:
    backend = FakeBackend(accepted())
    client = backend.client()

    assert client.base_url == BASE_URL
    assert client.command_status_url(COMMAND_ID) == f"{BASE_URL}/api/v1/commands/{COMMAND_ID}"
    assert SimulatorApiClient("https://backend.test/").base_url == BASE_URL


def test_create_challenge_posts_lowercased_address() -> None:
    backend = FakeBackend(
        httpx.Response(
            200, json={"challengeId": "chal-1", "message": "siwe msg", "expiresAt": 1_800_000_300}
        )
    )
    with backend.client() as client:
        challenge = client.create_challenge("0x70997970C51812dc3A010C7d01b50e0d17dc79C8")

    assert challenge.challengeId == "chal-1"
    assert challenge.message == "siwe msg"
    request = backend.requests[0]
    assert request.method == "POST"
    assert str(request.url) == BASE_URL + "/api/v1/auth/challenges"
    assert json.loads(backend.bodies[0]) == {
        "address": "0x70997970c51812dc3a010c7d01b50e0d17dc79c8"
    }


def test_create_challenge_rejects_bad_address() -> None:
    backend = FakeBackend(httpx.Response(200, json={}))
    with pytest.raises(ValueError):
        backend.client().create_challenge("localhost")
    assert backend.requests == []


def test_create_session_returns_token() -> None:
    backend = FakeBackend(
        httpx.Response(200, json={"token": "tok", "tokenType": "Bearer", "address": "0xab"})
    )
    with backend.client() as client:
        session = client.create_session("chal-1", "siwe msg", "0x" + "11" * 65)

    assert session.token == "tok"
    assert str(backend.requests[0].url) == BASE_URL + "/api/v1/auth/sessions"
    assert json.loads(backend.bodies[0])["challengeId"] == "chal-1"


def test_create_batch_sends_idempotency_key_and_reads_batch_fields() -> None:
    response = httpx.Response(
        202,
        json={
            "commandId": COMMAND_ID,
            "type": "CREATE_BATCH",
            "status": "ACCEPTED",
            "statusUrl": f"/api/v1/commands/{COMMAND_ID}",
            "batchNumber": "B-2026-0001",
            "batchId": "0x" + "aa" * 32,
        },
    )
    backend = FakeBackend(response)
    with backend.client() as client:
        accepted = client.create_batch("operator-intent-0001")

    assert accepted.batchNumber == "B-2026-0001"
    assert accepted.batchId == "0x" + "aa" * 32
    request = backend.requests[0]
    assert request.method == "POST"
    assert str(request.url) == BASE_URL + "/api/v1/batches"
    assert request.headers["Idempotency-Key"] == "operator-intent-0001"
    assert request.headers["Authorization"] == "Bearer test-token"
    assert backend.bodies[0] == b"{}"


def test_create_batch_requires_token_and_valid_key() -> None:
    backend = FakeBackend(httpx.Response(202, json={"commandId": COMMAND_ID}))
    without_token = SimulatorApiClient(
        BASE_URL, client=httpx.Client(transport=httpx.MockTransport(backend))
    )

    with pytest.raises(ValueError):
        without_token.create_batch("operator-intent-0001")
    with pytest.raises(ValueError):
        backend.client().create_batch("short")
    assert backend.requests == []


def test_get_batch_projection_reads_public_projection() -> None:
    response = httpx.Response(
        200,
        json={
            "batchId": "0x" + "aa" * 32,
            "batchNumber": "B-2026-0001",
            "completed": False,
            "nextStage": 1,
            "projection": {"lastIndexedBlock": 12, "requiredConfirmations": 1, "stale": False},
        },
    )
    backend = FakeBackend(response)
    with backend.client() as client:
        batch = client.get_batch_projection("0x" + "AA" * 32)

    assert batch.nextStage == 1
    assert batch.projection.stale is False
    request = backend.requests[0]
    assert request.method == "GET"
    assert str(request.url) == BASE_URL + "/api/v1/batches/0x" + "aa" * 32


def test_get_batch_projection_rejects_bad_id() -> None:
    backend = FakeBackend(httpx.Response(200, json={}))
    with pytest.raises(ValueError):
        backend.client().get_batch_projection("B-2026-0001")
    assert backend.requests == []


def test_invalid_client_arguments_are_rejected() -> None:
    with pytest.raises(ValueError):
        SimulatorApiClient("localhost:8080")
    with pytest.raises(ValueError):
        SimulatorApiClient(BASE_URL, token="   ")
    with pytest.raises(ValueError):
        SimulatorApiClient(BASE_URL, timeout=0)
    with pytest.raises(ValueError):
        SimulatorApiClient(BASE_URL, max_attempts=0)
    with pytest.raises(ValueError):
        SimulatorApiClient(BASE_URL, backoff_seconds=-1)


def test_close_leaves_injected_client_usable() -> None:
    backend = FakeBackend(command_status())
    inner = httpx.Client(transport=httpx.MockTransport(backend))
    client = SimulatorApiClient(BASE_URL, client=inner, sleep=backend.sleeps.append)

    client.close()
    client.close()

    assert inner.is_closed is False
    assert client.get_command(COMMAND_ID).commandId == COMMAND_ID


def test_build_stage_submission_matches_signed_intent() -> None:
    report = vector_report()
    certificate = load_certificate_fixture()
    signed = signed_station_completion(vector_domain(), report)

    built = build_stage_submission(report, certificate, deadline=VECTOR_DEADLINE, signed=signed)

    assert built.report is report
    assert built.reportHash == report_hash(report)
    assert built.stationCertificateId == certificate.payload.certificateId
    assert built.signature == signed.signature
    assert built.deadline == VECTOR_DEADLINE


def test_build_stage_submission_rejects_approval_signature() -> None:
    report = vector_report()
    signed = signed_stage_approval(vector_domain(), report)

    with pytest.raises(SubmissionError, match="StageCompletion"):
        build_stage_submission(
            report, load_certificate_fixture(), deadline=VECTOR_DEADLINE, signed=signed
        )


def test_build_stage_submission_rejects_report_changed_after_signing() -> None:
    report = vector_report()
    signed = signed_station_completion(vector_domain(), report)
    tampered = Report(
        **{**report.model_dump(mode="json"), "measurements": {"temperatureMilliC": 99}}
    )

    with pytest.raises(SubmissionError, match="reportHash"):
        build_stage_submission(
            tampered, load_certificate_fixture(), deadline=VECTOR_DEADLINE, signed=signed
        )


def test_build_stage_submission_rejects_other_deadline() -> None:
    report = vector_report()
    signed = signed_station_completion(vector_domain(), report)

    with pytest.raises(SubmissionError, match="deadline"):
        build_stage_submission(
            report,
            load_certificate_fixture(),
            deadline=VECTOR_DEADLINE + 60,
            signed=signed,
        )


def test_build_stage_submission_rejects_stage_outside_certificate() -> None:
    report = vector_report()
    signed = signed_station_completion(vector_domain(), report)
    certificate = load_certificate_fixture()
    narrowed = certificate.model_copy(
        update={"payload": certificate.payload.model_copy(update={"allowedStageIds": [0, 1]})}
    )

    with pytest.raises(SubmissionError, match="dozwolony"):
        build_stage_submission(report, narrowed, deadline=VECTOR_DEADLINE, signed=signed)


def test_build_stage_submission_rejects_certificate_of_other_station() -> None:
    report = vector_report()
    signed = signed_station_completion(vector_domain(), report)
    certificate = load_certificate_fixture()
    other_station = certificate.model_copy(
        update={
            "payload": certificate.payload.model_copy(
                update={"stationAddress": ANVIL_ADDRESS_2.lower()}
            )
        }
    )

    with pytest.raises(SubmissionError, match="innej stacji"):
        build_stage_submission(report, other_station, deadline=VECTOR_DEADLINE, signed=signed)


# --- approval operatora zmiany (dwa klucze, W6-10) -----------------------------


def qa_approval() -> QaApprovalRequest:
    """Approval operatora QA zbudowany z wektora (Anvil #2)."""
    report = vector_report()
    signed = signed_stage_approval(vector_domain(), report)
    return build_qa_approval(
        signed,
        batch_id=report.batchId,
        stage_id=report.stageId,
        report_hash=report_hash(report),
        approval_deadline=VECTOR_DEADLINE,
    )


def test_submit_qa_approval_posts_signature_and_deadline() -> None:
    backend = FakeBackend(command_status("READY_TO_SUBMIT"))

    with backend.client() as client:
        status = client.submit_qa_approval(COMMAND_ID, qa_approval())

    assert status.status == "READY_TO_SUBMIT"
    request = backend.requests[0]
    assert request.method == "POST"
    assert str(request.url) == f"{BASE_URL}/api/v1/qa/candidates/{COMMAND_ID}/approval"
    assert request.headers["Authorization"] == "Bearer test-token"
    assert request.headers["Content-Type"] == "application/json"

    body = json.loads(backend.bodies[0])
    assert set(body) == {"approvalDeadline", "signature"}
    assert body["approvalDeadline"] == VECTOR_DEADLINE
    assert body["signature"] == signed_stage_approval(vector_domain(), vector_report()).signature


def test_submit_qa_approval_requires_token() -> None:
    backend = FakeBackend(command_status())
    without_token = SimulatorApiClient(
        BASE_URL, client=httpx.Client(transport=httpx.MockTransport(backend))
    )

    with pytest.raises(ValueError):
        without_token.submit_qa_approval(COMMAND_ID, qa_approval())
    assert backend.requests == []


def test_submit_qa_approval_is_not_retried_on_403() -> None:
    backend = FakeBackend(problem(403, "FORBIDDEN"))

    with pytest.raises(ApiError) as excinfo:
        backend.client().submit_qa_approval(COMMAND_ID, qa_approval())

    assert excinfo.value.status == 403
    assert excinfo.value.code == "FORBIDDEN"
    assert len(backend.requests) == 1
    assert backend.sleeps == []


def test_submit_qa_approval_reports_conflict_code() -> None:
    backend = FakeBackend(problem(409, "APPROVAL_CONFLICT"))

    with pytest.raises(ApiError) as excinfo:
        backend.client().submit_qa_approval(COMMAND_ID, qa_approval())

    assert excinfo.value.status == 409
    assert excinfo.value.code == "APPROVAL_CONFLICT"
    assert len(backend.requests) == 1


def test_build_qa_approval_rejects_stage_completion_signature() -> None:
    report = vector_report()
    signed = signed_station_completion(vector_domain(), report)

    with pytest.raises(SubmissionError, match="StageApproval"):
        build_qa_approval(
            signed,
            batch_id=report.batchId,
            stage_id=report.stageId,
            report_hash=report_hash(report),
            approval_deadline=VECTOR_DEADLINE,
        )


def test_build_qa_approval_rejects_other_deadline() -> None:
    report = vector_report()
    signed = signed_stage_approval(vector_domain(), report)

    with pytest.raises(SubmissionError, match="deadline"):
        build_qa_approval(
            signed,
            batch_id=report.batchId,
            stage_id=report.stageId,
            report_hash=report_hash(report),
            approval_deadline=VECTOR_DEADLINE + 60,
        )


def test_get_qa_candidate_reads_fields_and_path() -> None:
    response = httpx.Response(
        200,
        json={
            "commandId": COMMAND_ID,
            "batchId": "0x" + "aa" * 32,
            "batchNumber": "B-2026-0001",
            "stageId": 2,
            "station": ANVIL_ADDRESS_2,
            "reportHash": "0x" + "bb" * 32,
            "approvalDeadlineSuggested": 1_800_000_700,
            "approvalState": "NONE",
            "domain": {
                "name": "SupplyChain",
                "version": "1",
                "chainId": 31337,
                "verifyingContract": VECTOR_CONTRACT,
            },
            "nowePole": {"przyszle": True},
        },
    )
    backend = FakeBackend(response)

    with backend.client() as client:
        candidate = client.get_qa_candidate(COMMAND_ID)

    assert candidate.stageId == 2
    assert candidate.approvalDeadlineSuggested == 1_800_000_700
    assert candidate.domain is not None and candidate.domain.chainId == 31337
    assert str(backend.requests[0].url) == f"{BASE_URL}/api/v1/qa/candidates/{COMMAND_ID}"


def test_get_qa_candidate_requires_token() -> None:
    backend = FakeBackend(httpx.Response(200, json={"commandId": COMMAND_ID}))
    without_token = SimulatorApiClient(
        BASE_URL, client=httpx.Client(transport=httpx.MockTransport(backend))
    )

    with pytest.raises(ValueError):
        without_token.get_qa_candidate(COMMAND_ID)
    assert backend.requests == []


# --- create_batch / link_components / recall_batch (W7-11, DEC-18) -------------

BATCH_PATH = "/api/v1/batches"
COMPONENT_ID = "0x" + "cd" * 32


def test_create_batch_default_body_is_empty() -> None:
    backend = FakeBackend(accepted())
    with backend.client() as client:
        client.create_batch("operator-key-0001")
    assert str(backend.requests[0].url) == f"{BASE_URL}{BATCH_PATH}"
    assert json.loads(backend.bodies[0]) == {}
    assert backend.requests[0].headers["Idempotency-Key"] == "operator-key-0001"


def test_create_batch_with_dec18_fields() -> None:
    backend = FakeBackend(accepted())
    dpp = {
        "dppSchemaVersion": 1,
        "standard": "EU-ESPR-2024-1781-DEMO",
        "product": {"productType": "EBIKE", "name": "CityPro E1"},
        "economicOperator": {"manufacturer": "VeloTech (DEMO)", "countryCode": "PL"},
    }
    with backend.client() as client:
        client.create_batch(
            "operator-key-0002",
            product_type="EBIKE",
            component_batch_ids=[COMPONENT_ID],
            dpp_metadata=dpp,
        )
    body = json.loads(backend.bodies[0])
    assert body["productType"] == "EBIKE"
    assert body["componentBatchIds"] == [COMPONENT_ID]
    assert body["dppMetadata"] == dpp


def test_create_batch_rejects_bad_product_type() -> None:
    backend = FakeBackend(accepted())
    with backend.client() as client, pytest.raises(ValueError):
        client.create_batch("operator-key-0003", product_type="lowercase")
    assert backend.requests == []


def test_create_batch_rejects_duplicate_components() -> None:
    backend = FakeBackend(accepted())
    with backend.client() as client, pytest.raises(ValueError):
        client.create_batch(
            "operator-key-0004", component_batch_ids=[COMPONENT_ID, COMPONENT_ID]
        )
    assert backend.requests == []


def test_link_components_posts_to_components_path() -> None:
    backend = FakeBackend(accepted())
    with backend.client() as client:
        client.link_components(BATCH_ID, [COMPONENT_ID], idempotency_key="link-key-0001")
    request = backend.requests[0]
    assert request.method == "POST"
    assert str(request.url) == f"{BASE_URL}/api/v1/batches/{BATCH_ID}/components"
    assert request.headers["Idempotency-Key"] == "link-key-0001"
    assert json.loads(backend.bodies[0]) == {"componentBatchIds": [COMPONENT_ID]}


def test_link_components_requires_token() -> None:
    backend = FakeBackend(accepted())
    without_token = SimulatorApiClient(
        BASE_URL, client=httpx.Client(transport=httpx.MockTransport(backend))
    )
    with pytest.raises(ValueError):
        without_token.link_components(
            BATCH_ID, [COMPONENT_ID], idempotency_key="link-key-0002"
        )
    assert backend.requests == []


def test_recall_batch_posts_reason() -> None:
    backend = FakeBackend(accepted())
    with backend.client() as client:
        client.recall_batch(
            BATCH_ID,
            reason_hash="0x" + "ee" * 32,
            reason_cid="bafkreitest",
            idempotency_key="recall-key-0001",
        )
    request = backend.requests[0]
    assert str(request.url) == f"{BASE_URL}/api/v1/batches/{BATCH_ID}/recall"
    assert json.loads(backend.bodies[0]) == {
        "reasonHash": "0x" + "ee" * 32,
        "reasonCid": "bafkreitest",
    }


def test_recall_batch_rejects_bad_reason_hash() -> None:
    backend = FakeBackend(accepted())
    with backend.client() as client, pytest.raises(ValueError):
        client.recall_batch(
            BATCH_ID, reason_hash="0x1234", reason_cid="x", idempotency_key="recall-key-0002"
        )
    assert backend.requests == []


# --- odczyty genealogii, recallu i historii (W8-10, DEC-18) --------------------


def _page() -> httpx.Response:
    return httpx.Response(
        200,
        json={
            "items": [
                {
                    "batchId": COMPONENT_ID,
                    "batchNumber": "B-2026-0002",
                    "productType": "CELLS",
                    "completed": True,
                    "recalled": False,
                    "txHash": "0x" + "aa" * 32,
                    "blockNumber": 7,
                    "blockTimestamp": 1_800_000_000,
                }
            ],
            "nextCursor": None,
            "projection": {"lastIndexedBlock": 7, "requiredConfirmations": 1, "stale": False},
        },
    )


def test_get_batch_components_builds_query() -> None:
    backend = FakeBackend(_page())
    with backend.client() as client:
        page = client.get_batch_components(BATCH_ID, product_type="CELLS", limit=10)
    request = backend.requests[0]
    assert request.method == "GET"
    assert request.url.path == f"/api/v1/batches/{BATCH_ID}/components"
    assert request.url.params["productType"] == "CELLS"
    assert request.url.params["limit"] == "10"
    assert page.items[0].productType == "CELLS"


def test_get_batch_used_in_path() -> None:
    backend = FakeBackend(_page())
    with backend.client() as client:
        client.get_batch_used_in(COMPONENT_ID)
    assert str(backend.requests[0].url) == f"{BASE_URL}/api/v1/batches/{COMPONENT_ID}/used-in"


def test_get_recall_status() -> None:
    backend = FakeBackend(
        httpx.Response(
            200,
            json={
                "batchId": BATCH_ID,
                "batchNumber": "B-2026-0006",
                "directlyRecalled": False,
                "anyComponentRecalled": True,
                "recalledComponents": [
                    {"depth": 2, "batchNumber": "B-2026-0002", "productType": "CELLS"}
                ],
                "projection": {"lastIndexedBlock": 9, "requiredConfirmations": 1, "stale": False},
            },
        )
    )
    with backend.client() as client:
        status = client.get_recall_status(BATCH_ID)
    assert status.anyComponentRecalled is True
    assert status.recalledComponents[0].batchNumber == "B-2026-0002"


def test_get_batch_impact() -> None:
    backend = FakeBackend(
        httpx.Response(
            200,
            json={
                "sourceBatchId": COMPONENT_ID,
                "sourceBatchNumber": "B-2026-0002",
                "sourceProductType": "CELLS",
                "sourceRecalled": True,
                "impactedBatches": [
                    {"depth": 1, "batchNumber": "B-2026-0005", "productType": "BATTERY"},
                    {"depth": 2, "batchNumber": "B-2026-0006", "productType": "EBIKE"},
                ],
                "projection": {"lastIndexedBlock": 9, "requiredConfirmations": 1, "stale": False},
            },
        )
    )
    with backend.client() as client:
        impact = client.get_batch_impact(COMPONENT_ID)
    assert [entry.batchNumber for entry in impact.impactedBatches] == [
        "B-2026-0005",
        "B-2026-0006",
    ]


def test_get_batch_history_reads_in_transit() -> None:
    backend = FakeBackend(
        httpx.Response(
            200,
            json={
                "items": [
                    {"stageId": 4, "outcome": "IN_TRANSIT", "reportHash": "0x" + "ab" * 32},
                    {"stageId": 4, "outcome": "COMPLETED", "reportHash": "0x" + "cd" * 32},
                ],
                "nextCursor": None,
                "projection": {"lastIndexedBlock": 9, "requiredConfirmations": 1, "stale": False},
            },
        )
    )
    with backend.client() as client:
        history = client.get_batch_history(BATCH_ID, limit=100)
    assert [entry.outcome for entry in history.items] == ["IN_TRANSIT", "COMPLETED"]


def test_reads_reject_bad_batch_id() -> None:
    backend = FakeBackend(_page())
    with backend.client() as client, pytest.raises(ValueError):
        client.get_batch_components("not-a-batch-id")
    assert backend.requests == []


