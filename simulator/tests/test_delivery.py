"""Testy profilu dostawy i generatora checkpointów (W7-11, DEC-18)."""

from __future__ import annotations

import json
from pathlib import Path

import pytest
from pydantic import ValidationError
from supply_chain_simulator.canonical import report_hash
from supply_chain_simulator.models import DeliveryReport
from supply_chain_simulator.profiles import (
    DeliveryProfile,
    load_delivery_profile,
    validate_delivery_measurements,
)
from supply_chain_simulator.telemetry import (
    CHECKPOINT_TYPES,
    DELIVERY_STAGE,
    generate_delivery_measurements,
    generate_delivery_report,
)

REPO_ROOT = Path(__file__).resolve().parents[2]
TELEMETRY_SCHEMA_PATH = REPO_ROOT / "shared" / "schemas" / "telemetry.schema.json"
BATCH_ID = "0x" + "ab" * 32
STATION = "0x70997970C51812dc3A010C7d01b50e0d17dc79C8"


@pytest.fixture(scope="module")
def delivery() -> DeliveryProfile:
    return load_delivery_profile()


@pytest.fixture(scope="module")
def schema_validator():
    jsonschema = pytest.importorskip("jsonschema")
    schema = json.loads(TELEMETRY_SCHEMA_PATH.read_text(encoding="utf-8"))
    return jsonschema.Draft202012Validator(schema)


def test_delivery_profile_has_all_checkpoint_types(delivery) -> None:
    assert delivery.name == "profileDeliveryV1"
    assert set(delivery.checkpoint_types) == set(CHECKPOINT_TYPES)


def test_delivery_profile_classifies_fields(delivery) -> None:
    assert "location" in delivery.string_fields
    assert "countryCode" in delivery.string_fields
    assert "sealIntact" in delivery.boolean_fields
    assert "delivered" in delivery.boolean_fields
    assert "lat" in delivery.number_fields
    assert "lng" in delivery.number_fields
    assert "lat" in delivery.optional
    assert "checkpointType" in delivery.required


def test_valid_delivery_measurements_pass(delivery) -> None:
    measurements = generate_delivery_measurements(
        checkpoint_type="PORT_ARRIVAL",
        location="Port of Rotterdam",
        country_code="NL",
        carrier="Maersk Line",
        shipment_ref="MSKU-2026-88421",
        delivered=False,
        lat=51.949,
        lng=4.025,
    )
    validate_delivery_measurements(delivery, measurements)


def test_unknown_checkpoint_type_is_rejected() -> None:
    with pytest.raises(ValueError):
        generate_delivery_measurements(
            checkpoint_type="TELEPORT",
            location="X",
            country_code="PL",
            carrier="C",
            shipment_ref="S",
            delivered=False,
        )


def test_bad_field_types_are_rejected(delivery) -> None:
    with pytest.raises(ValueError):
        validate_delivery_measurements(
            delivery,
            {
                "checkpointType": "SHOP_DELIVERY",
                "location": 1,
                "countryCode": "PL",
                "carrier": "C",
                "shipmentRef": "S",
                "sealIntact": True,
                "delivered": True,
            },
        )
    with pytest.raises(ValueError):
        validate_delivery_measurements(
            delivery,
            {
                "checkpointType": "SHOP_DELIVERY",
                "location": "X",
                "countryCode": "PL",
                "carrier": "C",
                "shipmentRef": "S",
                "sealIntact": "yes",
                "delivered": True,
            },
        )


def test_missing_required_field_is_rejected(delivery) -> None:
    with pytest.raises(ValueError):
        validate_delivery_measurements(
            delivery, {"checkpointType": "SHOP_DELIVERY", "location": "X"}
        )


def test_delivery_report_is_schema_valid(schema_validator) -> None:
    report = generate_delivery_report(
        batch_id=BATCH_ID,
        station_address=STATION,
        timestamp=1_800_000_000,
        checkpoint_type="SHOP_DELIVERY",
        location="Sklep Warszawa",
        country_code="PL",
        carrier="VeloTech Logistics",
        shipment_ref="PL-2026-001",
        delivered=True,
        lat=52.2297,
        lng=21.0122,
    )
    assert report.stageId == DELIVERY_STAGE == 4
    schema_validator.validate(report.model_dump(mode="json"))
    assert report_hash(report).startswith("0x")


def test_transit_checkpoint_has_delivered_false(schema_validator) -> None:
    report = generate_delivery_report(
        batch_id=BATCH_ID,
        station_address=STATION,
        timestamp=1_800_000_000,
        checkpoint_type="INTER_FACTORY_TRANSFER",
        location="Shenzhen -> Wroclaw",
        country_code="CN",
        carrier="DHL",
        shipment_ref="CN-2026-77",
        delivered=False,
    )
    assert report.measurements["delivered"] is False
    schema_validator.validate(report.model_dump(mode="json"))


def test_delivery_report_rejects_out_of_range_stage_and_bad_key() -> None:
    # stageId 0..4 jest dozwolone (transfer międzyfabryczny używa 0..3, dostawa 4),
    # więc odrzucamy wartość poza zakresem, a nie sam etap 3.
    with pytest.raises(ValidationError):
        DeliveryReport(
            schemaVersion=1,
            batchId=BATCH_ID,
            stageId=5,
            stationAddress=STATION,
            timestamp=1_800_000_000,
            measurements={"checkpointType": "SHOP_DELIVERY"},
            qaPassed=True,
        )
    with pytest.raises(ValidationError):
        DeliveryReport(
            schemaVersion=1,
            batchId=BATCH_ID,
            stageId=4,
            stationAddress=STATION,
            timestamp=1_800_000_000,
            measurements={"bad_key": 1},
            qaPassed=True,
        )


def test_transit_checkpoint_on_production_stage_is_allowed() -> None:
    # Transfer międzyfabryczny: etap produkcji (0..3), delivered=false.
    report = generate_delivery_report(
        batch_id=BATCH_ID,
        station_address=STATION,
        timestamp=1_800_000_000,
        stage_id=1,
        checkpoint_type="INTER_FACTORY_TRANSFER",
        location="Shenzhen -> Wroclaw",
        country_code="CN",
        carrier="DHL",
        shipment_ref="CN-2026-88",
        delivered=False,
    )
    assert report.stageId == 1
    assert report.measurements["delivered"] is False
    assert report_hash(report).startswith("0x")
