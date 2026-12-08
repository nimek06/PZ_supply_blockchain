import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { Hex } from 'viem'
import { ApiError, toApiError } from '../../lib/api/client'
import { describeProblemCode } from '../../lib/api/problems'
import { submitQaApproval } from '../../lib/api/qaApi'
import type { CommandStatus, QaApprovalRequest, QaCandidate } from '../../lib/api/types'
import { isUserRejection } from '../../lib/blockchain/walletErrors'
import type { Tone } from '../../components/ui/tone'
import { approvalDeadlineOf } from './approvalRules'
import { recoverApprovalSigner, type ApprovalWallet, type StageApprovalMessage } from './approvalWallet'
import { qaKeys } from './qaQueries'

// Zatwierdzenie kontroli w dwóch krokach: podpis StageApproval w portfelu, potem POST do backendu.
// Podpis zostaje w pamięci, więc po błędzie sieci wysyłamy te same bajty zamiast prosić o nowy podpis.

export class SignedByOtherAccountError extends Error {
  constructor() {
    super('Portfel podpisał innym kontem niż wybrane')
    this.name = 'SignedByOtherAccountError'
  }
}

interface SignedApproval {
  commandId: string
  body: QaApprovalRequest
}

export type ApprovalPhase = 'idle' | 'signing' | 'submitting' | 'submitted' | 'error'

export interface ApprovalErrorView {
  title: string
  hint?: string
  tone: Tone
  /** Można wysłać ten sam podpis jeszcze raz (brak sieci, 5xx). */
  canResend: boolean
}

export function approvalMessageOf(candidate: QaCandidate): StageApprovalMessage {
  return {
    batchId: candidate.batchId as Hex,
    stageId: candidate.stageId,
    reportHash: candidate.reportHash as Hex,
    deadline: BigInt(approvalDeadlineOf(candidate)),
  }
}

export function describeApprovalError(error: unknown): ApprovalErrorView {
  if (isUserRejection(error)) return { title: 'Podpis odrzucony w portfelu', hint: 'Nic nie wysłano.', tone: 'warning', canResend: false }
  if (error instanceof SignedByOtherAccountError) {
    return { title: error.message, hint: 'Wybierz w portfelu zalogowane konto i podpisz ponownie.', tone: 'danger', canResend: false }
  }
  if (error instanceof ApiError) {
    const transient = error.isNetworkError || (error.status !== null && error.status >= 500)
    const known = describeProblemCode(error.code)
    if (known) return { ...known, canResend: transient }
    if (transient) return { title: 'Nie udało się wysłać zatwierdzenia', hint: 'Podpis jest zachowany, możesz wysłać go ponownie.', tone: 'danger', canResend: true }
    return { title: 'Backend odrzucił zatwierdzenie', hint: error.message, tone: 'danger', canResend: false }
  }
  return { title: 'Nie udało się podpisać', hint: error instanceof Error ? error.message : String(error), tone: 'danger', canResend: false }
}

export function useStageApproval(wallet: ApprovalWallet) {
  const queryClient = useQueryClient()
  const [signed, setSigned] = useState<SignedApproval | null>(null)

  const submit = useMutation({
    mutationFn: (approval: SignedApproval): Promise<CommandStatus> =>
      submitQaApproval(approval.commandId, approval.body).catch((error: unknown) => Promise.reject(toApiError(error))),
    onSettled: () => queryClient.invalidateQueries({ queryKey: qaKeys.all }),
  })

  const sign = useMutation({
    mutationFn: async (candidate: QaCandidate): Promise<SignedApproval> => {
      const message = approvalMessageOf(candidate)
      const signature = await wallet.signApproval(message)
      const signer = await recoverApprovalSigner(message, signature)
      if (!wallet.address || signer.toLowerCase() !== wallet.address.toLowerCase()) throw new SignedByOtherAccountError()
      return { commandId: candidate.commandId, body: { approvalDeadline: approvalDeadlineOf(candidate), signature } }
    },
    onSuccess: (approval) => {
      setSigned(approval)
      submit.mutate(approval)
    },
  })

  const phase: ApprovalPhase = sign.isPending
    ? 'signing'
    : submit.isPending
      ? 'submitting'
      : submit.isSuccess
        ? 'submitted'
        : sign.isError || submit.isError
          ? 'error'
          : 'idle'

  return {
    phase,
    result: submit.data ?? null,
    error: sign.error ?? submit.error ?? null,
    approve: (candidate: QaCandidate) => {
      submit.reset()
      sign.mutate(candidate)
    },
    resend: () => {
      if (signed) submit.mutate(signed)
    },
  }
}
