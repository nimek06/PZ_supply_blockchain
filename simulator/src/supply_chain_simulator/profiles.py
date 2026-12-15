"""Profile pomiarów etapów 0..3 czytane ze schematu (T009).

Profil e-bike v1 jest źródłem prawdy w `shared/schemas/telemetry.schema.json`
(`docs/product-scenario.md`, DEC-02). Ten moduł czyta schemat i buduje z niego
`StageProfile` (etap -> nazwa profilu, pola, zakresy), więc generator nie powtarza
zakresów w kodzie: zmiana schematu automatycznie zmienia dopuszczalne wartości.

Reguły `qaPassed` są semantyczne (JSON Schema ich nie wyraża), dlatego mieszkają
w `telemetry.py`; tutaj zostaje wyłącznie format: klucze wymagane,
`additionalProperties: false` i całkowite zakresy min/max.
"""

from __future__ import annotations

import json
from collections.abc import Mapping
from dataclasses import dataclass
from pathlib import Path
from typing import Any

PROFILE_SCHEMA_FILENAME = "telemetry.schema.json"
#: Nazwa definicji profilu dostawy (etap 4 / checkpoint `IN_TRANSIT`, DEC-18).
DELIVERY_PROFILE_NAME = "profileDeliveryV1"


@dataclass(frozen=True)
class ProfileField:
    """Jedno pole profilu: nazwa i dopuszczalny zakres całkowity (domknięty)."""

    name: str
    minimum: int
    maximum: int


@dataclass(frozen=True)
class StageProfile:
    """Profil jednego etapu: nazwa definicji, wymagane klucze i ich zakresy."""

    stage_id: int
    name: str
    fields: Mapping[str, ProfileField]
    required: tuple[str, ...]


@dataclass(frozen=True)
class DeliveryProfile:
    """Profil dostawy (etap 4 / checkpoint `IN_TRANSIT`, DEC-18): pola różnych typów.

    Pola tekstowe (`location`, `countryCode`, `carrier`, `shipmentRef`), logiczne
    (`sealIntact`, `delivered`) i liczbowe (`lat`, `lng`, opcjonalne) nie mieszczą
    się w `StageProfile` (zakresy całkowite), dlatego mają osobną reprezentację.
    `checkpointType` jest ograniczony do `checkpoint_types`.
    """

    name: str
    required: tuple[str, ...]
    optional: tuple[str, ...]
    checkpoint_types: tuple[str, ...]
    string_fields: tuple[str, ...]
    boolean_fields: tuple[str, ...]
    number_fields: tuple[str, ...]


def default_profile_schema_path() -> Path:
    """Ścieżka `shared/schemas/telemetry.schema.json` w tym repozytorium."""
    return (
        Path(__file__).resolve().parents[3]
        / "shared"
        / "schemas"
        / PROFILE_SCHEMA_FILENAME
    )


def load_profiles(path: Path | None = None) -> dict[int, StageProfile]:
    """Wczytuje schemat i zwraca mapę `stageId -> StageProfile`."""
    source = path if path is not None else default_profile_schema_path()
    schema = json.loads(source.read_text(encoding="utf-8"))
    return profiles_from_schema(schema)


def profiles_from_schema(schema: Mapping[str, Any]) -> dict[int, StageProfile]:
    """Buduje profile produkcyjne (etapy całkowite) z już sparsowanego schematu.

    Nowy schemat DEC-18 mapuje etap `0..3` na `anyOf` (profil produkcji albo
    checkpoint `IN_TRANSIT`), a etap 4 na profil dostawy. `load_profiles` zwraca
    **wyłącznie** profile produkcyjne (`0..3`); profil dostawy obsługuje
    `load_delivery_profile`, żeby nie osłabić istniejącej walidacji całkowitej.
    """
    defs = schema.get("$defs")
    if not isinstance(defs, Mapping):
        raise ValueError("schemat telemetrii nie ma $defs z profilami")
    refs = _stage_measurement_refs(schema)
    profiles: dict[int, StageProfile] = {}
    for stage, names in refs.items():
        for name in names:
            if _is_integer_profile(defs, name):
                profiles[stage] = _build_profile(stage, name, defs)
                break
    if not profiles:
        raise ValueError("schemat nie definiuje profili etapów w allOf")
    return dict(sorted(profiles.items()))


