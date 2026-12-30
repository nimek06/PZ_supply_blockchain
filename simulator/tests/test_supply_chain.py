"""Testy scenariusza łańcucha (DEC-18, tydzień 8): model, loader i runner drzewa.

Model i loader testujemy bez sieci. Runner (`SupplyChainRunner`) sprawdzamy na
atrapach klientów (`httpx.MockTransport`): operator tworzy partie i dopina
komponenty, stacja zgłasza etapy i checkpointy, a atrapa projekcji/historii
symuluje potwierdzenia. Dzięki temu pełne drzewo 6 partii przechodzi bez stosu.
"""

from __future__ import annotations

import json
from pathlib import Path

import httpx
import pytest
from pydantic import ValidationError
from supply_chain_simulator.canonical import keccak256_text
from supply_chain_simulator.certificate import sign_certificate
from supply_chain_simulator.client import CommandStatus, SimulatorApiClient
from supply_chain_simulator.config import SimulatorConfig
from supply_chain_simulator.identity import StationKeyFile
from supply_chain_simulator.models import StageApprovalMessage
from supply_chain_simulator.runner import RunnerError
from supply_chain_simulator.scenario import (
    ScenarioError,
    SupplyChainScenario,
    default_scenarios_directory,
    load_supply_chain_scenario,
)
from supply_chain_simulator.supply_chain import SupplyChainRunner
from supply_chain_simulator.telemetry import CHECKPOINT_TYPES
from supply_chain_simulator.vector import (
    ANVIL_ADDRESS_1,
    ANVIL_KEY_0,
    ANVIL_KEY_1,
    VECTOR_CHAIN_ID,
    VECTOR_CONTRACT,
    certificate_payload,
)

BACKEND_URL = "http://127.0.0.1:8080"
RPC_URL = "http://127.0.0.1:8545"
FIXED_NOW = 1_800_000_000


def supply_chain_scenario() -> SupplyChainScenario:
    """Wczytuje scenariusz prezentacyjny z repozytorium."""
    return load_supply_chain_scenario(
        default_scenarios_directory() / "ebike-full-genealogy-delivery.yaml"
    )


def small_scenario(**overrides: object) -> SupplyChainScenario:
    """Minimalny scenariusz 2 partii (komponent + produkt) do testów runnera."""
    data: dict = {
        "scenarioVersion": 1,
        "name": "small-chain",
        "station": {"reference": "ST-001"},
        "seed": 1,
        "batches": [
            {"key": "SCREWS", "productType": "SCREWS", "steps": [{"stageId": 0}]},
            {
                "key": "EBIKE",
                "productType": "EBIKE",
                "components": ["SCREWS"],
                "steps": [{"stageId": 0}],
            },
        ],
    }
    data.update(overrides)
    return SupplyChainScenario(**data)


def station_key() -> StationKeyFile:
    return StationKeyFile(
        address=ANVIL_ADDRESS_1, private_key=ANVIL_KEY_1, path=Path("/tmp/station-key.json")
    )


def all_stages_certificate():
    """Certyfikat stacji z `allowedStageIds` 0..4 (wymagany dla etapu 4)."""
    payload = certificate_payload().model_copy(update={"allowedStageIds": [0, 1, 2, 3, 4]})
    certificate, _ = sign_certificate(payload, ANVIL_KEY_0)
    return certificate


def config() -> SimulatorConfig:
    return SimulatorConfig(
        backend_url=BACKEND_URL,
        rpc_url=RPC_URL,
        chain_id=VECTOR_CHAIN_ID,
        verifying_contract=VECTOR_CONTRACT,
        station_key_path=Path("/tmp/station-key.json"),
        certificate_path=Path("/tmp/station-certificate.json"),
        seed=1,
    )


# --- model scenariusza --------------------------------------------------------


