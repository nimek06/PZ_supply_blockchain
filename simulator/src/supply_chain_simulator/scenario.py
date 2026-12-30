"""Scenariusze YAML symulatora (T020, tydzień 2).

Scenariusz opisuje przebieg jednej partii: kolejne etapy, tryb (zgodny albo
wynik negatywny) i oczekiwany wynik każdego kroku. Pliki są danymi - bez kluczy,
bez adresów stacji i bez wykonywalnego kodu (`scenarios/README.md`). Adres
backendu, RPC, klucz stacji i certyfikat pochodzą z konfiguracji/CLI.

Reguły: `stageId` bez przeskakiwania i bez powtórzeń (kolejne od `startStage`),
`batchNumber` w formacie `B-RRRR-NNNN`, seed nieujemny. `qaPassed=false` zgodny
z profilem to oczekiwany `outcome=REJECTED` (202), nie błąd scenariusza.

`startStage` (domyślnie `0`) pozwala opisać pojedynczy, samodzielny krok dla partii
utworzonej wcześniej: `0` to pełny przebieg od nowej partii, `> 0` to np. zgłoszenie
etapu 1 partii z potwierdzonym etapem 0 (numer partii podaje `--batch-number`).

`action` (tydzień 6) rozróżnia zgłoszenie nowego raportu (`submit`) i ponowne
zgłoszenie tego samego etapu po `FAILED`/`REJECTED` według reguły zastępowania
(`resume`). `approve` (lista podejść operatora QA) opisuje zatwierdzenie kandydata
`WAITING_FOR_QA` po przyjęciu etapu kontroli - scenariusz może wskazać dwóch
operatorów (`primary`/`secondary`), żeby sprawdzić konflikt. Klucze operatora QA
pochodzą z CLI (`--qa-key`/`--qa-key-alt`), nie z pliku scenariusza.
"""

from __future__ import annotations

from pathlib import Path
from typing import Annotated, Any, Literal

import yaml
from pydantic import (
    Field,
    StringConstraints,
    ValidationError,
    field_validator,
    model_validator,
)

from supply_chain_simulator.canonical import keccak256_text
from supply_chain_simulator.models import Hex32, SafeInt, StageId, StrictModel

BATCH_NUMBER_PATTERN = r"^B-\d{4}-\d{4}$"
BatchNumber = Annotated[str, StringConstraints(pattern=BATCH_NUMBER_PATTERN)]
NonEmptyText = Annotated[str, StringConstraints(min_length=1)]


class ScenarioError(ValueError):
    """Scenariusz nie nadaje się do uruchomienia (fail-closed)."""


class StepExpectation(StrictModel):
    """Oczekiwany wynik jednego kroku: status HTTP, wynik polecenia i etap.

    - `outcome` pomijamy tam, gdzie polecenie nie osiąga `CONFIRMED` (brak workera).
    - `nextStage` włącza tryb E2E: runner czeka (z limitem czasu), aż publiczna
      projekcja partii pokaże ten `nextStage` (np. 1 po ukończeniu etapu 0).
    - `errorCode` opisuje oczekiwany kod błędu dla kroku negatywnego
      (np. `STAGE_ALREADY_COMPLETED`, `PROFILE_VIOLATION`); taki krok nie kończy
      się sukcesem i nie czeka na potwierdzenie.
    """

    httpStatus: Annotated[int, Field(ge=100, le=599)] = 202
    outcome: Literal["ACCEPTED", "REJECTED"] | None = None
    nextStage: Annotated[int, Field(ge=0, le=4)] | None = None
    #: Dla ostatniego etapu: czekaj, aż publiczna projekcja pokaże `completed=true`
    #: (API zwraca wtedy `nextStage=null`, więc nie da się czekać na `nextStage` 4).
    completed: bool | None = None
    errorCode: str | None = None


class ApproveExpectation(StrictModel):
    """Oczekiwany wynik jednego podejścia approval: status HTTP i kod błędu.

    Domyślnie `200` (approval zapisane). Wartość inna niż `200` opisuje krok
    negatywny: `403` (brak roli QA, zły podpis albo adres operatora równy
    stacji), `409` (konflikt `APPROVAL_CONFLICT`) albo `410` (wygasły kandydat).
    """

    httpStatus: Annotated[int, Field(ge=100, le=599)] = 200
    errorCode: str | None = None


