"""Testy runnera scenariusza (T020): tryb accept-only (202) i tryb z `outcome`.

Klient HTTP działa na `httpx.MockTransport`. W trybie tygodnia 2 (`outcome`
pominięty) runner kończy krok po `202` i NIE czyta statusu polecenia; gdy
`outcome` jest podane, czeka na status terminalny i porównuje wynik.
"""

from __future__ import annotations

import json
from pathlib import Path

import httpx
import pytest
from supply_chain_simulator.certificate import sign_certificate
from supply_chain_simulator.chain import BatchState
from supply_chain_simulator.client import ApiError, CommandStatus, SimulatorApiClient
from supply_chain_simulator.config import SimulatorConfig
from supply_chain_simulator.identity import StationKeyFile
from supply_chain_simulator.models import StageApprovalMessage
from supply_chain_simulator.runner import Runner, RunnerError
from supply_chain_simulator.scenario import Scenario, default_scenarios_directory, load_scenario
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


def scenario(name: str) -> Scenario:
    return load_scenario(default_scenarios_directory() / f"{name}.yaml")


def scenario_with_outcome(*, force_fail: bool, outcome: str) -> Scenario:
    return Scenario(
        **{
            "scenarioVersion": 1,
            "name": "outcome-path",
            "batchNumber": "B-2026-0001",
            "station": {"reference": "ST-001"},
            "seed": 1,
            "steps": [
                {
                    "stageId": 0,
                    "forceQaFail": force_fail,
                    "expect": {"httpStatus": 202, "outcome": outcome},
                }
            ],
        }
    )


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


def station_key() -> StationKeyFile:
    return StationKeyFile(
        address=ANVIL_ADDRESS_1, private_key=ANVIL_KEY_1, path=Path("/tmp/station-key.json")
    )


def make_api(*, terminal_status: str | None = "CONFIRMED") -> tuple[SimulatorApiClient, dict]:
    """Klient bez sieci; `outcome` zależy od `qaPassed` z body; zwraca licznik żądań."""
    state: dict = {"posts": 0, "gets": 0, "qa": {}}

    def handler(request: httpx.Request) -> httpx.Response:
        if request.method == "POST":
            body = json.loads(request.content)
            state["posts"] += 1
            command_id = f"cmd-{state['posts']}"
            state["qa"][command_id] = bool(body["report"]["qaPassed"])
            return httpx.Response(202, json={"commandId": command_id, "status": "ACCEPTED"})
        state["gets"] += 1
        command_id = request.url.path.rsplit("/", 1)[-1]
        if terminal_status is None:
            return httpx.Response(200, json={"commandId": command_id, "status": "PINNING"})
        if terminal_status == "FAILED":
            return httpx.Response(
                200, json={"commandId": command_id, "status": "FAILED", "failureCode": "REVERT"}
            )
        outcome = "ACCEPTED" if state["qa"].get(command_id) else "REJECTED"
        return httpx.Response(
            200, json={"commandId": command_id, "status": "CONFIRMED", "outcome": outcome}
        )

    client = SimulatorApiClient(
        BACKEND_URL, client=httpx.Client(transport=httpx.MockTransport(handler))
    )
    return client, state


class FakeChain:
    """Atrapa czytnika łańcucha: zwraca zadany `nextStage`, bez sieci."""

    def __init__(self, next_stage: int) -> None:
        self._next_stage = next_stage

    def get_batch(self, batch_id: str) -> BatchState:
        return BatchState(True, self._next_stage, False)

    def close(self) -> None:  # pragma: no cover - zgodność z interfejsem
        pass


def make_runner(
    active: Scenario, *, chain: object | None = None, terminal_status: str | None = "CONFIRMED"
) -> tuple[Runner, dict]:
    certificate, _ = sign_certificate(certificate_payload(), ANVIL_KEY_0)
    api, state = make_api(terminal_status=terminal_status)
    runner = Runner(
        config=config(),
        scenario=active,
        station_key=station_key(),
        certificate=certificate,
        api=api,
        chain=chain,
        clock=lambda: FIXED_NOW,
        poll_interval=0.0,
        sleep=lambda seconds: None,
    )
    return runner, state


