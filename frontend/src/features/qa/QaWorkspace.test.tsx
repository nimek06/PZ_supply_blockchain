import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { hashTypedData, recoverTypedDataAddress, type Hex } from 'viem'
import { privateKeyToAccount } from 'viem/accounts'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ANVIL_QA_KEY, ANVIL_STATION_KEY, COMMAND_ID, QA_ADDRESS, qaSession, VECTOR, vectorCandidate } from '../../../tests/qaFixtures'
import { renderWithProviders } from '../../../tests/render'
import type { SessionState } from '../../app/sessionState'
import { getBatchByNumber } from '../../lib/api/batchesApi'
import { ApiError } from '../../lib/api/client'
import { listQaCandidates, getQaCandidate, submitQaApproval } from '../../lib/api/qaApi'
import type { CommandStatus, QaCandidate } from '../../lib/api/types'
import { nowSeconds } from '../../lib/time'
import { approvalTypedData, type ApprovalWallet, type StageApprovalMessage } from './approvalWallet'
import { QaWorkspace } from './QaWorkspace'

vi.mock('../../lib/api/qaApi')
vi.mock('../../lib/api/batchesApi')

const qaAccount = privateKeyToAccount(ANVIL_QA_KEY)
const stationAccount = privateKeyToAccount(ANVIL_STATION_KEY)

/** Portfel podstawiony: podpisuje naprawdę kluczem Anvil, ale bez przeglądarki i MetaMaska. */
function fakeWallet(overrides: Partial<ApprovalWallet> = {}): ApprovalWallet {
  return {
    address: qaAccount.address,
    chainId: 31337,
    signApproval: vi.fn((message: StageApprovalMessage) => qaAccount.signTypedData(approvalTypedData(message))),
    ...overrides,
  }
}

const signedIn: SessionState = { status: 'signed-in', context: qaSession() }

let candidate: QaCandidate

function accepted(): CommandStatus {
  return {
    commandId: COMMAND_ID,
    type: 'STAGE',
    status: 'READY_TO_SUBMIT',
    outcome: null,
    batchId: candidate.batchId,
    batchNumber: candidate.batchNumber,
    stageId: 2,
    reportHash: candidate.reportHash,
    cid: candidate.cid,
    txHash: null,
    failureCode: null,
  }
}

beforeEach(() => {
  const deadline = nowSeconds() + 600
  candidate = vectorCandidate({ deadline, approvalDeadlineSuggested: deadline })
  vi.mocked(listQaCandidates).mockResolvedValue({ items: [candidate], nextCursor: null })
  vi.mocked(getQaCandidate).mockImplementation(async () => candidate)
  vi.mocked(submitQaApproval).mockImplementation(async () => accepted())
  vi.mocked(getBatchByNumber).mockResolvedValue({
    batchId: candidate.batchId,
    batchNumber: candidate.batchNumber,
    completed: false,
    nextStage: 3,
    productType: 'EBIKE',
    componentCount: 0,
    usedInCount: 0,
    recalled: false,
    projection: { lastIndexedBlock: 50, requiredConfirmations: 1, stale: false },
  })
})

async function openCandidate(wallet: ApprovalWallet, session: SessionState = signedIn) {
  renderWithProviders(<QaWorkspace source="api" wallet={wallet} />, { session })
  await userEvent.click(await screen.findByRole('button', { name: new RegExp(candidate.batchNumber) }))
  await screen.findByText('raport zgodny z hashem')
}

const approveButton = () => screen.getByRole('button', { name: 'Zatwierdź podpisem w portfelu' })

describe('podpis StageApproval zgodny z wektorem T008', () => {
  it('ten sam digest i podpis co w Pythonie, Javie i Solidity', async () => {
    const m = VECTOR.stageApproval.message as unknown as { batchId: Hex; stageId: number; reportHash: Hex; deadline: number }
    const message = { batchId: m.batchId, stageId: m.stageId, reportHash: m.reportHash, deadline: BigInt(m.deadline) }
    expect(hashTypedData(approvalTypedData(message))).toBe(VECTOR.stageApproval.digest)
    expect(await qaAccount.signTypedData(approvalTypedData(message))).toBe(VECTOR.stageApproval.signature)
  })
})