class ApproveAttempt(StrictModel):
    """Jedno podejście operatora do zatwierdzenia kandydata QA.

    `operator` wskazuje klucz operatora QA z CLI (`--qa-key` = `primary`,
    `--qa-key-alt` = `secondary`) - dzięki temu scenariusz opisuje dwóch różnych
    operatorów (konflikt). Kolejność podejść jest zachowana.
    """

    operator: Literal["primary", "secondary"] = "primary"
    expect: ApproveExpectation = Field(default_factory=ApproveExpectation)


class ScenarioStep(StrictModel):
    """Jeden krok scenariusza.

    `action` rozróżnia zgłoszenie raportu (`submit`, domyślnie), ponowne
    zgłoszenie tego samego etapu po `FAILED`/`REJECTED` według reguły
    zastępowania (`resume`) oraz krok negatywny opisany przez `expect`.
    `approve` (lista podejść) dokłada zatwierdzenie operatora zmiany po
    przyjęciu zgłoszenia etapu - bramka QA dla etapu kontroli.
    """

    stageId: StageId
    forceQaFail: bool = False
    action: Literal["submit", "resume"] = "submit"
    approve: Annotated[list[ApproveAttempt], Field(min_length=1)] | None = None
    expect: StepExpectation


class StationReference(StrictModel):
    """Stacja scenariusza: referencja; `stationId = keccak256(reference)`."""

    reference: NonEmptyText


class Scenario(StrictModel):
    """Cały scenariusz jednej partii."""

    scenarioVersion: Literal[1]
    name: NonEmptyText
    description: str | None = None
    batchNumber: BatchNumber
    station: StationReference
    seed: SafeInt
    #: Etap, od którego zaczynają się kroki dodatnie. `0` (domyślnie) opisuje
    #: pełny przebieg od nowej partii; wartość `> 0` opisuje pojedynczy,
    #: samodzielny krok dla partii utworzonej wcześniej (np. numer z GUI) -
    #: runner wtedy sprawdza, że stan partii pozwala na ten etap.
    startStage: StageId = 0
    steps: Annotated[list[ScenarioStep], Field(min_length=1)]

    @model_validator(mode="after")
    def _stages_are_sequential(self) -> Scenario:
        """Kroki `submit` (oczekujące `202`) muszą iść kolejno od `startStage`.

        Pełny scenariusz (`startStage=0`) zachowuje wymóg startu od etapu 0, więc
        nie osłabiamy walidacji przebiegu partii. Krok `resume` (ponowne
        zgłoszenie tego samego etapu po `FAILED`/`REJECTED`) oraz kroki negatywne
        (`expect.httpStatus != 202`) nie przesuwają licznika - właśnie po to
        istnieją: `resume` powtarza etap, a krok negatywny sprawdza np. powtórne
        zgłoszenie już ukończonego etapu (`409 STAGE_ALREADY_COMPLETED`).
        """
        expected = self.startStage
        for step in self.steps:
            if step.action != "submit":
                continue
            if step.expect.httpStatus != 202:
                continue
            if step.stageId != expected:
                raise ValueError(
                    f"etapy dodatnie muszą być kolejne od {self.startStage}; "
                    f"oczekiwano {expected}, jest {step.stageId}"
                )
            expected += 1
        return self

    @model_validator(mode="after")
    def _approve_only_on_accepted_step(self) -> Scenario:
        """`approve` ma sens tylko po przyjętym zgłoszeniu etapu (`httpStatus 202`).

        Zatwierdzić można wyłącznie kandydata `WAITING_FOR_QA`, a ten powstaje
        dopiero po przyjęciu raportu stacji; na kroku negatywnym nie ma czego
        zatwierdzać.
        """
        for step in self.steps:
            if step.approve is not None and step.expect.httpStatus != 202:
                raise ValueError(
                    f"etap {step.stageId}: approve jest dozwolone tylko na kroku "
                    "przyjętym (httpStatus 202)"
                )
        return self

    def batch_id(self) -> str:
        """`batchId = keccak256(utf8(batchNumber))` (V2-11, DEC-12)."""
        return keccak256_text(self.batchNumber)


def override_batch_number(scenario: Scenario, batch_number: str) -> Scenario:
    """Zwraca scenariusz z innym numerem partii (numer nadany przez backend).

    Backend nadaje numery `B-RRRR-NNNN` sekwencyjnie, więc stały numer w pliku nie
    wystarcza dla kolejnych partii. Numer nadpisujemy przez ponowną walidację
    modelem, żeby literówka nie przeszła po cichu.
    """
    if not isinstance(batch_number, str) or batch_number == scenario.batchNumber:
        return scenario
    data = scenario.model_dump()
    data["batchNumber"] = batch_number
    try:
        return Scenario(**data)
    except ValidationError as exc:
        raise ScenarioError(
            f"numer partii {batch_number!r} niezgodny z B-RRRR-NNNN: {exc}"
        ) from exc


