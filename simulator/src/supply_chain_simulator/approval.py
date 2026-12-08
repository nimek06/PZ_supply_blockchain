"""Approval operatora zmiany (dwa klucze): SIWE login i podpis `StageApproval`.

Etap kontroli (`stageId 2`) zamyka się dwoma niezależnymi podpisami EIP-712:
stacji (`StageCompletion`) i operatora zmiany (`StageApproval`). Symulator jest
domyślnie stacją; na potrzeby scenariuszy i odbioru potrafi też **zagrać
operatora QA** kluczem podanym przez CLI (`--qa-key`/`--qa-key-alt`). Klucz
operatora jest osobny od klucza stacji, leży poza repozytorium (0600) i nie jest
nigdy wypisywany; w testach wystarczy publiczny klucz deweloperski Anvil #2.

`login_operator` wydaje token Bearer przez SIWE (EIP-191, `sign_siwe_message`),
a `QaOperator` podpisuje `StageApproval` i wysyła
`POST /api/v1/qa/candidates/{commandId}/approval`. Operator nie płaci gazu -
transakcję `completeStage` wysyła relayer (`docs/rules/quality-approval.md`).
"""

from __future__ import annotations

from supply_chain_simulator.client import (
    CommandStatus,
    QaApprovalRequest,
    SimulatorApiClient,
    build_qa_approval,
)
from supply_chain_simulator.identity import StationKeyFile
from supply_chain_simulator.models import Eip712Domain, StageApprovalMessage
from supply_chain_simulator.signing import sign_siwe_message, sign_stage_approval


def login_operator(client: SimulatorApiClient, operator_key: StationKeyFile) -> str:
    """Loguje operatora przez SIWE i zwraca token Bearer (podpis EIP-191).

    Token żyje tylko w pamięci; nie zapisujemy go w plikach ani logach.
    `client` nie potrzebuje tokenu - challenge i sesja są publiczne.
    """
    challenge = client.create_challenge(operator_key.address)
    signature = sign_siwe_message(challenge.message, operator_key.private_key)
    session = client.create_session(challenge.challengeId, challenge.message, signature)
    return session.token


class QaOperator:
    """Operator zmiany: podpisuje `StageApproval` i wysyła approval.

    `client` musi być uwierzytelniony tokenem operatora QA (`QA_INSPECTOR_ROLE`),
    bo `POST .../approval` jest chroniony. Podpis jest argumentem żądania i
    pozostaje w calldata - kontrakt nie przechowuje go w storage, więc nie da się
    go „odwołać"; approval wygasa własnym `deadline`, a odebranie roli blokuje
    `completeStage` natychmiast.
    """

    def __init__(
        self,
        client: SimulatorApiClient,
        operator_key: StationKeyFile,
        domain: Eip712Domain,
    ) -> None:
        self._client = client
        self._operator_key = operator_key
        self._domain = domain

    @property
    def address(self) -> str:
        """Adres operatora (checksummed) - do logów i porównań, nigdy klucz."""
        return self._operator_key.address

    def approve(self, command_id: str, message: StageApprovalMessage) -> CommandStatus:
        """Podpisuje `message` kluczem QA i wysyła approval; zwraca status polecenia.

        `build_qa_approval` odrzuca rozbieżność między podpisem a
        `(batchId, stageId, reportHash, approvalDeadline)`, zanim cokolwiek
        trafi do sieci. Nie używaj do approval podpisu stacji ani innego etapu.
        """
        signed = sign_stage_approval(self._domain, message, self._operator_key.private_key)
        approval: QaApprovalRequest = build_qa_approval(
            signed,
            batch_id=message.batchId,
            stage_id=message.stageId,
            report_hash=message.reportHash,
            approval_deadline=message.deadline,
        )
        return self._client.submit_qa_approval(command_id, approval)