def validate_measurements(profile: StageProfile, measurements: Mapping[str, int]) -> None:
    """Sprawdza format pomiarów względem profilu (klucze, typ, zakres).

    Podnosi `ValueError`; nie ocenia `qaPassed` (to reguła w `telemetry.py`).
    """
    keys = set(measurements)
    required = set(profile.required)
    if keys != required:
        raise ValueError(
            f"etap {profile.stage_id}: klucze pomiarów {sorted(keys)} "
            f"nie odpowiadają wymaganym {sorted(required)}"
        )
    for key in profile.required:
        value = measurements[key]
        field = profile.fields[key]
        if isinstance(value, bool) or not isinstance(value, int):
            raise ValueError(
                f"etap {profile.stage_id}: {key} musi być liczbą całkowitą, jest {value!r}"
            )
        if not field.minimum <= value <= field.maximum:
            raise ValueError(
                f"etap {profile.stage_id}: {key}={value} poza zakresem "
                f"{field.minimum}..{field.maximum}"
            )


def load_delivery_profile(path: Path | None = None) -> DeliveryProfile:
    """Wczytuje schemat i zwraca profil dostawy (`profileDeliveryV1`)."""
    source = path if path is not None else default_profile_schema_path()
    schema = json.loads(source.read_text(encoding="utf-8"))
    return delivery_profile_from_schema(schema)


def delivery_profile_from_schema(schema: Mapping[str, Any]) -> DeliveryProfile:
    """Buduje profil dostawy z już sparsowanego schematu (bez IO)."""
    defs = schema.get("$defs")
    if not isinstance(defs, Mapping):
        raise ValueError("schemat telemetrii nie ma $defs z profilami")
    node = _resolve(defs, {"$ref": f"#/$defs/{DELIVERY_PROFILE_NAME}"})
    if node.get("type") != "object" or node.get("additionalProperties") is not False:
        raise ValueError("profileDeliveryV1 musi być obiektem z additionalProperties=false")
    properties = node.get("properties")
    if not isinstance(properties, Mapping) or not properties:
        raise ValueError("profileDeliveryV1: brak properties")
    required = tuple(node.get("required", ()))
    checkpoint_types: tuple[str, ...] = ()
    string_fields: list[str] = []
    boolean_fields: list[str] = []
    number_fields: list[str] = []
    for key, raw in properties.items():
        spec = _resolve(defs, raw)
        type_ = spec.get("type")
        if type_ == "string":
            enum = spec.get("enum")
            if isinstance(enum, list) and enum:
                checkpoint_types = tuple(str(item) for item in enum)
            else:
                string_fields.append(key)
        elif type_ == "boolean":
            boolean_fields.append(key)
        elif type_ == "number":
            number_fields.append(key)
        else:
            raise ValueError(f"profileDeliveryV1: nieobsługiwany typ pola {key!r}")
    if not checkpoint_types:
        raise ValueError("profileDeliveryV1: brak enum dla checkpointType")
    missing = [key for key in required if key not in properties]
    if missing:
        raise ValueError(f"profileDeliveryV1: wymagane pola bez definicji: {missing}")
    optional = tuple(key for key in properties if key not in required)
    return DeliveryProfile(
        DELIVERY_PROFILE_NAME,
        required,
        optional,
        checkpoint_types,
        tuple(string_fields),
        tuple(boolean_fields),
        tuple(number_fields),
    )


def validate_delivery_measurements(
    profile: DeliveryProfile, measurements: Mapping[str, Any]
) -> None:
    """Sprawdza format pomiarów dostawy (klucze, typy, `checkpointType`).

    Podnosi `ValueError`; nie ocenia `qaPassed` (profil dostawy nie definiuje tej
    reguły - to niezależny podpisany wynik stacji).
    """
    keys = set(measurements)
    required = set(profile.required)
    allowed = required | set(profile.optional)
    if not required <= keys or not keys <= allowed:
        raise ValueError(
            f"profil dostawy: klucze {sorted(keys)} poza wymaganymi "
            f"{sorted(required)} i opcjonalnymi {sorted(profile.optional)}"
        )
    checkpoint = measurements["checkpointType"]
    if checkpoint not in profile.checkpoint_types:
        raise ValueError(f"checkpointType {checkpoint!r} spoza {profile.checkpoint_types}")
    for key in profile.string_fields:
        if key in measurements and not isinstance(measurements[key], str):
            raise ValueError(f"profil dostawy: {key} musi być tekstem")
    for key in profile.boolean_fields:
        if key in measurements and not isinstance(measurements[key], bool):
            raise ValueError(f"profil dostawy: {key} musi być typu bool")
    for key in profile.number_fields:
        if key in measurements:
            value = measurements[key]
            if isinstance(value, bool) or not isinstance(value, (int, float)):
                raise ValueError(f"profil dostawy: {key} musi być liczbą")