def test_happy_path_accepts_and_does_not_read_commands() -> None:
    runner, state = make_runner(scenario("ebike-happy-path"))
    result = runner.run()
    assert result.outcomes == (None, None)  # tydzień 2: brak outcome
    assert [step.qa_passed for step in result.steps] == [True, True]
    assert [step.stage_id for step in result.steps] == [0, 1]
    assert all(step.status == "ACCEPTED" for step in result.steps)
    assert state == {"posts": 2, "gets": 0, "qa": state["qa"]}
    assert all(step.next_stage is None for step in result.steps)


def test_qa_fail_scenario_accepts_without_reading_commands() -> None:
    runner, state = make_runner(scenario("ebike-qa-fail"))
    result = runner.run()
    assert result.outcomes == (None, None)
    assert result.steps[1].qa_passed is False
    assert state["gets"] == 0


def test_accept_only_does_not_need_a_worker() -> None:
    """Nawet gdy status nigdy nie jest terminalny, accept-only kończy się sukcesem."""
    runner, _ = make_runner(scenario("ebike-happy-path"), terminal_status=None)
    assert runner.run().outcomes == (None, None)


def test_batch_id_comes_from_the_scenario() -> None:
    runner, _ = make_runner(scenario("ebike-happy-path"))
    assert runner.run().batch_id == scenario("ebike-happy-path").batch_id()


def test_chain_read_records_next_stage() -> None:
    runner, _ = make_runner(scenario("ebike-happy-path"), chain=FakeChain(2))
    assert [step.next_stage for step in runner.run().steps] == [2, 2]


def test_outcome_path_waits_for_confirmed() -> None:
    runner, state = make_runner(scenario_with_outcome(force_fail=False, outcome="ACCEPTED"))
    result = runner.run()
    assert result.outcomes == ("ACCEPTED",)
    assert result.steps[0].status == "CONFIRMED"
    assert state["gets"] >= 1


def test_expectation_mismatch_is_rejected() -> None:
    runner, _ = make_runner(scenario_with_outcome(force_fail=True, outcome="ACCEPTED"))
    with pytest.raises(RunnerError):
        runner.run()


def test_failed_command_is_rejected() -> None:
    runner, _ = make_runner(
        scenario_with_outcome(force_fail=False, outcome="ACCEPTED"), terminal_status="FAILED"
    )
    with pytest.raises(RunnerError):
        runner.run()


def test_exhausted_polling_is_rejected() -> None:
    runner, _ = make_runner(
        scenario_with_outcome(force_fail=False, outcome="ACCEPTED"), terminal_status=None
    )
    with pytest.raises(RunnerError):
        runner.run()


def test_non_202_expectation_is_a_negative_step() -> None:
    """Krok z innym statusem oczekuje odrzucenia; przyjęcie (202) jest błędem."""
    data = {
        "scenarioVersion": 1,
        "name": "wrong-status",
        "batchNumber": "B-2026-0001",
        "station": {"reference": "ST-001"},
        "seed": 1,
        "steps": [{"stageId": 0, "expect": {"httpStatus": 422, "errorCode": "PROFILE_VIOLATION"}}],
    }
    runner, _ = make_runner(Scenario(**data))
    with pytest.raises(RunnerError, match="przyjął zgłoszenie"):
        runner.run()


def projection_response(next_stage: int, *, completed: bool = False) -> httpx.Response:
    """Odpowiedź `200 BatchResponse` z publicznej projekcji partii."""
    return httpx.Response(
        200,
        json={
            "batchId": "0x" + "aa" * 32,
            "batchNumber": "B-2026-0007",
            "completed": completed,
            "nextStage": None if completed else next_stage,
            "projection": {"lastIndexedBlock": 1, "requiredConfirmations": 1, "stale": False},
        },
    )


def accepted_post(command_id: str) -> httpx.Response:
    """Odpowiedź `202 CommandAccepted` dla zgłoszenia etapu."""
    return httpx.Response(202, json={"commandId": command_id, "status": "ACCEPTED"})


