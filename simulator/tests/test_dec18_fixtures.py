"""Testy fixture'ów DEC-18: certyfikat wszystkich etapów i raport dostawy (W7-11)."""

from __future__ import annotations

import json
from pathlib import Path

import pytest
from supply_chain_simulator.certificate import recovered_issuer, stage_mask, verify_certificate
from supply_chain_simulator.models import StageCompletionMessage, StationCertificate
from supply_chain_simulator.signing import recover_signer
from supply_chain_simulator.vector import (
    ANVIL_ADDRESS_0,
    ANVIL_ADDRESS_1,
    CERTIFICATE_ALL_STAGES_FIXTURE_NAME,
    DELIVERY_FIXTURE_NAME,
    build_delivery_fixture,
    certificate_all_stages_fixture_text,
    delivery_fixture_text,
    vector_domain,
)

REPO_ROOT = Path(__file__).resolve().parents[2]
FIXTURES = REPO_ROOT / "shared" / "fixtures"
TELEMETRY_SCHEMA = REPO_ROOT / "shared" / "schemas" / "telemetry.schema.json"
CERT_SCHEMA = REPO_ROOT / "shared" / "schemas" / "station-certificate.schema.json"


def read_fixture(name: str) -> dict:
    return json.loads((FIXTURES / name).read_text(encoding="utf-8"))


def test_delivery_fixture_is_stable() -> None:
    path = FIXTURES / DELIVERY_FIXTURE_NAME
    assert path.is_file()
    assert path.read_text(encoding="utf-8") == delivery_fixture_text()


def test_certificate_all_stages_fixture_is_stable() -> None:
    path = FIXTURES / CERTIFICATE_ALL_STAGES_FIXTURE_NAME
    assert path.is_file()
    assert path.read_text(encoding="utf-8") == certificate_all_stages_fixture_text()


def test_delivery_report_is_schema_valid() -> None:
    jsonschema = pytest.importorskip("jsonschema")
    schema = json.loads(TELEMETRY_SCHEMA.read_text(encoding="utf-8"))
    fixture = read_fixture(DELIVERY_FIXTURE_NAME)
    jsonschema.Draft202012Validator(schema).validate(fixture["report"])
    assert fixture["report"]["stageId"] == 4
    assert fixture["report"]["measurements"]["delivered"] is True
    assert fixture["expectedOutcome"]["outcome"] == "ACCEPTED"


def test_delivery_fixture_stage_completion_recovers_station() -> None:
    fixture = build_delivery_fixture()
    block = fixture["stageCompletion"]
    message = StageCompletionMessage(**block["message"])
    signer = recover_signer("StageCompletion", vector_domain(), message, block["signature"])
    assert signer == ANVIL_ADDRESS_1
    assert message.stageId == 4
    assert message.reportHash == fixture["reportHash"]


def test_all_stages_certificate_is_valid_and_mask_is_31() -> None:
    jsonschema = pytest.importorskip("jsonschema")
    schema = json.loads(CERT_SCHEMA.read_text(encoding="utf-8"))
    fixture = read_fixture(CERTIFICATE_ALL_STAGES_FIXTURE_NAME)
    jsonschema.Draft202012Validator(schema).validate(fixture["certificate"])
    certificate = StationCertificate(**fixture["certificate"])
    assert verify_certificate(certificate) == ANVIL_ADDRESS_0.lower()
    assert recovered_issuer(certificate) == ANVIL_ADDRESS_0
    assert certificate.payload.allowedStageIds == [0, 1, 2, 3, 4]
    assert stage_mask(certificate.payload.allowedStageIds) == 31
    assert fixture["registryCall"]["stageMask"] == 31