def _stage_measurement_refs(schema: Mapping[str, Any]) -> dict[int, list[str]]:
    """Mapuje `stageId -> lista nazw definicji` z sekcji `allOf` (if/then).

    Nowy schemat DEC-18 używa dla etapów `0..3` klauzuli `anyOf` (profil produkcji
    albo checkpoint `IN_TRANSIT`), a dla etapu 4 pojedynczego `$ref` na profil
    dostawy. Zwracamy wszystkie nazwy po kolei - wybór profilu produkcji robi
    `_is_integer_profile`.
    """
    mapping: dict[int, list[str]] = {}
    for entry in schema.get("allOf", ()):
        condition = entry.get("if", {}).get("properties", {})
        stage = condition.get("stageId", {}).get("const")
        spec = entry.get("then", {}).get("properties", {}).get("measurements", {})
        names = _measurement_ref_names(spec)
        if stage is None or not names:
            raise ValueError("sekcja allOf musi mapować stageId na $ref profilu")
        mapping[int(stage)] = names
    if not mapping:
        raise ValueError("schemat nie definiuje profili etapów w allOf")
    return dict(sorted(mapping.items()))


def _measurement_ref_names(spec: Any) -> list[str]:
    """Nazwy definicji z `$ref` albo z listy `anyOf` (rekurencyjnie)."""
    if not isinstance(spec, Mapping):
        return []
    if "$ref" in spec:
        ref = spec["$ref"]
        if not isinstance(ref, str) or not ref.startswith("#/$defs/"):
            raise ValueError(f"nieobsługiwany $ref w profilu: {ref!r}")
        return [ref.rsplit("/", 1)[-1]]
    alternatives = spec.get("anyOf")
    if isinstance(alternatives, list):
        names: list[str] = []
        for alternative in alternatives:
            names.extend(_measurement_ref_names(alternative))
        return names
    return []


def _is_integer_profile(defs: Mapping[str, Any], name: str) -> bool:
    """Czy definicja to profil całkowity (wszystkie pola `type: integer`).

    Profile dostawy (tekst/bool/liczby) i warianty `allOf` (`profileDeliveryV1Transit`)
    zwracają `False`, więc `load_profiles` pomija je i zwraca tylko etapy `0..3`.
    """
    try:
        node = _resolve(defs, {"$ref": f"#/$defs/{name}"})
    except ValueError:
        return False
    properties = node.get("properties")
    if node.get("type") != "object" or not isinstance(properties, Mapping) or not properties:
        return False
    for raw in properties.values():
        try:
            spec = _resolve(defs, raw)
        except ValueError:
            return False
        if spec.get("type") != "integer":
            return False
    return True


def _resolve(defs: Mapping[str, Any], spec: Any) -> Mapping[str, Any]:
    """Rozwija lokalny `$ref` (`#/$defs/...`); inne referencje odrzuca."""
    seen: set[str] = set()
    while isinstance(spec, Mapping) and "$ref" in spec:
        ref = spec["$ref"]
        if not isinstance(ref, str) or not ref.startswith("#/$defs/"):
            raise ValueError(f"nieobsługiwany $ref w profilu: {ref!r}")
        name = ref.rsplit("/", 1)[-1]
        if name in seen:
            raise ValueError(f"cykliczny $ref w profilu: {name}")
        seen.add(name)
        try:
            spec = defs[name]
        except KeyError as exc:
            raise ValueError(f"brak definicji $defs/{name}") from exc
    if not isinstance(spec, Mapping):
        raise ValueError("definicja profilu nie jest obiektem")
    return spec


def _build_profile(stage_id: int, name: str, defs: Mapping[str, Any]) -> StageProfile:
    node = _resolve(defs, {"$ref": f"#/$defs/{name}"})
    if node.get("additionalProperties") is not False:
        raise ValueError(f"profil {name}: measurements musi mieć additionalProperties=false")
    properties = node.get("properties")
    if not isinstance(properties, Mapping) or not properties:
        raise ValueError(f"profil {name}: brak properties")
    required = tuple(node.get("required", ()))
    fields: dict[str, ProfileField] = {}
    for key, raw in properties.items():
        spec = _resolve(defs, raw)
        if spec.get("type") != "integer":
            raise ValueError(f"profil {name}: pole {key} musi być integer")
        minimum, maximum = spec.get("minimum"), spec.get("maximum")
        if not isinstance(minimum, int) or not isinstance(maximum, int):
            raise ValueError(f"profil {name}: pole {key} musi mieć minimum i maximum")
        fields[key] = ProfileField(key, minimum, maximum)
    missing = [key for key in required if key not in fields]
    if missing:
        raise ValueError(f"profil {name}: wymagane pola bez definicji: {missing}")
    return StageProfile(stage_id, name, fields, required)