def projection_api(
    get_responses: list[httpx.Response | Exception],
    post_responses: list[httpx.Response | Exception] | None = None,
) -> tuple[SimulatorApiClient, dict]:
    """Klient bez sieci: `POST stages` i `GET batches/{id}` zwracają kolejne odpowiedzi.

    Gdy `post_responses` się skończy, kolejne POST-y dostają `202` (tak jak
    przyjęcie zgłoszenia); GET-y powtarzają ostatnią odpowiedź z listy.
    """
    state: dict = {"posts": 0, "gets": 0}
    posts = post_responses or []

    def handler(request: httpx.Request) -> httpx.Response:
        if request.method == "POST":
            state["posts"] += 1
            index = state["posts"] - 1
            if index < len(posts):
                response = posts[index]
                if isinstance(response, Exception):
                    raise response
                return response
            return accepted_post(f"cmd-{state['posts']}")
        state["gets"] += 1
        index = min(state["gets"] - 1, len(get_responses) - 1)
        response = get_responses[index]
        if isinstance(response, Exception):
            raise response
        return response

    client = SimulatorApiClient(
        BACKEND_URL, client=httpx.Client(transport=httpx.MockTransport(handler))
    )
    return client, state


def runner_with_api(
    active: Scenario,
    api: SimulatorApiClient,
    *,
    poll_attempts: int = 3,
    approvers: dict | None = None,
) -> Runner:
    certificate, _ = sign_certificate(certificate_payload(), ANVIL_KEY_0)
    return Runner(
        config=config(),
        scenario=active,
        station_key=station_key(),
        certificate=certificate,
        api=api,
        clock=lambda: FIXED_NOW,
        poll_interval=0.0,
        poll_attempts=poll_attempts,
        approvers=approvers,
        sleep=lambda seconds: None,
    )


def scenario_with_next_stage(next_stage: int) -> Scenario:
    return Scenario(
        **{
            "scenarioVersion": 1,
            "name": "vertical",
            "batchNumber": "B-2026-0007",
            "station": {"reference": "ST-001"},
            "seed": 1,
            "steps": [{"stageId": 0, "expect": {"httpStatus": 202, "nextStage": next_stage}}],
        }
    )


def scenario_repeating_completed_stage() -> Scenario:
    return Scenario(
        **{
            "scenarioVersion": 1,
            "name": "repeat-stage",
            "batchNumber": "B-2026-0007",
            "station": {"reference": "ST-001"},
            "seed": 1,
            "steps": [
                {"stageId": 0, "expect": {"httpStatus": 202, "nextStage": 1}},
                {
                    "stageId": 0,
                    "expect": {"httpStatus": 409, "errorCode": "STAGE_ALREADY_COMPLETED"},
                },
            ],
        }
    )


def test_confirmation_mode_waits_until_next_stage_matches() -> None:
    api, state = projection_api(
        [httpx.Response(404), projection_response(0), projection_response(1)]
    )
    runner = runner_with_api(scenario_with_next_stage(1), api)
    result = runner.run()
    assert result.steps[0].next_stage == 1
    assert state == {"posts": 1, "gets": 3}


def test_confirmation_mode_times_out_without_confirmation() -> None:
    api, _ = projection_api([projection_response(0)])
    runner = runner_with_api(scenario_with_next_stage(1), api, poll_attempts=2)
    with pytest.raises(RunnerError, match="nie został potwierdzony"):
        runner.run()


def test_confirmation_mode_rejects_completed_batch() -> None:
    api, _ = projection_api([projection_response(0, completed=True)])
    runner = runner_with_api(scenario_with_next_stage(1), api)
    with pytest.raises(RunnerError, match="zakończona"):
        runner.run()


def test_negative_step_records_error_code() -> None:
    problem = httpx.Response(
        409,
        json={"status": 409, "code": "STAGE_ALREADY_COMPLETED", "correlationId": "c1"},
        headers={"Content-Type": "application/problem+json"},
    )
    api, state = projection_api(
        [projection_response(1)], [accepted_post("cmd-1"), problem]
    )
    runner = runner_with_api(scenario_repeating_completed_stage(), api)
    result = runner.run()
    assert result.steps[1].http_status == 409
    assert result.steps[1].error_code == "STAGE_ALREADY_COMPLETED"
    assert result.steps[1].status == "ERROR"
    assert state["posts"] == 2