def default_scenarios_directory() -> Path:
    """Katalog `simulator/scenarios/` w tym repozytorium."""
    return Path(__file__).resolve().parents[2] / "scenarios"


def load_scenario(path: Path | str) -> Scenario:
    """Wczytuje i waliduje scenariusz z pliku YAML."""
    source = Path(path)
    if not source.is_file():
        raise ScenarioError(f"brak pliku scenariusza: {source}")
    try:
        data = yaml.safe_load(source.read_text(encoding="utf-8"))
    except yaml.YAMLError as exc:
        raise ScenarioError(f"niepoprawny YAML w {source}: {exc}") from exc
    if not isinstance(data, dict):
        raise ScenarioError("scenariusz musi być mapowaniem YAML")
    try:
        return Scenario(**data)
    except ValidationError as exc:
        raise ScenarioError(f"scenariusz {source} niezgodny z modelem: {exc}") from exc


# --- Scenariusz pełnego łańcucha (DEC-18, tydzień 8) ---------------------------
#
# `Scenario` opisuje jedną partię (etapy 0..4). Pełna prezentacja od śrubki do
# sklepu to drzewo wielu partii, dlatego dokładamy osobny, nadrzędny model:
# `SupplyChainScenario` z listą partii, symbolicznymi referencjami komponentów i
# krokami produkcji/dostawy. Format pozostaje danymi (YAML walidowany Pydantic),
# a stary `Scenario`/`Runner` zostaje bez zmian.

#: Typy przystanków z profilu `profileDeliveryV1` (zgodne z `telemetry.CHECKPOINT_TYPES`).
CheckpointType = Literal[
    "FACTORY_DISPATCH",
    "INTER_FACTORY_TRANSFER",
    "PORT_ARRIVAL",
    "CUSTOMS_CLEARED",
    "WAREHOUSE_ARRIVAL",
    "SHOP_DELIVERY",
]


class CheckpointSpec(StrictModel):
    """Przystanek transportu (profil `profileDeliveryV1`, DEC-18).

    `delivered=false` to checkpoint `IN_TRANSIT` (partia pozostaje otwarta);
    `delivered=true` kończy partię na etapie 4 (`StageCompleted`, `completed=true`).
    `lat`/`lng` są opcjonalne (tylko przystanki z współrzędnymi trafiają na mapę).
    """

    checkpointType: CheckpointType
    location: NonEmptyText
    countryCode: Annotated[str, StringConstraints(pattern=r"^[A-Z]{2}$")]
    carrier: NonEmptyText
    shipmentRef: NonEmptyText
    delivered: bool
    sealIntact: bool = True
    lat: float | None = None
    lng: float | None = None

    @field_validator("lat", "lng", mode="before")
    @classmethod
    def _coerce_coordinate(cls, value: object) -> object:
        """Przyjmij też liczby całkowite (np. `4` zamiast `4.0`) i odrzuć bool."""
        if isinstance(value, bool):
            raise ValueError("współrzędna nie może być wartością logiczną")
        if isinstance(value, int):
            return float(value)
        return value

    @model_validator(mode="after")
    def _coordinates_together(self) -> CheckpointSpec:
        if (self.lat is None) != (self.lng is None):
            raise ValueError("lat i lng podaj razem albo wcale")
        if self.lat is not None and not -90.0 <= self.lat <= 90.0:
            raise ValueError("lat poza zakresem -90..90")
        if self.lng is not None and not -180.0 <= self.lng <= 180.0:
            raise ValueError("lng poza zakresem -180..180")
        return self


class SupplyChainStep(StrictModel):
    """Krok partii w scenariuszu łańcucha: etap produkcji albo checkpoint transportu.

    - `checkpoint is None` - ukończenie etapu produkcji (`stageId` 0..3) podpisem
      `StageCompletion`; etap 2 (kontrola) może mieć `approve` (bramka QA).
    - `checkpoint` ustawiony - raport `DeliveryReport`: `stageId=4` to przystanek
      trasy dostawy, `stageId` 0..3 to transfer międzyfabryczny (`delivered` musi
      być `false`, a `stageId` wskazuje najbliższy etap).
    """

    stageId: StageId
    checkpoint: CheckpointSpec | None = None
    forceQaFail: bool = False
    approve: Annotated[list[ApproveAttempt], Field(min_length=1)] | None = None

    @model_validator(mode="after")
    def _validate_step(self) -> SupplyChainStep:
        if self.checkpoint is not None:
            if self.approve is not None:
                raise ValueError("krok checkpointu nie używa approve")
            if self.forceQaFail:
                raise ValueError("krok checkpointu nie używa forceQaFail")
            if self.checkpoint.delivered and self.stageId != 4:
                raise ValueError(
                    "transfer międzyfabryczny (etap 0..3) wymaga delivered=false"
                )
            return self
        if self.stageId > 3:
            raise ValueError("etap produkcji to 0..3; etap 4 wymaga checkpointu")
        if self.approve is not None and self.stageId != 2:
            raise ValueError("approve jest dozwolone tylko na etapie kontroli (2)")
        return self


