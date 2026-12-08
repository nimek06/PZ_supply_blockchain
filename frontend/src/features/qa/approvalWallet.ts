import { useCallback, useMemo } from 'react'
import { recoverTypedDataAddress, type Address, type Hex } from 'viem'
import { useConnection, useSignTypedData } from 'wagmi'
import { config } from '../../lib/config'
import { stageApprovalTypes, supplyChainDomain } from '../../lib/blockchain/typedData'

// Portfel operatora QA widziany przez panel: adres, sieć i podpis StageApproval.
// Interfejs zamiast wagmi wprost, żeby testy mogły podstawić własny portfel.

export interface StageApprovalMessage {
  batchId: Hex
  stageId: number
  reportHash: Hex
  deadline: bigint
}

export interface ApprovalWallet {
  address: Address | undefined
  chainId: number | undefined
  signApproval: (message: StageApprovalMessage) => Promise<Hex>
}

export function approvalTypedData(message: StageApprovalMessage) {
  return {
    domain: supplyChainDomain(config.chainId, config.contractAddress),
    types: stageApprovalTypes,
    primaryType: 'StageApproval',
    message,
  } as const
}

/** Adres, który faktycznie złożył podpis. Chroni przed portfelem podpisującym innym kontem lub domeną. */
export function recoverApprovalSigner(message: StageApprovalMessage, signature: Hex): Promise<Address> {
  return recoverTypedDataAddress({ ...approvalTypedData(message), signature })
}

export function useWagmiApprovalWallet(): ApprovalWallet {
  const { address, chainId } = useConnection()
  const { mutateAsync } = useSignTypedData()
  const signApproval = useCallback((message: StageApprovalMessage) => mutateAsync(approvalTypedData(message)), [mutateAsync])
  return useMemo(() => ({ address, chainId, signApproval }), [address, chainId, signApproval])
}