def test_negative_step_with_wrong_code_is_rejected() -> None:
    problem = httpx.Response(
        409,
        json={"status": 409, "code": "SOMETHING_ELSE", "correlationId": "c1"},
        headers={"Content-Type": "application/problem+json"},
    )
    api, _ = projection_api([projection_response(1)], [accepted_post("cmd-1"), problem])
    runner = runner_with_api(scenario_repeating_completed_stage(), api)
    with pytest.raises(RunnerError, match="STAGE_ALREADY_COMPLETED"):
        runner.run()


def test_negative_step_that_is_accepted_is_rejected() -> None:
    api, _ = projection_api([projection_response(1)])
    runner = runner_with_api(scenario_repeating_completed_stage(), api)
    with pytest.raises(RunnerError, match="przyjął zgłoszenie"):
        runner.run()


def scenario_single_stage(stage_id: int, expected_next: int) -> Scenario:
    """Scenariusz samodzielnego kroku (`startStage=stage_id`) dla partii z GUI."""
    return Scenario(
        **{
            "scenarioVersion": 1,
            "name": f"stage-{stage_id}",
            "batchNumber": "B-2026-0007",
            "station": {"reference": "ST-001"},
            "seed": 1,
            "startStage": stage_id,
            "steps": [
                {"stageId": stage_id, "expect": {"httpStatus": 202, "nextStage": expected_next}}
            ],
        }
    )


def test_standalone_stage_checks_state_then_confirms() -> None:
    """Etap 1: precheck nextStage=1, po potwierdzeniu nextStage=2; bez prechecku nie ma POST."""
    api, state = projection_api([projection_response(1), projection_response(2)])
    runner = runner_with_api(scenario_single_stage(1, 2), api)
    result = runner.run()
    assert result.steps[0].next_stage == 2
    assert state == {"posts": 1, "gets": 2}


def test_standalone_stage_waits_for_state_before_submitting() -> None:
    """404 z projekcji (indexer nie widzi partii) nie blokuje: czekamy na nextStage=1."""
    api, state = projection_api(
        [httpx.Response(404), projection_response(1), projection_response(2)]
    )
    runner = runner_with_api(scenario_single_stage(1, 2), api)
    result = runner.run()
    assert result.steps[0].next_stage == 2
    assert state["posts"] == 1


def test_standalone_stage_with_wrong_state_is_not_submitted() -> None:
    """Partia nadal na etapie 0: etap 1 nie jest wysyłany, runner kończy błędem."""
    api, state = projection_api([projection_response(0)])
    runner = runner_with_api(scenario_single_stage(1, 2), api, poll_attempts=2)
    with pytest.raises(RunnerError, match="nie pozwala na etap 1"):
        runner.run()
    assert state["posts"] == 0


def test_standalone_stage_on_completed_batch_is_rejected() -> None:
    api, _ = projection_api([projection_response(0, completed=True)])
    runner = runner_with_api(scenario_single_stage(1, 2), api)
    with pytest.raises(RunnerError, match="zakończona"):
        runner.run()


def test_full_scenario_does_not_precheck_state() -> None:
    """Pełny scenariusz (startStage=0) startuje od nowej partii i nie robi prechecku."""
    api, state = projection_api([projection_response(0), projection_response(1)])
    runner = runner_with_api(scenario_with_next_stage(1), api)
    result = runner.run()
    assert result.steps[0].next_stage == 1
    assert state == {"posts": 1, "gets": 2}


# --- approve / resume / completed (tydzień 6) ----------------------------------


class FakeApprover:
    """Atrapa operatora QA: zapisuje wywołania i zwraca/rzuca zadany wynik."""

    def __init__(self, *, error: ApiError | None = None) -> None:
        self.calls: list[tuple[str, StageApprovalMessage]] = []
        self._error = error

    def approve(self, command_id: str, message: StageApprovalMessage) -> CommandStatus:
        self.calls.append((command_id, message))
        if self._error is not None:
            raise self._error
        return CommandStatus(commandId=command_id, status="READY_TO_SUBMIT")


def approval_problem(status: int, code: str) -> ApiError:
    return ApiError("approval odrzucone", status=status, code=code)


