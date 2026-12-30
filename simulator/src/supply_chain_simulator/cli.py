"""Punkt wejścia CLI symulatora.

CLI obsługuje ``--help``, ``--version``, ``--export-signature-vector``,
``--export-certificate-fixture``, ``--export-negative-fixtures``
(negatywne wektory profilu i zgodny negatyw), ``--export-valid-fixtures``
(poprawne raporty etapów 0-3), ``--export-certificate-negatives``
(wygasły i niezaufany wystawca), ``--station-key-out`` (generowanie
klucza stacji) i ``--issue-certificate`` (wystawienie certyfikatu kluczem
wystawcy z ``--issuer-key-env``). Tryb ``--scenario`` uruchamia scenariusz YAML
(stacja), a ``--approve-candidate`` to komenda operatora QA: podpis
``StageApproval`` kluczem ``--qa-key`` i ``POST .../approval``. Kroki ``approve``
w scenariuszu używają ``--qa-key``/``--qa-key-alt`` (dwóch operatorów), a ``resume``
ponawia etap według reguły zastępowania. Klient API dochodzi w kolejnych zadaniach. Uruchomienie bez argumentów jest
błędem użycia (kod 2), a nie cichym "poprawnym" zakończeniem.

Klucza prywatnego nie wypisujemy nigdy: logi podają tylko adresy i ścieżki.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
from collections.abc import Callable, Sequence

from supply_chain_simulator import __version__

EXIT_OK = 0
EXIT_FAILURE = 1
EXIT_USAGE = 2


def build_parser() -> argparse.ArgumentParser:
    """Zwraca parser argumentów CLI bez efektów ubocznych."""
    parser = argparse.ArgumentParser(
        prog="supply-chain-simulator",
        description=(
            "Symulator stacji montażowych: generowanie raportów, podpisy "
            "EIP-712 StageCompletion i klient API backendu."
        ),
    )
    parser.add_argument(
        "--version",
        action="version",
        version=f"%(prog)s {__version__}",
        help="wypisz wersję i zakończ",
    )
    parser.add_argument(
        "--export-signature-vector",
        nargs="?",
        const="",
        default=None,
        metavar="PATH",
        help=(
            "zapisz wspólny wektor podpisu "
            "(domyślnie shared/fixtures/signature-vector.json) i zakończ"
        ),
    )
    parser.add_argument(
        "--export-certificate-fixture",
        nargs="?",
        const="",
        default=None,
        metavar="PATH",
        help=(
            "zapisz przykładowy certyfikat stacji z podpisem wystawcy "
            "(domyślnie shared/fixtures/station-certificate.json) i zakończ"
        ),
    )
    parser.add_argument(
        "--export-negative-fixtures",
        nargs="?",
        const="",
        default=None,
        metavar="DIR",
        help=(
            "zapisz negatywne fixture'y (naruszenia profilu etapów 0-3 + report-qa-fail.json) "
            "(domyślnie katalog shared/fixtures) i zakończ"
        ),
    )
    parser.add_argument(
        "--export-valid-fixtures",
        nargs="?",
        const="",
        default=None,
        metavar="DIR",
        help=(
            "zapisz poprawne fixture'y etapów 0-3 (report-valid-stageN.json) "
            "(domyślnie katalog shared/fixtures) i zakończ"
        ),
    )
    parser.add_argument(
        "--export-certificate-negatives",
        nargs="?",
        const="",
        default=None,
        metavar="DIR",
        help=(
            "zapisz negatywne warianty certyfikatu (wygasły, niezaufany wystawca) "
            "(domyślnie katalog shared/fixtures) i zakończ"
        ),
    )
    parser.add_argument(
        "--export-dec18-fixtures",
        nargs="?",
        const="",
        default=None,
        metavar="DIR",
        help=(
            "zapisz fixture'y DEC-18 (certyfikat wszystkich etapów + raport dostawy) "
            "(domyślnie katalog shared/fixtures) i zakończ"
        ),
    )
    parser.add_argument(
        "--station-key-out",
        metavar="PATH",
        help=(
            "wygeneruj klucz stacji, zapisz go w pliku 0600 poza repozytorium "
            "(albo w infrastructure/local/secrets/) i zakończ"
        ),
    )
    parser.add_argument(
        "--issue-certificate",
        action="store_true",
        help="wystaw certyfikat stacji kluczem wystawcy z --issuer-key-env i zakończ",
    )
    parser.add_argument("--station-address", metavar="ADDRESS", help="adres EVM stacji")
    parser.add_argument(
        "--station-id",
        metavar="TEXT|0x...",
        help="identyfikator stacji: tekst (keccak256) albo gotowy bytes32",
    )
    parser.add_argument(
        "--certificate-id",
        metavar="TEXT|0x...",
        help="serial certyfikatu: tekst (keccak256) albo gotowy bytes32",
    )
    parser.add_argument(
        "--chain-id", type=int, default=31337, metavar="INT", help="chainId certyfikatu"
    )
    parser.add_argument(
        "--verifying-contract", metavar="ADDRESS", help="adres wdrożonego SupplyChain"
    )
    parser.add_argument(
        "--allowed-stage-ids",
        default="0,1,2,3",
        metavar="LIST",
        help="dozwolone etapy, np. 0,1,2,3 (domyślnie wszystkie)",
    )
    parser.add_argument(
        "--issued-at", type=int, metavar="UNIX", help="początek ważności (domyślnie teraz)"
    )
    parser.add_argument(
        "--valid-days", type=int, default=365, metavar="DAYS", help="ważność certyfikatu w dniach"
    )
    parser.add_argument(
        "--issuer-key-env",
        default="ADMIN_PRIVATE_KEY",
        metavar="NAME",
        help="zmienna środowiskowa z kluczem wystawcy (wartości nie wypisujemy)",
    )
    parser.add_argument(
        "--certificate-out",
        metavar="PATH",
        help=(
            "plik certyfikatu (domyślnie infrastructure/local/secrets/"
            "station-certificate-<adres>.json); `-` wypisuje na stdout"
        ),
    )
    parser.add_argument(
        "--scenario", metavar="PATH", help="scenariusz YAML do uruchomienia (tryb run)"
    )
    parser.add_argument(
        "--supply-chain-scenario",
        metavar="PATH",
        help="scenariusz łańcucha (drzewo partii, DEC-18) do uruchomienia",
    )
    parser.add_argument(
        "--operator-key",
        metavar="PATH",
        help="plik klucza operatora (OPERATOR_ROLE) do tworzenia partii i recallu",
    )
    parser.add_argument(
        "--operator-key-env",
        metavar="NAME",
        help="zmienna środowiskowa, której wartość to ścieżka do pliku klucza operatora",
    )
    parser.add_argument(
        "--recall-batch",
        metavar="B-RRRR-NNNN",
        help="tryb recall: ogłoś akcję serwisową dla partii o tym numerze i zakończ",
    )
    parser.add_argument(
        "--recall-reason",
        metavar="TEXT",
        help="tryb recall: treść uzasadnienia akcji serwisowej (dokument w IPFS)",
    )
    parser.add_argument(
        "--kubo-url",
        default="http://127.0.0.1:5001",
        metavar="URL",
        help="adres API Kubo do przypięcia dokumentu powodu (tryb recall)",
    )
    parser.add_argument(
        "--backend-url", metavar="URL", help="adres backendu, np. http://127.0.0.1:8080"
    )
    parser.add_argument(
        "--rpc-url", metavar="URL", help="adres RPC, np. http://127.0.0.1:8545"
    )
    parser.add_argument(
        "--station-key", metavar="PATH", help="plik klucza stacji (0600, poza repozytorium)"
    )
    parser.add_argument("--certificate", metavar="PATH", help="plik certyfikatu stacji (JSON)")
    parser.add_argument(
        "--qa-key",
        metavar="PATH",
        help="plik klucza operatora QA (0600, poza repozytorium) do kroków approve",
    )
    parser.add_argument(
        "--qa-key-env",
        metavar="NAME",
        help="zmienna środowiskowa, której wartość to ścieżka do pliku klucza operatora QA",
    )
    parser.add_argument(
        "--qa-key-alt",
        metavar="PATH",
        help="drugi plik klucza operatora QA (scenariusz dwóch operatorów, 409)",
    )
    parser.add_argument(
        "--approve-candidate",
        metavar="COMMAND_ID",
        help="tryb approve: zatwierdź kandydata QA o podanym commandId (wymaga --qa-key)",
    )
    parser.add_argument(
        "--batch-number",
        metavar="B-RRRR-NNNN",
        help="nadpisz numer partii ze scenariusza (np. numer nadany przez backend)",
    )
    parser.add_argument(
        "--seed", type=int, metavar="INT", help="seed pomiarów (domyślnie z scenariusza)"
    )
    parser.add_argument(
        "--timeout", type=float, default=10.0, metavar="SECONDS", help="timeout HTTP/RPC"
    )
    parser.add_argument(
        "--token-env", metavar="NAME", help="zmienna środowiskowa z tokenem Bearer (nie wypisywany)"
    )
    parser.add_argument(
        "--wait-attempts",
        type=int,
        default=6,
        metavar="INT",
        help="ile razy sprawdzić potwierdzenie/status przed błędem (tryb --scenario)",
    )
    parser.add_argument(
        "--wait-interval",
        type=float,
        default=1.0,
        metavar="SECONDS",
        help="przerwa między próbami potwierdzenia/statusu (tryb --scenario)",
    )
    parser.add_argument(
        "--repeat-submit",
        type=int,
        default=1,
        metavar="INT",
        help=(
            "tryb --scenario: wyślij każde zgłoszenie etapu INT razy identycznymi "
            "bajtami i wymagaj jednego commandId (idempotencja, 10 = pokaz retry)"
        ),
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="tryb --scenario: sprawdź konfigurację, klucz, certyfikat i plan, bez sieci",
    )
    return parser


def _as_bytes32(value: str, derive: Callable[[str], str]) -> str:
    """Przyjmuje gotowy `0x` + 64 hex albo tekst, który zamieniamy na keccak256."""
    text = value.strip()
    if text.startswith("0x") and len(text) == 66:
        return text.lower()
    return derive(text)


def _parse_stage_ids(value: str) -> list[int]:
    """Zamienia `0,1,2,3` na numery etapów; zakres i kolejność sprawdza model."""
    parts = [part.strip() for part in value.split(",") if part.strip()]
    if not parts:
        raise ValueError("lista etapów nie może być pusta")
    try:
        return [int(part) for part in parts]
    except ValueError as exc:
        raise ValueError(f"etapy muszą być liczbami całkowitymi: {value!r}") from exc


def _station_key_mode(args: argparse.Namespace) -> int:
    """Generuje klucz stacji i zapisuje go poza repozytorium (0600)."""
    from pathlib import Path

    from supply_chain_simulator.identity import (
        IdentityError,
        generate_station_key,
        save_station_key,
    )

    _, private_key = generate_station_key()
    try:
        key_file = save_station_key(Path(args.station_key_out), private_key)
    except IdentityError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return EXIT_FAILURE

    # Klucz prywatny nigdy nie trafia na wyjście - podajemy tylko adres i ścieżkę.
    print(f"zapisano klucz stacji dla adresu {key_file.address} ({key_file.path})")
    return EXIT_OK


def _certificate_mode(args: argparse.Namespace) -> int:
    """Wystawia certyfikat stacji kluczem wystawcy z `--issuer-key-env`."""
    from pathlib import Path

    from supply_chain_simulator.certificate import certificate_id, sign_certificate, station_id
    from supply_chain_simulator.identity import (
        IdentityError,
        address_for_key,
        secrets_directory,
    )
    from supply_chain_simulator.models import CertificatePayload

    required = ("station_address", "station_id", "certificate_id", "verifying_contract")
    missing = [name for name in required if not getattr(args, name)]
    if missing:
        flags = ", ".join("--" + name.replace("_", "-") for name in missing)
        print(f"error: brak wymaganych opcji: {flags}", file=sys.stderr)
        return EXIT_USAGE

    issuer_key_hex = os.environ.get(args.issuer_key_env, "").strip()
    if not issuer_key_hex:
        print(
            f"error: brak klucza wystawcy w zmiennej {args.issuer_key_env} "
            "(sekrety trzymaj w .env poza Git)",
            file=sys.stderr,
        )
        return EXIT_FAILURE
    try:
        issuer_key = int(issuer_key_hex, 16)
    except ValueError:
        print(f"error: {args.issuer_key_env} nie jest kluczem hex", file=sys.stderr)
        return EXIT_FAILURE

    issued_at = args.issued_at if args.issued_at is not None else int(time.time())
    try:
        payload = CertificatePayload(
            schemaVersion=1,
            certificateId=_as_bytes32(args.certificate_id, certificate_id),
            stationId=_as_bytes32(args.station_id, station_id),
            stationAddress=args.station_address,
            issuerAddress=address_for_key(issuer_key),
            chainId=args.chain_id,
            verifyingContract=args.verifying_contract,
            issuedAt=issued_at,
            expiresAt=issued_at + args.valid_days * 24 * 3600,
            allowedStageIds=_parse_stage_ids(args.allowed_stage_ids),
        )
    except (ValueError, IdentityError) as exc:
        print(f"error: niepoprawny certyfikat: {exc}", file=sys.stderr)
        return EXIT_FAILURE

    if payload.stationAddress == payload.issuerAddress:
        print(
            "error: klucz wystawcy nie może być kluczem stacji "
            "(administrator i stacja to osobne konta)",
            file=sys.stderr,
        )
        return EXIT_FAILURE

    certificate, _ = sign_certificate(payload, issuer_key)
    text = json.dumps(certificate.model_dump(mode="json"), indent=2, ensure_ascii=False) + "\n"

    if args.certificate_out == "-":
        print(text, end="")
        return EXIT_OK

    target = (
        Path(args.certificate_out)
        if args.certificate_out
        else secrets_directory() / f"station-certificate-{payload.stationAddress}.json"
    )
    try:
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding="utf-8")
    except OSError as exc:
        print(f"error: nie udało się zapisać certyfikatu: {exc}", file=sys.stderr)
        return EXIT_FAILURE

    print(
        f"zapisano certyfikat {payload.certificateId} dla {payload.stationAddress} ({target})"
    )
    return EXIT_OK


def _resolve_qa_key_path(args: argparse.Namespace) -> str | None:
    """Ścieżka pliku klucza operatora QA: `--qa-key` albo wartość `--qa-key-env`."""
    if args.qa_key:
        return args.qa_key
    if args.qa_key_env:
        return os.environ.get(args.qa_key_env, "").strip() or None
    return None


def _resolve_operator_key_path(args: argparse.Namespace) -> str | None:
    """Ścieżka pliku klucza operatora: `--operator-key` albo `--operator-key-env`."""
    if args.operator_key:
        return args.operator_key
    if args.operator_key_env:
        return os.environ.get(args.operator_key_env, "").strip() or None
    return None


def _supply_chain_uses_approval(scenario: object) -> bool:
    """Czy którykolwiek krok scenariusza łańcucha używa bramki QA (`approve`)?"""
    for batch in scenario.batches:
        for step in batch.steps:
            if step.approve:
                return True
    return False


def _scenario_uses_approval(scenario: object) -> tuple[bool, bool]:
    """Zwraca, czy scenariusz używa kroku `approve` i czy sięga po `secondary`.

    `secondary` to drugi operator QA (`--qa-key-alt`) - scenariusz używa go do
    sprawdzenia konfliktu approval (`409 APPROVAL_CONFLICT`).
    """
    uses_approve = False
    uses_secondary = False
    for step in scenario.steps:
        if step.approve:
            uses_approve = True
            if any(attempt.operator == "secondary" for attempt in step.approve):
                uses_secondary = True
    return uses_approve, uses_secondary


def _describe_step(step: object) -> str:
    """Krótki opis trybu kroku do planu `--dry-run` (qa-fail, resume, approve, ...)."""
    parts: list[str] = []
    if step.action == "resume":
        parts.append("resume")
    if step.forceQaFail:
        parts.append("qa-fail")
    if step.approve:
        attempts = ", ".join(f"{a.operator}:{a.expect.httpStatus}" for a in step.approve)
        parts.append(f"approve[{attempts}]")
    return " ".join(parts) if parts else "qa-pass"


def _build_qa_operator(base_url: str, timeout: float, key_path: str, domain: object) -> tuple:
    """Buduje operatora QA: logowanie SIWE, a potem klient uwierzytelniony tokenem.

    Zwraca `(QaOperator, SimulatorApiClient)`; klienta trzeba zamknąć po użyciu.
    Token żyje tylko w pamięci. Klucz operatora jest osobny od klucza stacji.
    """
    from pathlib import Path

    from supply_chain_simulator.approval import QaOperator, login_operator
    from supply_chain_simulator.client import SimulatorApiClient
    from supply_chain_simulator.identity import load_operator_key

    operator_key = load_operator_key(Path(key_path))
    with SimulatorApiClient(base_url, timeout=timeout) as login_client:
        token = login_operator(login_client, operator_key)
    authenticated = SimulatorApiClient(base_url, token=token, timeout=timeout)
    return QaOperator(authenticated, operator_key, domain), authenticated


def _run_mode(args: argparse.Namespace) -> int:
    """Uruchamia scenariusz: konfiguracja, klucz/certyfikat stacji, runner, raport."""
    from pathlib import Path

    from supply_chain_simulator.chain import ChainReader
    from supply_chain_simulator.client import ApiError, SimulatorApiClient
    from supply_chain_simulator.config import ConfigError, SimulatorConfig
    from supply_chain_simulator.identity import (
        IdentityError,
        assert_station_ready,
        load_certificate,
        load_station_key,
    )
    from supply_chain_simulator.runner import Runner, RunnerError, domain_for
    from supply_chain_simulator.scenario import ScenarioError, load_scenario, override_batch_number

    required = [
        ("--station-key", args.station_key),
        ("--certificate", args.certificate),
        ("--verifying-contract", args.verifying_contract),
    ]
    if not args.dry_run:
        required += [
            ("--backend-url", args.backend_url),
            ("--rpc-url", args.rpc_url),
        ]
    missing = [name for name, value in required if not value]
    if missing:
        print(
            f"error: tryb --scenario wymaga argumentów: {', '.join(missing)}",
            file=sys.stderr,
        )
        return EXIT_USAGE

    token: str | None = None
    if args.token_env:
        token = os.environ.get(args.token_env)
        if not token:
            print(f"error: zmienna {args.token_env} jest pusta albo nieustawiona", file=sys.stderr)
            return EXIT_FAILURE

    try:
        scenario = load_scenario(args.scenario)
        if args.batch_number:
            scenario = override_batch_number(scenario, args.batch_number)
        station_key = load_station_key(Path(args.station_key))
        certificate = load_certificate(Path(args.certificate))
        assert_station_ready(certificate, station_key)
    except (ScenarioError, IdentityError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return EXIT_FAILURE

    uses_approve, uses_secondary = _scenario_uses_approval(scenario)
    qa_primary_path = _resolve_qa_key_path(args)

    if uses_approve and not qa_primary_path:
        print(
            "error: scenariusz używa kroku approve - podaj --qa-key albo --qa-key-env",
            file=sys.stderr,
        )
        return EXIT_USAGE
    if uses_secondary and not args.qa_key_alt:
        print("error: scenariusz używa drugiego operatora - podaj --qa-key-alt", file=sys.stderr)
        return EXIT_USAGE
    for label, path in (("--qa-key", qa_primary_path), ("--qa-key-alt", args.qa_key_alt)):
        if path and not Path(path).is_file():
            print(f"error: brak pliku klucza operatora QA ({label}): {path}", file=sys.stderr)
            return EXIT_FAILURE

    if args.repeat_submit < 1:
        print("error: --repeat-submit musi być co najmniej 1", file=sys.stderr)
        return EXIT_USAGE

    if args.dry_run:
        print(
            f"[dry-run] scenariusz {scenario.name}: partia {scenario.batchNumber} "
            f"-> batchId {scenario.batch_id()}"
        )
        print(f"  stacja {scenario.station.reference}: {station_key.address} (klucz i certyfikat OK)")
        print(f"  chainId {args.chain_id}, verifyingContract {args.verifying_contract}")
        if args.repeat_submit > 1:
            print(f"  retry: każde zgłoszenie etapu wysłane {args.repeat_submit}x (identyczne bajty)")
        if uses_approve:
            primary = "tak" if qa_primary_path else "brak"
            secondary = "tak" if args.qa_key_alt else "brak"
            print(f"  operator QA: primary={primary}, secondary={secondary}")
        for step in scenario.steps:
            outcome = f", outcome {step.expect.outcome}" if step.expect.outcome else ""
            next_stage = (
                f", nextStage {step.expect.nextStage}"
                if step.expect.nextStage is not None
                else ""
            )
            completed = ", completed" if step.expect.completed else ""
            print(
                f"  etap {step.stageId} [{_describe_step(step)}]: "
                f"-> HTTP {step.expect.httpStatus}{outcome}{next_stage}{completed}"
            )
        return EXIT_OK

    try:
        config = SimulatorConfig(
            backend_url=args.backend_url,
            rpc_url=args.rpc_url,
            chain_id=args.chain_id,
            verifying_contract=args.verifying_contract,
            station_key_path=Path(args.station_key),
            certificate_path=Path(args.certificate),
            seed=args.seed if args.seed is not None else scenario.seed,
            timeout=args.timeout,
            token=token,
        )
    except ConfigError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return EXIT_FAILURE

    api = SimulatorApiClient(config.backend_url, token=config.token, timeout=config.timeout)
    chain = ChainReader(config.rpc_url, config.verifying_contract, timeout=config.timeout)
    qa_clients: list[SimulatorApiClient] = []
    approvers: dict[str, object] = {}
    try:
        if uses_approve:
            # Logujemy operatora QA (SIWE) i trzymamy token tylko w pamięci.
            domain = domain_for(config.chain_id, config.verifying_contract)
            primary, primary_client = _build_qa_operator(
                config.backend_url, config.timeout, qa_primary_path, domain
            )
            approvers["primary"] = primary
            qa_clients.append(primary_client)
            print(f"  operator QA primary: {primary.address} (zalogowany)", file=sys.stderr)
            if uses_secondary:
                secondary, alt_client = _build_qa_operator(
                    config.backend_url, config.timeout, args.qa_key_alt, domain
                )
                approvers["secondary"] = secondary
                qa_clients.append(alt_client)
                print(
                    f"  operator QA secondary: {secondary.address} (zalogowany)",
                    file=sys.stderr,
                )
        result = Runner(
            config=config,
            scenario=scenario,
            station_key=station_key,
            certificate=certificate,
            api=api,
            chain=chain,
            poll_attempts=args.wait_attempts,
            poll_interval=args.wait_interval,
            approvers=approvers,
            submit_repeats=args.repeat_submit,
        ).run()
    except (RunnerError, ApiError, IdentityError) as exc:
        print(f"error: przebieg nie powiódł się: {exc}", file=sys.stderr)
        return EXIT_FAILURE
    finally:
        api.close()
        chain.close()
        for client in qa_clients:
            client.close()

    print(f"scenariusz {result.scenario}: partia {result.batch_id} ({len(result.steps)} kroki)")
    for step in result.steps:
        extra = ""
        if step.http_status != 202:
            extra = f" http={step.http_status} error={step.error_code}"
        print(
            f"  etap {step.stage_id}: qaPassed={step.qa_passed} status={step.status} "
            f"outcome={step.outcome} nextStage={step.next_stage}{extra}"
        )
    return EXIT_OK


def _await_operator_terminal(api: object, command_id: str, args: argparse.Namespace) -> object:
    """Czeka, aż polecenie operatora będzie terminalne (`CONFIRMED`/`FAILED`)."""
    for _ in range(args.wait_attempts):
        status = api.get_command(command_id)
        if status.is_terminal():
            return status
        time.sleep(args.wait_interval)
    raise ValueError(f"polecenie {command_id} nie zakończyło się w limicie prób")


def _await_impact(api: object, batch_id: str, args: argparse.Namespace) -> object:
    """Czeka, aż `/impact` pokaże dotknięte partie nadrzędne (propagację recallu)."""
    impact = api.get_batch_impact(batch_id)
    for _ in range(args.wait_attempts):
        if impact.impactedBatches:
            return impact
        time.sleep(args.wait_interval)
        impact = api.get_batch_impact(batch_id)
    return impact


def _recall_mode(args: argparse.Namespace) -> int:
    """Tryb recall: ogłasza akcję serwisową (Instant Recall) dla partii.

    Przypina dokument powodu w Kubo, liczy `reasonHash = keccak256(JCS(dokument))`,
    loguje operatora (SIWE), wysyła `POST /api/v1/batches/{batchId}/recall`, czeka
    na potwierdzenie, a potem pokazuje propagację (`GET .../impact`).
    """
    from pathlib import Path

    from supply_chain_simulator.approval import login_operator
    from supply_chain_simulator.canonical import canonical_bytes, keccak256_hex, keccak256_text
    from supply_chain_simulator.client import ApiError, SimulatorApiClient
    from supply_chain_simulator.identity import IdentityError, load_operator_key
    from supply_chain_simulator.ipfs import IpfsError, pin_bytes

    operator_path = _resolve_operator_key_path(args)
    required = [
        ("--backend-url", args.backend_url),
        ("--operator-key/--operator-key-env", operator_path),
    ]
    missing = [name for name, value in required if not value]
    if missing:
        print(
            "error: tryb --recall-batch wymaga argumentów: " + ", ".join(missing),
            file=sys.stderr,
        )
        return EXIT_USAGE
    if not Path(operator_path).is_file():
        print(f"error: brak pliku klucza operatora: {operator_path}", file=sys.stderr)
        return EXIT_FAILURE

    batch_number = args.recall_batch
    reason = {
        "recallSchemaVersion": 1,
        "standard": "EU-ESPR-2024-1781-RECALL-DEMO",
        "batchNumber": batch_number,
        "reason": args.recall_reason or "Wadliwa partia komponentu (demo) - akcja serwisowa.",
    }
    canonical = canonical_bytes(reason)
    reason_hash = keccak256_hex(canonical)
    try:
        reason_cid = pin_bytes(args.kubo_url, canonical, timeout=args.timeout)
    except IpfsError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return EXIT_FAILURE

    batch_id = keccak256_text(batch_number)
    print(f"partia {batch_number} -> batchId {batch_id}")
    print(f"reasonHash {reason_hash}, reasonCid {reason_cid}")

    try:
        operator_key = load_operator_key(Path(operator_path))
        with SimulatorApiClient(args.backend_url, timeout=args.timeout) as login_client:
            token = login_operator(login_client, operator_key)
        api = SimulatorApiClient(args.backend_url, token=token, timeout=args.timeout)
    except (IdentityError, ApiError) as exc:
        print(f"error: logowanie operatora nie powiodło się: {exc}", file=sys.stderr)
        return EXIT_FAILURE

    try:
        accepted = api.recall_batch(
            batch_id,
            reason_hash=reason_hash,
            reason_cid=reason_cid,
            idempotency_key=f"recall-{batch_number}-{int(time.time())}",
        )
        status = _await_operator_terminal(api, accepted.commandId, args)
        if status.status != "CONFIRMED":
            print(
                f"error: recall zakończony jako {status.status} "
                f"(failureCode={status.failureCode})",
                file=sys.stderr,
            )
            return EXIT_FAILURE
        impact = _await_impact(api, batch_id, args)
    except (ApiError, ValueError) as exc:
        print(f"error: recall nie powiódł się: {exc}", file=sys.stderr)
        return EXIT_FAILURE
    finally:
        api.close()

    print(f"recall CONFIRMED (command {status.commandId})")
    print(f"impact source: {impact.sourceBatchNumber} ({impact.sourceProductType})")
    for entry in impact.impactedBatches:
        print(
            f"  depth {entry.depth}: {entry.batchNumber} ({entry.productType}) "
            f"recalled={entry.recalled}"
        )
    return EXIT_OK


def _supply_chain_mode(args: argparse.Namespace) -> int:
    """Uruchamia scenariusz łańcucha (drzewo partii, DEC-18)."""
    from pathlib import Path

    from supply_chain_simulator.approval import login_operator
    from supply_chain_simulator.client import ApiError, SimulatorApiClient
    from supply_chain_simulator.config import ConfigError, SimulatorConfig
    from supply_chain_simulator.identity import (
        IdentityError,
        assert_station_ready,
        load_certificate,
        load_operator_key,
        load_station_key,
    )
    from supply_chain_simulator.runner import RunnerError, domain_for
    from supply_chain_simulator.scenario import ScenarioError, load_supply_chain_scenario
    from supply_chain_simulator.supply_chain import SupplyChainRunner

    operator_path = _resolve_operator_key_path(args)
    required = [
        ("--station-key", args.station_key),
        ("--certificate", args.certificate),
        ("--verifying-contract", args.verifying_contract),
    ]
    if not args.dry_run:
        required += [
            ("--backend-url", args.backend_url),
            ("--rpc-url", args.rpc_url),
            ("--operator-key/--operator-key-env", operator_path),
        ]
    missing = [name for name, value in required if not value]
    if missing:
        print(
            "error: tryb --supply-chain-scenario wymaga argumentów: " + ", ".join(missing),
            file=sys.stderr,
        )
        return EXIT_USAGE

    try:
        scenario = load_supply_chain_scenario(args.supply_chain_scenario)
        station_key = load_station_key(Path(args.station_key))
        certificate = load_certificate(Path(args.certificate))
        assert_station_ready(certificate, station_key)
    except (ScenarioError, IdentityError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return EXIT_FAILURE

    uses_approval = _supply_chain_uses_approval(scenario)
    qa_primary_path = _resolve_qa_key_path(args)
    if uses_approval and not qa_primary_path:
        print(
            "error: scenariusz łańcucha używa bramki QA - podaj --qa-key albo --qa-key-env",
            file=sys.stderr,
        )
        return EXIT_USAGE
    for label, path in (("--qa-key", qa_primary_path), ("--operator-key", operator_path)):
        if path and not Path(path).is_file():
            print(f"error: brak pliku klucza ({label}): {path}", file=sys.stderr)
            return EXIT_FAILURE

    if args.dry_run:
        print(f"[dry-run] scenariusz łańcucha {scenario.name}: {len(scenario.batches)} partii")
        print(f"  stacja {scenario.station.reference}: {station_key.address} (klucz i certyfikat OK)")
        print(f"  chainId {args.chain_id}, verifyingContract {args.verifying_contract}")
        for batch in scenario.batches:
            refs = ", ".join([*batch.components, *batch.link]) or "-"
            recall = "tak" if batch.recall else "nie"
            print(
                f"  [{batch.key}] {batch.productType} (komponenty: {refs}), "
                f"kroki: {len(batch.steps)}, recall: {recall}"
            )
            for step in batch.steps:
                if step.checkpoint is not None:
                    kind = (
                        f"checkpoint {step.checkpoint.checkpointType} "
                        f"delivered={step.checkpoint.delivered}"
                    )
                else:
                    kind = "etap" + (" +approve" if step.approve else "")
                print(f"      stage {step.stageId}: {kind}")
        return EXIT_OK


    try:
        config = SimulatorConfig(
            backend_url=args.backend_url,
            rpc_url=args.rpc_url,
            chain_id=args.chain_id,
            verifying_contract=args.verifying_contract,
            station_key_path=Path(args.station_key),
            certificate_path=Path(args.certificate),
            seed=args.seed if args.seed is not None else scenario.seed,
            timeout=args.timeout,
            token=None,
        )
    except ConfigError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return EXIT_FAILURE

    api = SimulatorApiClient(config.backend_url, timeout=config.timeout)
    operator_client: SimulatorApiClient | None = None
    qa_clients: list[SimulatorApiClient] = []
    approvers: dict[str, object] = {}
    try:
        operator_key = load_operator_key(Path(operator_path))
        with SimulatorApiClient(config.backend_url, timeout=config.timeout) as login_client:
            operator_token = login_operator(login_client, operator_key)
        operator_client = SimulatorApiClient(
            config.backend_url, token=operator_token, timeout=config.timeout
        )
        print(f"  operator: {operator_key.address} (zalogowany)", file=sys.stderr)
        if uses_approval:
            domain = domain_for(config.chain_id, config.verifying_contract)
            primary, primary_client = _build_qa_operator(
                config.backend_url, config.timeout, qa_primary_path, domain
            )
            approvers["primary"] = primary
            qa_clients.append(primary_client)
            print(f"  operator QA primary: {primary.address} (zalogowany)", file=sys.stderr)
        result = SupplyChainRunner(
            config=config,
            scenario=scenario,
            station_key=station_key,
            certificate=certificate,
            api=api,
            operator=operator_client,
            approvers=approvers,
            poll_attempts=args.wait_attempts,
            poll_interval=args.wait_interval,
        ).run()
    except (RunnerError, ApiError, IdentityError) as exc:
        print(f"error: przebieg nie powiódł się: {exc}", file=sys.stderr)
        return EXIT_FAILURE
    finally:
        api.close()
        if operator_client is not None:
            operator_client.close()
        for client in qa_clients:
            client.close()

    print(f"scenariusz łańcucha {result.scenario}: {len(result.batches)} partii")
    for batch in result.batches:
        print(
            f"  [{batch.key}] {batch.product_type} {batch.batch_number} "
            f"(batchId {batch.batch_id}), komponenty: {batch.component_count}, "
            f"recall: {batch.recalled}"
        )
        for step in batch.steps:
            extra = step.checkpoint_type or ""
            print(
                f"      stage {step.stage_id} [{step.kind} {extra}] "
                f"nextStage={step.next_stage} completed={step.completed}"
            )
    return EXIT_OK


def _approve_mode(args: argparse.Namespace) -> int:
    """Tryb approve: operator QA zatwierdza kandydata o podanym `commandId`.

    Wykonuje SIWE login kluczem QA, odczytuje kandydata (`GET /qa/candidates/{id}`),
    podpisuje `StageApproval` dokładnie dla `(batchId, stageId, reportHash)` i
    `approvalDeadlineSuggested`, a potem wysyła `POST .../approval`. Operator nie
    płaci gazu. Nic nie zapisujemy w bazie ręcznie - approval zapisuje backend.
    """
    from pathlib import Path

    from supply_chain_simulator.approval import QaOperator, login_operator
    from supply_chain_simulator.client import ApiError, SimulatorApiClient
    from supply_chain_simulator.identity import IdentityError, load_operator_key
    from supply_chain_simulator.models import StageApprovalMessage
    from supply_chain_simulator.runner import domain_for

    qa_key_path = _resolve_qa_key_path(args)
    required = [
        ("--backend-url", args.backend_url),
        ("--verifying-contract", args.verifying_contract),
        ("--qa-key/--qa-key-env", qa_key_path),
    ]
    missing = [name for name, value in required if not value]
    if missing:
        print(
            "error: tryb --approve-candidate wymaga argumentów: " + ", ".join(missing),
            file=sys.stderr,
        )
        return EXIT_USAGE
    if not Path(qa_key_path).is_file():
        print(f"error: brak pliku klucza operatora QA: {qa_key_path}", file=sys.stderr)
        return EXIT_FAILURE

    try:
        operator_key = load_operator_key(Path(qa_key_path))
        with SimulatorApiClient(args.backend_url, timeout=args.timeout) as login_client:
            token = login_operator(login_client, operator_key)
        api = SimulatorApiClient(args.backend_url, token=token, timeout=args.timeout)
    except (IdentityError, ApiError) as exc:
        print(f"error: logowanie operatora QA nie powiodło się: {exc}", file=sys.stderr)
        return EXIT_FAILURE

    domain = domain_for(args.chain_id, args.verifying_contract)
    operator = QaOperator(api, operator_key, domain)
    try:
        candidate = api.get_qa_candidate(args.approve_candidate)
        if (
            candidate.batchId is None
            or candidate.stageId is None
            or candidate.reportHash is None
        ):
            print(
                "error: kandydat nie zawiera batchId/stageId/reportHash",
                file=sys.stderr,
            )
            return EXIT_FAILURE
        deadline = (
            candidate.approvalDeadlineSuggested
            if candidate.approvalDeadlineSuggested is not None
            else candidate.deadline
        )
        if deadline is None:
            print(
                "error: kandydat nie zawiera approvalDeadlineSuggested ani deadline",
                file=sys.stderr,
            )
            return EXIT_FAILURE
        status = operator.approve(
            args.approve_candidate,
            StageApprovalMessage(
                batchId=candidate.batchId,
                stageId=candidate.stageId,
                reportHash=candidate.reportHash,
                deadline=deadline,
            ),
        )
    except (ApiError, ValueError) as exc:
        print(f"error: approval nie powiodło się: {exc}", file=sys.stderr)
        return EXIT_FAILURE
    finally:
        api.close()

    print(
        f"approval zapisane dla {operator.address}: command {status.commandId} "
        f"status={status.status} outcome={status.outcome}"
    )
    return EXIT_OK


def main(argv: Sequence[str] | None = None) -> int:
    """Uruchamia CLI i zwraca kod wyjścia.

    ``argv`` służy do wstrzykiwania argumentów w testach; ``None`` oznacza
    ``sys.argv[1:]``. ``--help`` i ``--version`` kończy argparse przez
    ``SystemExit(0)``. ``EXIT_OK`` będzie zwracane po zaimplementowaniu trybów.
    """
    parser = build_parser()
    args = parser.parse_args(argv)

    if args.export_negative_fixtures is not None:
        # Import lokalny: pakiet nie ładuje eth-account przy samym imporcie.
        from pathlib import Path

        from supply_chain_simulator.vector import write_negative_fixtures

        directory = Path(args.export_negative_fixtures) if args.export_negative_fixtures else None
        try:
            paths = write_negative_fixtures(directory)
        except OSError as exc:
            print(f"error: nie udało się zapisać fixturów negatywnych: {exc}", file=sys.stderr)
            return EXIT_FAILURE
        for path in paths:
            print(f"zapisano wektor negatywny: {path}")
        return EXIT_OK

    if args.export_valid_fixtures is not None:
        from pathlib import Path

        from supply_chain_simulator.vector import write_valid_fixtures

        directory = Path(args.export_valid_fixtures) if args.export_valid_fixtures else None
        try:
            paths = write_valid_fixtures(directory)
        except OSError as exc:
            print(f"error: nie udało się zapisać poprawnych fixturów: {exc}", file=sys.stderr)
            return EXIT_FAILURE
        for path in paths:
            print(f"zapisano poprawny fixture: {path}")
        return EXIT_OK

    if args.export_certificate_negatives is not None:
        # Import lokalny: pakiet nie ładuje eth-account przy samym imporcie.
        from pathlib import Path

        from supply_chain_simulator.vector import write_certificate_negative_fixtures

        directory = (
            Path(args.export_certificate_negatives)
            if args.export_certificate_negatives
            else None
        )
        try:
            paths = write_certificate_negative_fixtures(directory)
        except OSError as exc:
            print(f"error: nie udało się zapisać wariantów certyfikatu: {exc}", file=sys.stderr)
            return EXIT_FAILURE
        for path in paths:
            print(f"zapisano certyfikat negatywny: {path}")
        return EXIT_OK

    if args.export_dec18_fixtures is not None:
        # Import lokalny: pakiet nie ładuje eth-account przy samym imporcie.
        from pathlib import Path

        from supply_chain_simulator.vector import write_dec18_fixtures

        directory = Path(args.export_dec18_fixtures) if args.export_dec18_fixtures else None
        try:
            paths = write_dec18_fixtures(directory)
        except OSError as exc:
            print(f"error: nie udało się zapisać fixturów DEC-18: {exc}", file=sys.stderr)
            return EXIT_FAILURE
        for path in paths:
            print(f"zapisano fixture DEC-18: {path}")
        return EXIT_OK

    if args.export_signature_vector is not None or args.export_certificate_fixture is not None:
        # Import lokalny: pakiet nie ładuje eth-account przy samym imporcie.
        from pathlib import Path

        from supply_chain_simulator.vector import (
            write_certificate_fixture,
            write_signature_vector,
        )

        if args.export_signature_vector is not None:
            raw, writer, label = args.export_signature_vector, write_signature_vector, "wektor"
        else:
            raw, writer, label = (
                args.export_certificate_fixture,
                write_certificate_fixture,
                "certyfikat",
            )

        target = Path(raw) if raw else None
        try:
            path = writer(target)
        except OSError as exc:
            print(f"error: nie udało się zapisać pliku ({label}): {exc}", file=sys.stderr)
            return EXIT_FAILURE
        print(f"zapisano {label}: {path}")
        return EXIT_OK

    if args.approve_candidate is not None:
        return _approve_mode(args)
    if args.recall_batch is not None:
        return _recall_mode(args)
    if args.supply_chain_scenario is not None:
        return _supply_chain_mode(args)
    if args.scenario is not None:
        return _run_mode(args)
    if args.station_key_out is not None:
        return _station_key_mode(args)
    if args.issue_certificate:
        return _certificate_mode(args)

    # Tryb pracy nie jest jeszcze zaimplementowany: brak argumentów to błąd użycia.
    parser.print_help(sys.stderr)
    print(
        "error: brak trybu pracy - opcje --mode/--scenario/--backend-url "
        "pojawią się w kolejnych zadaniach (T009+).",
        file=sys.stderr,
    )
    return EXIT_USAGE


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