class RecallSpec(StrictModel):
    """Akcja serwisowa (Instant Recall) ogłaszana po krokach partii (DEC-18).

    Uzasadnienie adresujemy hashem (`reasonHash`) i dokumentem w IPFS (`reasonCid`),
    tak jak `POST /api/v1/batches/{batchId}/recall`.
    """

    reasonHash: Hex32
    reasonCid: NonEmptyText


class SupplyChainBatch(StrictModel):
    """Jedna partia drzewa: metadane, komponenty i kroki produkcji/dostawy.

    `key` to symboliczna referencja w obrębie scenariusza (np. `SCREWS`); inne
    partie wskazują ją w `components`/`link`. `components` to komponenty początkowe
    (przekazane w `POST /batches`), `link` - dopięte przyrostowo
    (`POST .../components`). Numer partii `B-RRRR-NNNN` nadaje backend przy
    tworzeniu; runner wiąże go z `key` po odpowiedzi.
    """

    key: Annotated[str, StringConstraints(pattern=r"^[A-Z][A-Z0-9_-]{0,31}$")]
    productType: Annotated[str, StringConstraints(pattern=r"^[A-Z0-9_-]{2,32}$")]
    components: list[str] = Field(default_factory=list)
    link: list[str] = Field(default_factory=list)
    dppMetadata: dict[str, Any] | None = None
    steps: Annotated[list[SupplyChainStep], Field(min_length=1)]
    recall: RecallSpec | None = None

    @model_validator(mode="after")
    def _no_self_reference(self) -> SupplyChainBatch:
        if self.key in (*self.components, *self.link):
            raise ValueError(f"partia {self.key} nie może być swoim komponentem")
        return self


class SupplyChainScenario(StrictModel):
    """Scenariusz pełnego łańcucha: drzewo partii od części do produktu końcowego.

    Partie muszą być zdefiniowane w kolejności topologicznej (komponent przed
    produktem nadrzędnym); referencje `components`/`link` wskazują wcześniejsze
    `key`. Numer partii nadaje backend, więc scenariusz nie zawiera numerów.
    """

    scenarioVersion: Literal[1]
    name: NonEmptyText
    description: str | None = None
    station: StationReference
    seed: SafeInt
    batches: Annotated[list[SupplyChainBatch], Field(min_length=1)]

    @model_validator(mode="after")
    def _validate_tree(self) -> SupplyChainScenario:
        keys = [batch.key for batch in self.batches]
        if len(set(keys)) != len(keys):
            raise ValueError("klucze partii muszą być unikalne")
        known: set[str] = set()
        for batch in self.batches:
            for ref in (*batch.components, *batch.link):
                if ref not in known:
                    raise ValueError(
                        f"partia {batch.key}: nieznany albo późniejszy komponent "
                        f"{ref!r} (komponenty definiuj wcześniej)"
                    )
            known.add(batch.key)
        return self

    def batch_by_key(self, key: str) -> SupplyChainBatch:
        """Zwraca partię o danym `key` (błąd, gdy brak)."""
        for batch in self.batches:
            if batch.key == key:
                return batch
        raise ScenarioError(f"brak partii o kluczu {key!r} w scenariuszu")


def load_supply_chain_scenario(path: Path | str) -> SupplyChainScenario:
    """Wczytuje i waliduje scenariusz łańcucha (DEC-18) z pliku YAML."""
    source = Path(path)
    if not source.is_file():
        raise ScenarioError(f"brak pliku scenariusza łańcucha: {source}")
    try:
        data = yaml.safe_load(source.read_text(encoding="utf-8"))
    except yaml.YAMLError as exc:
        raise ScenarioError(f"niepoprawny YAML w {source}: {exc}") from exc
    if not isinstance(data, dict):
        raise ScenarioError("scenariusz łańcucha musi być mapowaniem YAML")
    try:
        return SupplyChainScenario(**data)
    except ValidationError as exc:
        raise ScenarioError(f"scenariusz {source} niezgodny z modelem: {exc}") from exc

