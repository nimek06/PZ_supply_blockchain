import type { SessionState } from '../../app/sessionState'
import type { QaCandidate } from '../../lib/api/types'
import { reportHash } from '../../lib/blockchain/reportHash'
import { DOMAIN_NAME, DOMAIN_VERSION } from '../../lib/blockchain/typedData'
import type { DataSource } from '../batches/dataSource'

// Warunki, które UI sprawdza przed poproszeniem portfela o podpis StageApproval.
// Backend i kontrakt sprawdzają to samo jeszcze raz; tu chodzi o jasny komunikat zamiast odrzucenia po fakcie.
// Nowy warunek = nowa funkcja w RULES.

export type BlockerCode =
  | 'DEMO'
  | 'NOT_SIGNED_IN'
  | 'NOT_QA'
  | 'WALLET_DISCONNECTED'
  | 'WALLET_ACCOUNT_MISMATCH'
  | 'WRONG_CHAIN'
  | 'DOMAIN_MISMATCH'
  | 'SAME_AS_STATION'
  | 'HASH_MISMATCH'
  | 'EXPIRED'
  | 'APPROVED_BY_OTHER'

export interface Blocker {
  code: BlockerCode
  message: string
}

export interface ApprovalContext {
  source: DataSource
  session: SessionState
  wallet: { address?: string; chainId?: number }
  candidate: QaCandidate
  /** Hash policzony w przeglądarce z raportu kandydata (JCS + Keccak), `null` gdy się nie dało. */
  localReportHash: string | null
  now: number
  deployment: { chainId: number; contractAddress: string }
}

type Rule = (ctx: ApprovalContext) => Blocker | null

const eq = (a: string | undefined, b: string | undefined) => !!a && !!b && a.toLowerCase() === b.toLowerCase()

function sessionAddress(ctx: ApprovalContext): string | undefined {
  return ctx.session.status === 'signed-in' ? ctx.session.context.address : undefined
}

/** Termin podpisu operatora. Backend proponuje go zgodnie z DEC-11 (domyślnie jak termin stacji). */
export function approvalDeadlineOf(candidate: Pick<QaCandidate, 'approvalDeadlineSuggested'>): number {
  return candidate.approvalDeadlineSuggested
}

/** Hash raportu policzony w przeglądarce. Operator podpisuje tylko raport, który sam sprawdził. */
export function localHashOf(candidate: Pick<QaCandidate, 'report'>): string | null {
  try {
    return reportHash(candidate.report)
  } catch {
    return null
  }
}

const RULES: readonly Rule[] = [
  (ctx) => (ctx.source === 'demo' ? { code: 'DEMO', message: 'To dane demo, podpis jest wyłączony.' } : null),
  (ctx) => (ctx.session.status !== 'signed-in' ? { code: 'NOT_SIGNED_IN', message: 'Zaloguj się portfelem.' } : null),
  (ctx) =>
    ctx.session.status === 'signed-in' && !ctx.session.context.roles.includes('QA_INSPECTOR_ROLE')
      ? { code: 'NOT_QA', message: 'To konto nie ma roli operatora QA.' }
      : null,
  (ctx) => (!ctx.wallet.address ? { code: 'WALLET_DISCONNECTED', message: 'Portfel jest rozłączony.' } : null),
  (ctx) =>
    ctx.wallet.address && sessionAddress(ctx) && !eq(ctx.wallet.address, sessionAddress(ctx))
      ? { code: 'WALLET_ACCOUNT_MISMATCH', message: 'W portfelu wybrano inne konto niż zalogowane.' }
      : null,
  (ctx) =>
    ctx.wallet.address && ctx.wallet.chainId !== ctx.deployment.chainId
      ? { code: 'WRONG_CHAIN', message: `Przełącz portfel na sieć ${ctx.deployment.chainId}.` }
      : null,
  ({ candidate: { domain }, deployment }) =>
    domain.name !== DOMAIN_NAME ||
    domain.version !== DOMAIN_VERSION ||
    domain.chainId !== deployment.chainId ||
    !eq(domain.verifyingContract, deployment.contractAddress)
      ? { code: 'DOMAIN_MISMATCH', message: 'Backend podaje inną sieć albo kontrakt niż ta aplikacja.' }
      : null,
  (ctx) =>
    eq(sessionAddress(ctx), ctx.candidate.station)
      ? { code: 'SAME_AS_STATION', message: 'To konto podpisało raport jako stacja. Zatwierdzić musi inny klucz.' }
      : null,
  (ctx) =>
    !eq(ctx.localReportHash ?? undefined, ctx.candidate.reportHash)
      ? { code: 'HASH_MISMATCH', message: 'Raport nie zgadza się z hashem do podpisu. Nie zatwierdzaj go.' }
      : null,
  (ctx) =>
    ctx.now >= approvalDeadlineOf(ctx.candidate)
      ? { code: 'EXPIRED', message: 'Termin zatwierdzenia minął.' }
      : null,
  (ctx) =>
    ctx.candidate.approvalState === 'APPROVED_BY_OTHER'
      ? { code: 'APPROVED_BY_OTHER', message: 'Ten raport zatwierdził już inny operator.' }
      : null,
]

export function approvalBlockers(ctx: ApprovalContext): Blocker[] {
  return RULES.map((rule) => rule(ctx)).filter((blocker): blocker is Blocker => blocker !== null)
}
