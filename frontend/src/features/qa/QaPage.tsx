import { Band } from '../../components/ui/Band'
import { PageHeader } from '../../components/ui/PageHeader'
import { useDataSource } from '../batches/dataSource'
import { DataSourceToggle } from '../batches/DemoNotice'
import { useWagmiApprovalWallet } from './approvalWallet'
import { QaWorkspace } from './QaWorkspace'

// Zatwierdzenie kontroli jakości: drugi podpis (StageApproval) operatora zmiany obok podpisu stacji.
export function QaPage() {
  const [source, setSource] = useDataSource()
  const wallet = useWagmiApprovalWallet()

  return (
    <>
      <PageHeader
        title="Kontrola QA"
        intro="Drugi podpis pod raportem kontroli jakości. Składasz go w portfelu, bez opłaty za gaz."
        actions={<DataSourceToggle source={source} onChange={setSource} />}
      />
      <Band>
        <QaWorkspace source={source} wallet={wallet} />
      </Band>
    </>
  )
}
