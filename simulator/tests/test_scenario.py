"""Testy modelu i ładowania scenariuszy YAML (T020)."""

from __future__ import annotations

from pathlib import Path

import pytest
import yaml
from supply_chain_simulator.canonical import keccak256_text
from supply_chain_simulator.scenario import (
    Scenario,
    ScenarioError,
    default_scenarios_directory,
    load_scenario,
    override_batch_number,
)


def happy_path() -> Scenario:
    return load_scenario(default_scenarios_directory() / "ebike-happy-path.yaml")


def base_scenario() -> dict:
    return {
        "scenarioVersion": 1,
        "name": "test",
        "batchNumber": "B-2026-0001",
        "station": {"reference": "ST-001"},
        "seed": 1,
        "steps": [{"stageId": 0, "expect": {"outcome": "ACCEPTED"}}],
    }


def write_scenario(tmp_path: Path, data: object) -> Path:
    path = tmp_path / "scenario.yaml"
    path.write_text(yaml.safe_dump(data), encoding="utf-8")
    return path


def test_default_directory_contains_both_scenarios() -> None:
    directory = default_scenarios_directory()
    assert (directory / "ebike-happy-path.yaml").is_file()
    assert (directory / "ebike-qa-fail.yaml").is_file()


def test_happy_path_fields() -> None:
    scenario = happy_path()
    assert scenario.scenarioVersion == 1
    assert scenario.name == "ebike-happy-path"
    assert scenario.batchNumber == "B-2026-0001"
    assert scenario.station.reference == "ST-001"
    assert scenario.seed == 20261105
    assert [step.stageId for step in scenario.steps] == [0, 1]
    assert all(step.expect.outcome is None for step in scenario.steps)
    assert all(step.forceQaFail is False for step in scenario.steps)
    assert all(step.expect.httpStatus == 202 for step in scenario.steps)


def test_qa_fail_scenario_marks_the_failing_step() -> None:
    scenario = load_scenario(default_scenarios_directory() / "ebike-qa-fail.yaml")
    assert [step.stageId for step in scenario.steps] == [0, 1]
    assert scenario.steps[0].forceQaFail is False
    assert scenario.steps[1].forceQaFail is True
    assert scenario.steps[1].expect.outcome is None


def test_batch_id_is_keccak_of_batch_number() -> None:
    assert happy_path().batch_id() == keccak256_text("B-2026-0001")


def test_http_status_defaults_to_202(tmp_path: Path) -> None:
    scenario = load_scenario(write_scenario(tmp_path, base_scenario()))
    assert scenario.steps[0].expect.httpStatus == 202


def test_outcome_is_optional_but_accepted(tmp_path: Path) -> None:
    data = base_scenario()
    scenario = load_scenario(write_scenario(tmp_path, data))
    assert scenario.steps[0].expect.outcome == "ACCEPTED"


def test_missing_file_raises(tmp_path: Path) -> None:
    with pytest.raises(ScenarioError):
        load_scenario(tmp_path / "brak.yaml")


def test_non_mapping_yaml_raises(tmp_path: Path) -> None:
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, [1, 2, 3]))


def test_invalid_yaml_raises(tmp_path: Path) -> None:
    path = tmp_path / "broken.yaml"
    path.write_text("name: [unclosed", encoding="utf-8")
    with pytest.raises(ScenarioError):
        load_scenario(path)


def test_unknown_top_level_field_raises(tmp_path: Path) -> None:
    data = base_scenario()
    data["extra"] = 1
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


