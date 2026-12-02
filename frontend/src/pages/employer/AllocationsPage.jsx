import React from 'react'
import { employerApi } from '../../api/employer'
import { useLoader } from '../../hooks'
import PageHeader from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import AllocationList from '../../components/matching/AllocationList'

export default function AllocationsPage() {
  const loader = useLoader(employerApi.allocations)
  return (
    <>
      <PageHeader title="Allocations" subtitle="Every request you sent. A person's hours are committed only once they accept." />
      <Card><AllocationList loader={loader} onChanged={loader.reload} /></Card>
    </>
  )
}