def test_shipped_scenario_has_full_tree() -> None:
    scenario = supply_chain_scenario()
    assert [batch.key for batch in scenario.batches] == [
        "SCREWS",
        "CELLS",
        "FRAME",
        "MOTOR",
        "BATTERY",
        "EBIKE",
    ]
    battery = scenario.batch_by_key("BATTERY")
    assert battery.components == ["SCREWS", "CELLS"]
    assert any(
        step.checkpoint and step.checkpoint.checkpointType == "INTER_FACTORY_TRANSFER"
        for step in battery.steps
    )
    ebike = scenario.batch_by_key("EBIKE")
    assert ebike.components == ["BATTERY", "FRAME", "MOTOR"]
    assert ebike.link == ["SCREWS"]
    deliveries = [step for step in ebike.steps if step.checkpoint]
    assert [step.checkpoint.checkpointType for step in deliveries] == [
        "FACTORY_DISPATCH",
        "PORT_ARRIVAL",
        "WAREHOUSE_ARRIVAL",
        "SHOP_DELIVERY",
    ]
    assert deliveries[-1].checkpoint.delivered is True


def test_checkpoint_types_match_telemetry() -> None:
    # Lista typów w scenariuszu i w telemetrii musi być zgodna (jedno źródło prawdy).
    from supply_chain_simulator.scenario import CheckpointType

    assert set(CheckpointType.__args__) == set(CHECKPOINT_TYPES)


def test_unknown_component_reference_is_rejected() -> None:
    with pytest.raises(ValidationError):
        small_scenario(
            batches=[
                {"key": "SCREWS", "productType": "SCREWS", "steps": [{"stageId": 0}]},
                {
                    "key": "EBIKE",
                    "productType": "EBIKE",
                    "components": ["MISSING"],
                    "steps": [{"stageId": 0}],
                },
            ]
        )


def test_self_reference_is_rejected() -> None:
    with pytest.raises(ValidationError):
        SupplyChainScenario(
            scenarioVersion=1,
            name="self",
            station={"reference": "ST-001"},
            seed=1,
            batches=[
                {
                    "key": "EBIKE",
                    "productType": "EBIKE",
                    "components": ["EBIKE"],
                    "steps": [{"stageId": 0}],
                }
            ],
        )


def test_checkpoint_delivered_on_production_stage_is_rejected() -> None:
    with pytest.raises(ValidationError):
        SupplyChainScenario(
            scenarioVersion=1,
            name="bad-checkpoint",
            station={"reference": "ST-001"},
            seed=1,
            batches=[
                {
                    "key": "EBIKE",
                    "productType": "EBIKE",
                    "steps": [
                        {
                            "stageId": 1,
                            "checkpoint": {
                                "checkpointType": "INTER_FACTORY_TRANSFER",
                                "location": "X",
                                "countryCode": "PL",
                                "carrier": "C",
                                "shipmentRef": "S",
                                "delivered": True,
                            },
                        }
                    ],
                }
            ],
        )


def test_approve_only_on_qa_stage() -> None:
    with pytest.raises(ValidationError):
        SupplyChainScenario(
            scenarioVersion=1,
            name="bad-approve",
            station={"reference": "ST-001"},
            seed=1,
            batches=[
                {
                    "key": "EBIKE",
                    "productType": "EBIKE",
                    "steps": [{"stageId": 1, "approve": [{"operator": "primary"}]}],
                }
            ],
        )


def test_missing_file_is_scenario_error() -> None:
    with pytest.raises(ScenarioError):
        load_supply_chain_scenario(Path("/tmp/does-not-exist-chain.yaml"))


# --- runner: atrapy klientów --------------------------------------------------


def _batch_id_from_path(path: str) -> str:
    """Wyciąga `batchId` ze ścieżki `/api/v1/batches/{id}/...`."""
    return path.split("/")[4]