def scenario_two_keys() -> Scenario:
    return Scenario(
        **{
            "scenarioVersion": 1,
            "name": "two-keys",
            "batchNumber": "B-2026-0007",
            "station": {"reference": "ST-001"},
            "seed": 1,
            "steps": [
                {"stageId": 0, "expect": {"httpStatus": 202, "nextStage": 1}},
                {"stageId": 1, "expect": {"httpStatus": 202, "nextStage": 2}},
                {
                    "stageId": 2,
                    "approve": [{"operator": "primary", "expect": {"httpStatus": 200}}],
                    "expect": {"httpStatus": 202, "nextStage": 3},
                },
            ],
        }
    )


def test_two_keys_flow_calls_approver_for_stage_two() -> None:
    api, state = projection_api(
        [projection_response(1), projection_response(2), projection_response(3)]
    )
    approver = FakeApprover()
    runner = runner_with_api(scenario_two_keys(), api, approvers={"primary": approver})

    result = runner.run()

    assert [step.next_stage for step in result.steps] == [1, 2, 3]
    assert state["posts"] == 3
    assert len(approver.calls) == 1
    _, message = approver.calls[0]
    assert message.batchId == scenario_two_keys().batch_id()
    assert message.stageId == 2
    assert message.reportHash.startswith("0x")


def test_approve_expected_rejection_is_accepted() -> None:
    scenario = Scenario(
        **{
            "scenarioVersion": 1,
            "name": "approval-403",
            "batchNumber": "B-2026-0007",
            "station": {"reference": "ST-001"},
            "seed": 1,
            "steps": [
                {
                    "stageId": 0,
                    "approve": [{"operator": "primary", "expect": {"httpStatus": 403}}],
                    "expect": {"httpStatus": 202},
                }
            ],
        }
    )
    api, state = projection_api([projection_response(0)])
    approver = FakeApprover(error=approval_problem(403, "FORBIDDEN"))
    runner = runner_with_api(scenario, api, approvers={"primary": approver})

    result = runner.run()

    assert result.steps[0].status == "ACCEPTED"
    assert state["posts"] == 1
    assert len(approver.calls) == 1


def test_approve_rejection_when_success_expected_is_error() -> None:
    api, _ = projection_api(
        [projection_response(1), projection_response(2), projection_response(3)]
    )
    approver = FakeApprover(error=approval_problem(403, "FORBIDDEN"))
    runner = runner_with_api(scenario_two_keys(), api, approvers={"primary": approver})

    with pytest.raises(RunnerError, match="oczekiwano zapisu"):
        runner.run()


def test_approve_success_when_rejection_expected_is_error() -> None:
    scenario = Scenario(
        **{
            "scenarioVersion": 1,
            "name": "approval-should-fail",
            "batchNumber": "B-2026-0007",
            "station": {"reference": "ST-001"},
            "seed": 1,
            "steps": [
                {
                    "stageId": 0,
                    "approve": [{"operator": "primary", "expect": {"httpStatus": 409}}],
                    "expect": {"httpStatus": 202},
                }
            ],
        }
    )
    api, _ = projection_api([projection_response(0)])
    approver = FakeApprover()  # zwraca sukces (200)
    runner = runner_with_api(scenario, api, approvers={"primary": approver})

    with pytest.raises(RunnerError, match="przyjęte"):
        runner.run()


def test_missing_approver_is_rejected_after_submit() -> None:
    api, state = projection_api(
        [projection_response(1), projection_response(2), projection_response(3)]
    )
    runner = runner_with_api(scenario_two_keys(), api)  # brak approvers

    with pytest.raises(RunnerError, match="brak klucza operatora"):
        runner.run()
    assert state["posts"] == 3  # etap 2 wysłany, ale approval nie wykonane


def test_second_operator_conflict_is_checked() -> None:
    scenario = Scenario(
        **{
            "scenarioVersion": 1,
            "name": "two-operators",
            "batchNumber": "B-2026-0007",
            "station": {"reference": "ST-001"},
            "seed": 1,
            "steps": [
                {
                    "stageId": 0,
                    "approve": [
                        {"operator": "primary", "expect": {"httpStatus": 200}},
                        {
                            "operator": "secondary",
                            "expect": {"httpStatus": 409, "errorCode": "APPROVAL_CONFLICT"},
                        },
                    ],
                    "expect": {"httpStatus": 202},
                }
            ],
        }
    )
    api, _ = projection_api([projection_response(0)])
    primary = FakeApprover()
    secondary = FakeApprover(error=approval_problem(409, "APPROVAL_CONFLICT"))
    runner = runner_with_api(
        scenario, api, approvers={"primary": primary, "secondary": secondary}
    )

    runner.run()

    assert len(primary.calls) == 1
    assert len(secondary.calls) == 1


