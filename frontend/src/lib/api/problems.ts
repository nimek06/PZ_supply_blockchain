import type { Tone } from '../../components/ui/tone'
import type { ApiError } from './client'

// Kody błędów z backendu (Problem Details `code` i `failureCode` polecenia) zamienione na tekst dla człowieka.
// Nowy kod = nowy wpis tutaj. Nieznany kod nie znika: UI pokazuje go dosłownie.

export interface CodeMessage {
  title: string
  hint?: string
  tone: Tone
}

const PROBLEMS: Record<string, CodeMessage> = {
  STAGE_ALREADY_PENDING: {
    title: 'Ten etap ma już zgłoszenie w toku',
    hint: 'Nowy raport tego etapu można wysłać dopiero po rozstrzygnięciu poprzedniego albo po minięciu jego terminu.',
    tone: 'warning',
  },
  STAGE_ALREADY_COMPLETED: { title: 'Etap jest już ukończony', tone: 'neutral' },
  UNEXPECTED_STAGE: { title: 'Partia czeka na inny etap', tone: 'warning' },
  APPROVAL_CONFLICT: {
    title: 'Ten raport zatwierdził już inny operator',
    hint: 'Drugi podpis nie jest potrzebny.',
    tone: 'warning',
  },
  NOT_WAITING_FOR_QA: {
    title: 'Raport nie czeka już na kontrolę',
    hint: 'Polecenie zmieniło stan, odśwież listę.',
    tone: 'warning',
  },
  CANDIDATE_EXPIRED: {
    title: 'Termin zatwierdzenia minął',
    hint: 'Stacja musi zgłosić nowy raport.',
    tone: 'danger',
  },
  SAME_STATION_AND_OPERATOR: {
    title: 'To konto podpisało raport jako stacja',
    hint: 'Zatwierdzić musi inny klucz niż klucz stacji.',
    tone: 'danger',
  },
  ROLE_MISSING: { title: 'Konto nie ma roli operatora QA w kontrakcie', tone: 'danger' },
  SIGNER_MISMATCH: { title: 'Podpis złożono innym kontem niż zalogowane', tone: 'danger' },
  INVALID_SIGNATURE: { title: 'Backend nie przyjął podpisu', tone: 'danger' },
  DEADLINE_EXPIRED: { title: 'Termin podpisu minął', tone: 'danger' },
  DEADLINE_TOO_FAR: { title: 'Termin podpisu jest zbyt odległy', tone: 'danger' },
  RATE_LIMITED: { title: 'Za dużo zapytań', hint: 'Odczekaj chwilę.', tone: 'warning' },
  DEPENDENCY_UNAVAILABLE: {
    title: 'Serwer chwilowo niedostępny',
    hint: 'Backend nie może połączyć się z węzłem blockchain, IPFS albo bazą. Nic nie zostało zapisane ani potwierdzone, spróbuj za chwilę.',
    tone: 'danger',
  },
}

// failureCode polecenia (CommandStatus). Zgodne z kodami workera w backendzie.
const FAILURES: Record<string, CodeMessage> = {
  DEADLINE_EXPIRED: {
    title: 'Termin podpisu stacji minął przed wysłaniem',
    hint: 'Etap można zgłosić ponownie nowym raportem po czasie podanym niżej.',
    tone: 'danger',
  },
  RECEIPT_REVERTED: { title: 'Kontrakt odrzucił transakcję', hint: 'Stan partii się nie zmienił.', tone: 'danger' },
  GAS_ESTIMATION_REVERTED: {
    title: 'Kontrakt odrzuciłby transakcję',
    hint: 'Nic nie wysłano. Sprawdź rolę stacji, kolejność etapu i termin.',
    tone: 'danger',
  },
  GAS_ESTIMATION_UNAVAILABLE: { title: 'Węzeł blockchain nie odpowiadał', tone: 'danger' },
  SEND_REJECTED: { title: 'Węzeł odrzucił transakcję', tone: 'danger' },
  SEND_UNCERTAIN: {
    title: 'Nie wiadomo, czy transakcja dotarła',
    hint: 'To nie jest porażka. Backend uzgadnia wynik z łańcuchem.',
    tone: 'warning',
  },
  RETRY_LIMIT_EXCEEDED: { title: 'Wyczerpano ponowienia', tone: 'danger' },
  RELAYER_FAILED: { title: 'Błąd wysyłki transakcji', tone: 'danger' },
  TX_HASH_MISMATCH: { title: 'Hash transakcji nie zgadza się z zapisem', tone: 'danger' },
  STATION_NOT_ACTIVE: { title: 'Stacja nie jest aktywna w rejestrze', tone: 'danger' },
  REGISTRY_MISMATCH: { title: 'Certyfikat stacji nie zgadza się z rejestrem w łańcuchu', tone: 'danger' },
  CERTIFICATE_INVALID: { title: 'Certyfikat stacji jest nieważny', tone: 'danger' },
  SIGNER_MISMATCH: { title: 'Raport podpisał inny klucz niż stacja', tone: 'danger' },
  STAGE_NOT_ALLOWED: { title: 'Stacja nie ma uprawnień do tego etapu', tone: 'danger' },
  UNEXPECTED_STAGE: { title: 'Partia była na innym etapie', tone: 'danger' },
  BATCH_ALREADY_EXISTS: { title: 'Partia o tym numerze już istnieje', tone: 'danger' },
  BATCH_ALREADY_COMPLETED: { title: 'Partia była już ukończona', tone: 'danger' },
  BATCH_NOT_FOUND: { title: 'Partia nie istnieje w łańcuchu', tone: 'danger' },
}

// Rodziny kodów z prefiksem, np. REPORT_STORAGE_TIMEOUT.
const FAILURE_PREFIXES: [string, CodeMessage][] = [
  ['REPORT_STORAGE_', { title: 'Nie udało się zapisać raportu w IPFS', tone: 'danger' }],
]

function fallback(code: string): CodeMessage {
  return { title: `Kod błędu ${code}`, tone: 'danger' }
}

export function describeProblemCode(code: string | null | undefined): CodeMessage | null {
  return code ? (PROBLEMS[code] ?? null) : null
}

export function describeFailureCode(code: string): CodeMessage {
  return FAILURES[code] ?? FAILURE_PREFIXES.find(([prefix]) => code.startsWith(prefix))?.[1] ?? fallback(code)
}

/** Sekundy Unix z Problem Details, jeśli backend podał, od kiedy wolno ponowić. */
export function retryAllowedAfterOf(error: ApiError): number | null {
  const value = error.problem?.retryAllowedAfter
  return typeof value === 'number' ? value : null
}
