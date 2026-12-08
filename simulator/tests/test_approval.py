"""Testy operatora QA: logowanie SIWE i podpis `StageApproval` (W6-10).

Bez sieci: transport `httpx.MockTransport` obsługuje challenge, sesję i approval.
Sprawdzamy, że login podpisuje SIWE EIP-191, że approval niesie poprawny
`approvalDeadline` i podpis `StageApproval` operatora (nie stacji) oraz że
odrzucenie z backendu (`403`/`409`/`410`) jest przekazywane dalej.
"""

from __future__ import annotations

import json
from pathlib import Path

import httpx
import pytest
from supply_chain_simulator.approval import QaOperator, login_operator
from supply_chain_simulator.client import ApiError, SimulatorApiClient
from supply_chain_simulator.identity import StationKeyFile
from supply_chain_simulator.models import StageApprovalMessage
from supply_chain_simulator.signing import sign_siwe_message, sign_stage_approval
from supply_chain_simulator.vector import (
    ANVIL_ADDRESS_2,
    ANVIL_KEY_2,
    VECTOR_DEADLINE,
    vector_domain,
)

BASE_URL = "https://backend.test"
COMMAND_ID = "6f1b0f0e-6a5f-4a1f-9f8f-2b9c1d2e3f40"
BATCH_ID = "0x" + "aa" * 32
REPORT_HASH = "0x" + "bb" * 32


def operator_key() -> StationKeyFile:
    """Klucz operatora QA (Anvil #2) - inny adres niż stacja (Anvil #1)."""
    return StationKeyFile(
        address=ANVIL_ADDRESS_2, private_key=ANVIL_KEY_2, path=Path("/tmp/qa-key.json")
    )


def approval_message() -> StageApprovalMessage:
    return StageApprovalMessage(
        batchId=BATCH_ID, stageId=2, reportHash=REPORT_HASH, deadline=VECTOR_DEADLINE
    )


class ApprovalBackend:
    """Atrapa backendu: challenge, sesja i approval; zapisuje żądania."""

    def __init__(
        self, approval_status: int = 200, approval_body: dict | None = None
    ) -> None:
        self.requests: list[httpx.Request] = []
        self._approval_status = approval_status
        self._approval_body = approval_body or {
            "commandId": COMMAND_ID,
            "status": "READY_TO_SUBMIT",
        }

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        path = request.url.path
        if path.endswith("/auth/challenges"):
            return httpx.Response(
                200,
                json={"challengeId": "chal-1", "message": "siwe msg", "expiresAt": 1_800_000_300},
            )
        if path.endswith("/auth/sessions"):
            return httpx.Response(200, json={"token": "qa-token", "tokenType": "Bearer"})
        if path.endswith("/approval"):
            headers = {"Content-Type": "application/json"}
            if self._approval_status != 200:
                headers = {"Content-Type": "application/problem+json"}
            return httpx.Response(self._approval_status, json=self._approval_body, headers=headers)
        return httpx.Response(404, json={"code": "NOT_FOUND"})

    def client(self, *, token: str | None = None) -> SimulatorApiClient:
        return SimulatorApiClient(
            BASE_URL, token=token, client=httpx.Client(transport=httpx.MockTransport(self))
        )


def test_login_operator_signs_siwe_and_returns_token() -> None:
    backend = ApprovalBackend()

    with backend.client() as client:
        token = login_operator(client, operator_key())

    assert token == "qa-token"
    assert [r.url.path for r in backend.requests] == [
        "/api/v1/auth/challenges",
        "/api/v1/auth/sessions",
    ]
    assert json.loads(backend.requests[0].content) == {"address": ANVIL_ADDRESS_2.lower()}
    session_body = json.loads(backend.requests[1].content)
    assert session_body["challengeId"] == "chal-1"
    # Login to EIP-191 (personal_sign), nie EIP-712 - zgodnie z EIP-4361.
    assert session_body["signature"] == sign_siwe_message("siwe msg", ANVIL_KEY_2)


def test_qa_operator_approve_signs_and_posts() -> None:
    backend = ApprovalBackend()
    client = backend.client(token="qa-token")
    operator = QaOperator(client, operator_key(), vector_domain())

    status = operator.approve(COMMAND_ID, approval_message())

    assert status.status == "READY_TO_SUBMIT"
    request = backend.requests[0]
    assert request.method == "POST"
    assert request.url.path == f"/api/v1/qa/candidates/{COMMAND_ID}/approval"
    assert request.headers["Authorization"] == "Bearer qa-token"
    body = json.loads(request.content)
    assert set(body) == {"approvalDeadline", "signature"}
    assert body["approvalDeadline"] == VECTOR_DEADLINE
    # Podpis jest `StageApproval` operatora (Anvil #2), nie stacji.
    assert (
        body["signature"]
        == sign_stage_approval(vector_domain(), approval_message(), ANVIL_KEY_2).signature
    )
    client.close()


def test_qa_operator_propagates_rejection() -> None:
    backend = ApprovalBackend(
        approval_status=409, approval_body={"status": 409, "code": "APPROVAL_CONFLICT"}
    )
    client = backend.client(token="qa-token")
    operator = QaOperator(client, operator_key(), vector_domain())

    with pytest.raises(ApiError) as excinfo:
        operator.approve(COMMAND_ID, approval_message())

    assert excinfo.value.status == 409
    assert excinfo.value.code == "APPROVAL_CONFLICT"
    client.close()


def test_qa_operator_address_is_the_operator() -> None:
    backend = ApprovalBackend()
    client = backend.client(token="qa-token")
    operator = QaOperator(client, operator_key(), vector_domain())

    assert operator.address == ANVIL_ADDRESS_2
    client.close()