def test_unknown_step_field_raises(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"][0]["extra"] = 1
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


@pytest.mark.parametrize("batch_number", ["2026-0001", "B-26-0001", "B-2026-1"])
def test_bad_batch_number_raises(tmp_path: Path, batch_number: str) -> None:
    data = base_scenario()
    data["batchNumber"] = batch_number
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


def test_stages_must_be_sequential(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"] = [{"stageId": 1, "expect": {"outcome": "ACCEPTED"}}]
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


def test_empty_steps_are_rejected(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"] = []
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


def test_unknown_outcome_is_rejected(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"][0]["expect"]["outcome"] = "MAYBE"
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


def test_next_stage_and_error_code_are_optional_fields(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"][0]["expect"] = {"nextStage": 1}
    scenario = load_scenario(write_scenario(tmp_path, data))
    assert scenario.steps[0].expect.nextStage == 1
    assert scenario.steps[0].expect.errorCode is None


def test_negative_step_may_repeat_a_stage(tmp_path: Path) -> None:
    """Krok negatywny nie przesuwa licznika etapów, więc może powtórzyć etap 0."""
    data = base_scenario()
    data["steps"] = [
        {"stageId": 0, "expect": {"nextStage": 1}},
        {"stageId": 0, "expect": {"httpStatus": 409, "errorCode": "STAGE_ALREADY_COMPLETED"}},
    ]
    scenario = load_scenario(write_scenario(tmp_path, data))
    assert [step.stageId for step in scenario.steps] == [0, 0]
    assert scenario.steps[1].expect.errorCode == "STAGE_ALREADY_COMPLETED"


def test_negative_only_scenario_is_allowed(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"] = [{"stageId": 2, "expect": {"httpStatus": 422, "errorCode": "PROFILE_VIOLATION"}}]
    scenario = load_scenario(write_scenario(tmp_path, data))
    assert scenario.steps[0].expect.httpStatus == 422


def test_override_batch_number_recomputes_batch_id() -> None:
    scenario = override_batch_number(happy_path(), "B-2026-0010")
    assert scenario.batchNumber == "B-2026-0010"
    assert scenario.batch_id() == keccak256_text("B-2026-0010")


def test_override_batch_number_rejects_bad_value() -> None:
    with pytest.raises(ScenarioError):
        override_batch_number(happy_path(), "2026-0010")


def test_default_directory_contains_single_stage_scenarios() -> None:
    directory = default_scenarios_directory()
    assert (directory / "ebike-stage-0.yaml").is_file()
    assert (directory / "ebike-stage-1.yaml").is_file()


def test_shipped_stage_scenarios_have_expected_start_stage() -> None:
    directory = default_scenarios_directory()
    stage0 = load_scenario(directory / "ebike-stage-0.yaml")
    stage1 = load_scenario(directory / "ebike-stage-1.yaml")
    assert stage0.startStage == 0
    assert [step.stageId for step in stage0.steps] == [0]
    assert stage0.steps[0].expect.nextStage == 1
    assert stage1.startStage == 1
    assert [step.stageId for step in stage1.steps] == [1]
    assert stage1.steps[0].expect.nextStage == 2


def test_start_stage_defaults_to_zero(tmp_path: Path) -> None:
    scenario = load_scenario(write_scenario(tmp_path, base_scenario()))
    assert scenario.startStage == 0


def test_single_stage_one_scenario_loads(tmp_path: Path) -> None:
    data = base_scenario()
    data["startStage"] = 1
    data["steps"] = [{"stageId": 1, "expect": {"httpStatus": 202, "nextStage": 2}}]
    scenario = load_scenario(write_scenario(tmp_path, data))
    assert scenario.startStage == 1
    assert [step.stageId for step in scenario.steps] == [1]


def test_start_stage_one_rejects_step_zero(tmp_path: Path) -> None:
    """`startStage: 1` nie może zaczynać od etapu 0 (to nie jest pełny przebieg)."""
    data = base_scenario()  # krok stageId 0
    data["startStage"] = 1
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


def test_start_stage_rejects_gap_in_positive_steps(tmp_path: Path) -> None:
    data = base_scenario()
    data["startStage"] = 1
    data["steps"] = [
        {"stageId": 1, "expect": {"httpStatus": 202}},
        {"stageId": 3, "expect": {"httpStatus": 202}},
    ]
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


def test_start_stage_out_of_range_is_rejected(tmp_path: Path) -> None:
    data = base_scenario()
    data["startStage"] = 5
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


# --- approve / resume / completed (tydzień 6) ----------------------------------


def test_action_defaults_to_submit_and_approve_is_none(tmp_path: Path) -> None:
    scenario = load_scenario(write_scenario(tmp_path, base_scenario()))
    assert scenario.steps[0].action == "submit"
    assert scenario.steps[0].approve is None


def test_resume_step_may_repeat_a_stage(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"] = [
        {"stageId": 0, "forceQaFail": True, "expect": {"httpStatus": 202}},
        {"stageId": 0, "action": "resume", "expect": {"httpStatus": 202, "nextStage": 1}},
    ]
    scenario = load_scenario(write_scenario(tmp_path, data))
    assert scenario.steps[1].action == "resume"


def test_resume_step_does_not_advance_the_submit_sequence(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"] = [
        {"stageId": 0, "forceQaFail": True, "expect": {"httpStatus": 202}},
        {"stageId": 0, "action": "resume", "expect": {"httpStatus": 202, "nextStage": 1}},
        {"stageId": 1, "expect": {"httpStatus": 202, "nextStage": 2}},
    ]
    scenario = load_scenario(write_scenario(tmp_path, data))
    assert [step.action for step in scenario.steps] == ["submit", "resume", "submit"]


def test_unknown_action_is_rejected(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"][0]["action"] = "cancel"
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


def test_approve_attempts_are_parsed(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"] = [
        {"stageId": 0, "expect": {"httpStatus": 202, "nextStage": 1}},
        {"stageId": 1, "expect": {"httpStatus": 202, "nextStage": 2}},
        {
            "stageId": 2,
            "approve": [{"operator": "secondary", "expect": {"httpStatus": 409, "errorCode": "APPROVAL_CONFLICT"}}],
            "expect": {"httpStatus": 202, "nextStage": 3},
        },
    ]
    scenario = load_scenario(write_scenario(tmp_path, data))
    attempt = scenario.steps[2].approve[0]
    assert attempt.operator == "secondary"
    assert attempt.expect.httpStatus == 409
    assert attempt.expect.errorCode == "APPROVAL_CONFLICT"


def test_approve_defaults_to_primary_and_200(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"] = [{"stageId": 0, "approve": [{}], "expect": {"httpStatus": 202}}]
    scenario = load_scenario(write_scenario(tmp_path, data))
    attempt = scenario.steps[0].approve[0]
    assert attempt.operator == "primary"
    assert attempt.expect.httpStatus == 200


def test_approve_on_negative_step_is_rejected(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"] = [
        {
            "stageId": 2,
            "approve": [{"expect": {"httpStatus": 403}}],
            "expect": {"httpStatus": 422, "errorCode": "PROFILE_VIOLATION"},
        }
    ]
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


def test_approve_operator_must_be_primary_or_secondary(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"] = [
        {"stageId": 0, "approve": [{"operator": "third"}], "expect": {"httpStatus": 202}}
    ]
    with pytest.raises(ScenarioError):
        load_scenario(write_scenario(tmp_path, data))


def test_completed_expectation_is_parsed(tmp_path: Path) -> None:
    data = base_scenario()
    data["steps"] = [{"stageId": 0, "expect": {"httpStatus": 202, "completed": True}}]
    scenario = load_scenario(write_scenario(tmp_path, data))
    assert scenario.steps[0].expect.completed is True


def test_shipped_two_keys_scenario_loads() -> None:
    scenario = load_scenario(default_scenarios_directory() / "ebike-two-keys.yaml")
    assert [step.stageId for step in scenario.steps] == [0, 1, 2, 3]
    assert scenario.steps[2].approve is not None
    assert scenario.steps[2].approve[0].operator == "primary"
    assert scenario.steps[3].expect.completed is True


def test_shipped_resume_scenario_loads() -> None:
    scenario = load_scenario(
        default_scenarios_directory() / "ebike-resume-after-rejected.yaml"
    )
    assert scenario.steps[0].forceQaFail is True
    assert scenario.steps[1].action == "resume"


def test_shipped_negative_approval_scenarios_load() -> None:
    directory = default_scenarios_directory()
    same = load_scenario(directory / "ebike-approval-same-address.yaml")
    assert same.steps[0].approve[0].expect.httpStatus == 403
    two = load_scenario(directory / "ebike-approval-two-operators.yaml")
    assert two.steps[0].approve[1].operator == "secondary"
    assert two.steps[0].approve[1].expect.errorCode == "APPROVAL_CONFLICT"
    expired = load_scenario(directory / "ebike-approval-expired.yaml")
    assert expired.steps[0].approve[0].expect.httpStatus == 410


# --- odporność i konkurencja (tydzień 7) --------------------------------------


def test_shipped_certificate_scenarios_load() -> None:
    directory = default_scenarios_directory()
    invalid = load_scenario(directory / "ebike-certificate-invalid.yaml")
    assert invalid.steps[0].expect.httpStatus == 403
    assert invalid.steps[0].expect.errorCode == "CERTIFICATE_INVALID"
    revoked = load_scenario(directory / "ebike-certificate-revoked.yaml")
    assert revoked.steps[0].expect.httpStatus == 403
    assert revoked.steps[0].expect.errorCode is None


def test_shipped_idempotent_retry_scenario_loads() -> None:
    scenario = load_scenario(default_scenarios_directory() / "ebike-idempotent-retry.yaml")
    assert [step.stageId for step in scenario.steps] == [0]
    assert scenario.steps[0].expect.nextStage == 1