describe('panel QA', () => {
  it('operator przegląda raport, podpisuje i widzi potwierdzenie z łańcucha', async () => {
    const wallet = fakeWallet()
    await openCandidate(wallet)
    expect(screen.getByText('Sprawdzone sztuki')).toBeInTheDocument()
    expect(screen.queryByText(/signature/i)).not.toBeInTheDocument()

    await userEvent.click(approveButton())
    expect(await screen.findByText('Potwierdzone w łańcuchu')).toBeInTheDocument()

    expect(submitQaApproval).toHaveBeenCalledTimes(1)
    const [commandId, body] = vi.mocked(submitQaApproval).mock.calls[0]!
    expect(commandId).toBe(COMMAND_ID)
    expect(body.approvalDeadline).toBe(candidate.approvalDeadlineSuggested)
    const message = {
      batchId: candidate.batchId as Hex,
      stageId: 2,
      reportHash: candidate.reportHash as Hex,
      deadline: BigInt(candidate.approvalDeadlineSuggested),
    }
    expect(await recoverTypedDataAddress({ ...approvalTypedData(message), signature: body.signature as Hex })).toBe(QA_ADDRESS)
  })

  it('odmowa w portfelu niczego nie wysyła', async () => {
    await openCandidate(fakeWallet({ signApproval: vi.fn().mockRejectedValue({ code: 4001 }) }))
    await userEvent.click(approveButton())
    expect(await screen.findByText('Podpis odrzucony w portfelu')).toBeInTheDocument()
    expect(submitQaApproval).not.toHaveBeenCalled()
  })

  it('podpis innym kontem niż wybrane jest wykrywany przed wysłaniem', async () => {
    const wrongKey = vi.fn((message: StageApprovalMessage) => stationAccount.signTypedData(approvalTypedData(message)))
    await openCandidate(fakeWallet({ signApproval: wrongKey }))
    await userEvent.click(approveButton())
    expect(await screen.findByText('Portfel podpisał innym kontem niż wybrane')).toBeInTheDocument()
    expect(submitQaApproval).not.toHaveBeenCalled()
  })

  it.each([
    [409, 'APPROVAL_CONFLICT', 'Ten raport zatwierdził już inny operator'],
    [409, 'NOT_WAITING_FOR_QA', 'Raport nie czeka już na kontrolę'],
    [410, 'CANDIDATE_EXPIRED', 'Termin zatwierdzenia minął'],
    [403, 'SAME_STATION_AND_OPERATOR', 'To konto podpisało raport jako stacja'],
    [403, 'ROLE_MISSING', 'Konto nie ma roli operatora QA w kontrakcie'],
  ])('odpowiedź %i %s ma zrozumiały komunikat', async (status, code, title) => {
    vi.mocked(submitQaApproval).mockRejectedValue(new ApiError(code, status, code, 'corr-1'))
    await openCandidate(fakeWallet())
    await userEvent.click(approveButton())
    expect(await screen.findByText(title)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Wyślij ten sam podpis ponownie' })).not.toBeInTheDocument()
  })

  it('po błędzie sieci wysyła ten sam podpis, bez ponownego podpisywania', async () => {
    const wallet = fakeWallet()
    vi.mocked(submitQaApproval).mockRejectedValueOnce(new ApiError('Brak połączenia z serwerem', null, null, null))
    await openCandidate(wallet)
    await userEvent.click(approveButton())
    await userEvent.click(await screen.findByRole('button', { name: 'Wyślij ten sam podpis ponownie' }))
    expect(await screen.findByText('Potwierdzone w łańcuchu')).toBeInTheDocument()
    expect(wallet.signApproval).toHaveBeenCalledTimes(1)
    const calls = vi.mocked(submitQaApproval).mock.calls
    expect(calls).toHaveLength(2)
    expect(calls[1]).toEqual(calls[0])
  })

  it('zła sieć w portfelu blokuje podpis', async () => {
    await openCandidate(fakeWallet({ chainId: 1 }))
    expect(approveButton()).toBeDisabled()
    expect(screen.getByText('Przełącz portfel na sieć 31337.')).toBeInTheDocument()
  })

  it('raport niezgodny z hashem nie da się zatwierdzić', async () => {
    candidate = vectorCandidate({ ...candidate, report: { ...candidate.report, qaPassed: false } })
    vi.mocked(listQaCandidates).mockResolvedValue({ items: [candidate], nextCursor: null })
    renderWithProviders(<QaWorkspace source="api" wallet={fakeWallet()} />, { session: signedIn })
    await userEvent.click(await screen.findByRole('button', { name: new RegExp(candidate.batchNumber) }))
    expect(await screen.findByText('raport niezgodny z hashem')).toBeInTheDocument()
    expect(approveButton()).toBeDisabled()
  })

  it('wygasły kandydat jest oznaczony i zablokowany', async () => {
    candidate = vectorCandidate({ deadline: nowSeconds() - 5, approvalDeadlineSuggested: nowSeconds() - 5 })
    vi.mocked(listQaCandidates).mockResolvedValue({ items: [candidate], nextCursor: null })
    await openCandidate(fakeWallet())
    expect(screen.getByText('po terminie')).toBeInTheDocument()
    expect(approveButton()).toBeDisabled()
  })

  it('bez roli QA nie pobiera kolejki', async () => {
    renderWithProviders(<QaWorkspace source="api" wallet={fakeWallet()} />, {
      session: { status: 'signed-in', context: qaSession(QA_ADDRESS, ['OPERATOR_ROLE']) },
    })
    expect(screen.getByText(/nie ma roli operatora QA/)).toBeInTheDocument()
    expect(listQaCandidates).not.toHaveBeenCalled()
  })

  it('pusta kolejka i błąd kolejki to różne stany', async () => {
    vi.mocked(listQaCandidates).mockResolvedValue({ items: [], nextCursor: null })
    const { unmount } = renderWithProviders(<QaWorkspace source="api" wallet={fakeWallet()} />, { session: signedIn })
    expect(await screen.findByText(/Nic nie czeka na zatwierdzenie/)).toBeInTheDocument()
    unmount()

    vi.mocked(listQaCandidates).mockRejectedValue(new ApiError('Forbidden', 403, 'FORBIDDEN', 'c'))
    renderWithProviders(<QaWorkspace source="api" wallet={fakeWallet()} />, { session: signedIn })
    expect(await screen.findByText('Brak uprawnień')).toBeInTheDocument()
    expect(screen.queryByText(/Nic nie czeka/)).not.toBeInTheDocument()
  })

  it('dane demo pokazują kolejkę bez logowania, ale nie pozwalają podpisać', async () => {
    renderWithProviders(<QaWorkspace source="demo" wallet={fakeWallet()} />)
    await userEvent.click(await screen.findByRole('button', { name: /B-2026-0007/ }))
    await screen.findByText('raport zgodny z hashem')
    expect(approveButton()).toBeDisabled()
    await waitFor(() => expect(screen.getByText('To dane demo, podpis jest wyłączony.')).toBeInTheDocument())
  })
})