class FakeStation:
    """Atrapa API stacji: przyjmuje etapy i udaje projekcję oraz historię."""

    def __init__(self) -> None:
        self.batches: dict[str, dict] = {}
        self.history: dict[str, list[dict]] = {}
        self.submissions: list[dict] = []

    def client(self) -> SimulatorApiClient:
        return SimulatorApiClient(
            BACKEND_URL, client=httpx.Client(transport=httpx.MockTransport(self._handle))
        )

    def _handle(self, request: httpx.Request) -> httpx.Response:
        path = request.url.path
        if request.method == "POST" and path.endswith("/stages"):
            body = json.loads(request.content)
            report = body["report"]
            batch_id = _batch_id_from_path(path)
            stage = report["stageId"]
            delivered = report["measurements"].get("delivered")
            self.submissions.append(
                {"batchId": batch_id, "stageId": stage, "delivered": delivered}
            )
            state = self.batches.setdefault(batch_id, {"nextStage": 0, "completed": False})
            if stage == 4 and delivered is True:
                state["completed"] = True
            elif delivered is False:
                self.history.setdefault(batch_id, []).append(
                    {"stageId": stage, "outcome": "IN_TRANSIT", "reportHash": body["reportHash"]}
                )
            else:
                state["nextStage"] = stage + 1
                self.history.setdefault(batch_id, []).append(
                    {"stageId": stage, "outcome": "COMPLETED", "reportHash": body["reportHash"]}
                )
            return httpx.Response(
                202, json={"commandId": f"stage-{len(self.submissions)}", "status": "ACCEPTED"}
            )
        if request.method == "GET" and path.endswith("/history"):
            batch_id = _batch_id_from_path(path)
            return httpx.Response(
                200,
                json={
                    "items": self.history.get(batch_id, []),
                    "nextCursor": None,
                    "projection": self._projection(),
                },
            )
        if request.method == "GET" and "/batches/" in path:
            batch_id = _batch_id_from_path(path)
            state = self.batches.get(batch_id, {"nextStage": 0, "completed": False})
            return httpx.Response(
                200,
                json={
                    "batchId": batch_id,
                    "batchNumber": "B-2026-0001",
                    "completed": state["completed"],
                    "nextStage": None if state["completed"] else state["nextStage"],
                    "projection": self._projection(),
                },
            )
        return httpx.Response(404, json={"code": "NOT_FOUND"})

    @staticmethod
    def _projection() -> dict:
        return {"lastIndexedBlock": 1, "requiredConfirmations": 1, "stale": False}


class FakeOperator:
    """Atrapa API operatora: tworzy partie, dopina komponenty, ogłasza recall."""

    def __init__(self, station: FakeStation) -> None:
        self._station = station
        self.created: list[dict] = []
        self.linked: list[dict] = []
        self.recalled: list[dict] = []

    def client(self) -> SimulatorApiClient:
        return SimulatorApiClient(
            BACKEND_URL,
            token="op-token",
            client=httpx.Client(transport=httpx.MockTransport(self._handle)),
        )

    def _handle(self, request: httpx.Request) -> httpx.Response:
        path = request.url.path
        if request.method == "POST" and path == "/api/v1/batches":
            body = json.loads(request.content or b"{}")
            number = f"B-2026-{len(self.created) + 1:04d}"
            batch_id = keccak256_text(number)
            self.created.append({"number": number, "body": body})
            self._station.batches[batch_id] = {"nextStage": 0, "completed": False}
            return httpx.Response(
                202,
                json={
                    "commandId": f"create-{len(self.created)}",
                    "batchNumber": number,
                    "batchId": batch_id,
                    "status": "ACCEPTED",
                },
            )
        if request.method == "POST" and path.endswith("/components"):
            self.linked.append(json.loads(request.content))
            return httpx.Response(202, json={"commandId": "link-1", "status": "ACCEPTED"})
        if request.method == "POST" and path.endswith("/recall"):
            self.recalled.append(
                {"batchId": _batch_id_from_path(path), **json.loads(request.content)}
            )
            return httpx.Response(202, json={"commandId": "recall-1", "status": "ACCEPTED"})
        if request.method == "GET" and "/commands/" in path:
            return httpx.Response(
                200,
                json={
                    "commandId": path.rsplit("/", 1)[-1],
                    "status": "CONFIRMED",
                    "outcome": "ACCEPTED",
                },
            )
        return httpx.Response(404, json={"code": "NOT_FOUND"})


