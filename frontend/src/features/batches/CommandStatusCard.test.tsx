import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { ApiError } from '../../lib/api/client'
import type { CommandStatus } from '../../lib/api/types'
import { nowSeconds } from '../../lib/time'
import { CommandStatusCard } from './CommandStatusCard'
import { QueryError } from './QueryError'

function failed(fields: Partial<CommandStatus>): CommandStatus {
  return {
    commandId: '00000000-0000-4000-8000-000000000009',
    type: 'STAGE',
    status: 'FAILED',
    outcome: null,
    stageId: 2,
    batchNumber: 'B-2026-0007',
    failureCode: 'DEADLINE_EXPIRED',
    ...fields,
  }
}

describe('nieudane polecenie', () => {
  it('kod błędu ma opis, a nowy raport jest dozwolony po retryAllowedAfter', () => {
    const later = nowSeconds() + 3_600
    render(<CommandStatusCard source="api" command={failed({ deadline: nowSeconds() - 60, retryAllowedAfter: later })} />)
    expect(screen.getByText(/Termin podpisu stacji minął przed wysłaniem/)).toBeInTheDocument()
    expect(screen.getByText('DEADLINE_EXPIRED')).toBeInTheDocument()
    expect(screen.getByText(/dozwolony po/)).toBeInTheDocument()
  })

  it('po minięciu warunku można zgłosić etap ponownie', () => {
    render(<CommandStatusCard source="api" command={failed({ retryAllowedAfter: nowSeconds() - 1 })} />)
    expect(screen.getByText(/można już zgłosić ten etap ponownie/)).toBeInTheDocument()
  })

  it('nieznany kod błędu nie znika', () => {
    render(<CommandStatusCard source="api" command={failed({ failureCode: 'SOMETHING_NEW' })} />)
    expect(screen.getByText(/Kod błędu SOMETHING_NEW/)).toBeInTheDocument()
  })

  it('niepewna wysyłka nie jest pokazywana jako porażka', () => {
    render(<CommandStatusCard source="api" command={failed({ status: 'SUBMITTED', failureCode: 'SEND_UNCERTAIN' })} />)
    expect(screen.getByText('Wysłane')).toBeInTheDocument()
    expect(screen.getByText(/To nie jest porażka/)).toBeInTheDocument()
  })
})

it('409 STAGE_ALREADY_PENDING mówi, od kiedy wolno wysłać nowy raport', () => {
  const problem = {
    type: 'about:blank',
    title: 'Conflict',
    status: 409,
    code: 'STAGE_ALREADY_PENDING',
    correlationId: 'corr-9',
    retryAllowedAfter: 1_800_000_000,
  }
  render(<QueryError error={new ApiError('Conflict', 409, 'STAGE_ALREADY_PENDING', 'corr-9', problem)} what="etap" />)
  expect(screen.getByText('Ten etap ma już zgłoszenie w toku')).toBeInTheDocument()
  expect(screen.getByText(/Nowy raport tego etapu dozwolony po/)).toBeInTheDocument()
  expect(screen.getByText(/corr-9/)).toBeInTheDocument()
})
