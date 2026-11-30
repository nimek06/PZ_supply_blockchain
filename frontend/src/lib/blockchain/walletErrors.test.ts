import { UserRejectedRequestError } from 'viem'
import { expect, it } from 'vitest'
import { isUserRejection, walletErrorMessage } from './walletErrors'

it('rozpoznaje odmowę w portfelu także owiniętą w inny błąd', () => {
  expect(isUserRejection(new UserRejectedRequestError(new Error('nope')))).toBe(true)
  expect(isUserRejection({ code: 4001 })).toBe(true)
  expect(isUserRejection(new Error('outer', { cause: { code: 4001 } }))).toBe(true)
  expect(isUserRejection(new Error('timeout'))).toBe(false)
  expect(isUserRejection(null)).toBe(false)
})

it('zamienia błąd biblioteki portfela na zwykły komunikat', () => {
  const missing = Object.assign(new Error('Provider not found. Version: @wagmi/core@3.6.7'), { name: 'ProviderNotFoundError' })
  expect(walletErrorMessage(missing)).toMatch(/Nie znaleziono portfela/)
  expect(walletErrorMessage(new Error('x', { cause: { code: 4001 } }))).toBe('Odrzucono połączenie w portfelu.')
  expect(walletErrorMessage(new Error('Version: @wagmi/core@3.6.7'))).not.toMatch(/wagmi/)
})