class FakeApprover:
    """Atrapa operatora QA: zapisuje approval i zwraca `CONFIRMED`."""

    def __init__(self) -> None:
        self.calls: list[StageApprovalMessage] = []

    @property
    def address(self) -> str:
        return "0x3C44CdDdB6a900fa2b585dd299e03d12FA4293BC"

    def approve(self, command_id: str, message: StageApprovalMessage) -> CommandStatus:
        self.calls.append(message)
        return CommandStatus(commandId=command_id, status="CONFIRMED", outcome="ACCEPTED")


def make_runner(scenario: SupplyChainScenario, *, approvers: dict | None = None):
    station = FakeStation()
    operator = FakeOperator(station)
    runner = SupplyChainRunner(
        config=config(),
        scenario=scenario,
        station_key=station_key(),
        certificate=all_stages_certificate(),
        api=station.client(),
        operator=operator.client(),
        approvers=approvers or {},
        clock=lambda: FIXED_NOW,
        sleep=lambda _seconds: None,
    )
    return runner, station, operator


# --- runner: przebieg drzewa --------------------------------------------------


def test_runner_full_tree_creates_and_completes_all_batches() -> None:
    approver = FakeApprover()
    runner, station, operator = make_runner(
        supply_chain_scenario(), approvers={"primary": approver}
    )
    result = runner.run()

    assert [batch.key for batch in result.batches] == [
        "SCREWS",
        "CELLS",
        "FRAME",
        "MOTOR",
        "BATTERY",
        "EBIKE",
    ]
    assert [batch.batch_number for batch in result.batches] == [
        f"B-2026-{index:04d}" for index in range(1, 7)
    ]
    ebike = result.batches[-1]
    assert ebike.product_type == "EBIKE"
    assert ebike.component_count == 4  # BATTERY, FRAME, MOTOR + dopięte SCREWS
    assert ebike.steps[-1].completed is True
    battery = next(batch for batch in result.batches if batch.key == "BATTERY")
    assert any(step.kind == "checkpoint" and not step.delivered for step in battery.steps)
    # Bramka QA (etap 2) zatwierdzona dla każdej z 6 partii.
    assert len(approver.calls) == 6
    # Komponenty początkowe przekazane w POST /batches, a śrubki dopięte przyrostowo.
    assert operator.created[-1]["body"]["componentBatchIds"] is not None
    assert any("componentBatchIds" in link for link in operator.linked)


def test_runner_recalls_batch_after_steps() -> None:
    scenario = SupplyChainScenario(
        scenarioVersion=1,
        name="recall-chain",
        station={"reference": "ST-001"},
        seed=1,
        batches=[
            {
                "key": "CELLS",
                "productType": "CELLS",
                "steps": [{"stageId": 0}],
                "recall": {"reasonHash": "0x" + "11" * 32, "reasonCid": "bafy-demo-cid"},
            }
        ],
    )
    runner, _station, operator = make_runner(scenario)
    result = runner.run()
    assert result.batches[0].recalled is True
    assert operator.recalled and operator.recalled[0]["reasonCid"] == "bafy-demo-cid"


def test_runner_rejects_missing_approver() -> None:
    scenario = SupplyChainScenario(
        scenarioVersion=1,
        name="qa-chain",
        station={"reference": "ST-001"},
        seed=1,
        batches=[
            {
                "key": "EBIKE",
                "productType": "EBIKE",
                "steps": [{"stageId": 2, "approve": [{"operator": "primary"}]}],
            }
        ],
    )
    runner, _station, _operator = make_runner(scenario)  # brak approvers
    with pytest.raises(RunnerError):
        runner.run()