def test_resume_step_submits_a_new_report() -> None:
    api, state = projection_api([projection_response(1)])
    runner = runner_with_api(scenario("ebike-resume-after-rejected"), api)

    result = runner.run()

    assert [step.stage_id for step in result.steps] == [0, 0]
    assert state["posts"] == 2
    assert result.steps[1].next_stage == 1


def test_completed_expectation_waits_for_projection() -> None:
    scenario = Scenario(
        **{
            "scenarioVersion": 1,
            "name": "last-stage",
            "batchNumber": "B-2026-0007",
            "station": {"reference": "ST-001"},
            "seed": 1,
            "steps": [{"stageId": 0, "expect": {"httpStatus": 202, "completed": True}}],
        }
    )
    api, state = projection_api([projection_response(0, completed=True)])
    runner = runner_with_api(scenario, api)

    result = runner.run()

    assert result.steps[0].status == "ACCEPTED"
    assert state["posts"] == 1


def test_completed_expectation_times_out() -> None:
    scenario = Scenario(
        **{
            "scenarioVersion": 1,
            "name": "last-stage",
            "batchNumber": "B-2026-0007",
            "station": {"reference": "ST-001"},
            "seed": 1,
            "steps": [{"stageId": 0, "expect": {"httpStatus": 202, "completed": True}}],
        }
    )
    api, _ = projection_api([projection_response(0, completed=False)])
    runner = runner_with_api(scenario, api, poll_attempts=2)

    with pytest.raises(RunnerError, match="zakończona"):
        runner.run()


# --- submit_repeats: 10x retry = 1 efekt (tydzień 7) --------------------------


def repeat_api(*, same_command_id: bool = True) -> tuple[SimulatorApiClient, dict]:
    """Klient bez sieci: zwraca stały albo rosnący `commandId` (idempotencja)."""
    state: dict = {"posts": 0, "bodies": []}

    def handler(request: httpx.Request) -> httpx.Response:
        state["posts"] += 1
        state["bodies"].append(request.content)
        command_id = "cmd-1" if same_command_id else f"cmd-{state['posts']}"
        return httpx.Response(202, json={"commandId": command_id, "status": "ACCEPTED"})

    client = SimulatorApiClient(
        BACKEND_URL, client=httpx.Client(transport=httpx.MockTransport(handler))
    )
    return client, state


def runner_with_repeats(active: Scenario, api: SimulatorApiClient, repeats: int) -> Runner:
    certificate, _ = sign_certificate(certificate_payload(), ANVIL_KEY_0)
    return Runner(
        config=config(),
        scenario=active,
        station_key=station_key(),
        certificate=certificate,
        api=api,
        clock=lambda: FIXED_NOW,
        poll_interval=0.0,
        submit_repeats=repeats,
        sleep=lambda seconds: None,
    )


def test_repeat_submit_sends_identical_bytes_and_one_command_id() -> None:
    api, state = repeat_api()
    runner = runner_with_repeats(scenario("ebike-happy-path"), api, repeats=10)
    result = runner.run()
    assert result.outcomes == (None, None)
    # dwa kroki (etapy 0 i 1) po 10 prób każdy
    assert state["posts"] == 20
    # w obrębie jednego etapu wysyłane są te same bajty (identyczny podpisany raport)
    assert state["bodies"][0] == state["bodies"][9]


def test_repeat_submit_rejects_different_command_id() -> None:
    api, _ = repeat_api(same_command_id=False)
    runner = runner_with_repeats(scenario("ebike-happy-path"), api, repeats=3)
    with pytest.raises(RunnerError, match="inny commandId"):
        runner.run()


def test_submit_repeats_must_be_positive() -> None:
    api, _ = repeat_api()
    with pytest.raises(RunnerError, match="submit_repeats"):
        runner_with_repeats(scenario("ebike-happy-path"), api, repeats=0)
