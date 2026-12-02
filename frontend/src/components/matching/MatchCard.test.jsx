import React from 'react'
import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import MatchCard from './MatchCard'

const match = {
  employee_id: 7, full_name: 'Ada Lovelace', headline: 'Analyst', location: 'London', years_experience: 6, score: 0.82, skill_score: 0.75, text_score: 0.9,
  requirements: [
    { label: 'Python', importance: 'MUST', required_level: 3, status: 'matched', credit: 1, via: 'Python', level: 4, corroborated: true },
    { label: 'MySQL', importance: 'MUST', required_level: 3, status: 'related', credit: 0.3, via: 'PostgreSQL', level: 4, relatedness: 0.6 },
    { label: 'Kubernetes', importance: 'NICE', required_level: 2, status: 'missing', credit: 0 },
  ],
  missing_must: [], top_skills: [{ label: 'Python', level: 4 }],
  availability: { weekly_capacity_hours: 40, committed_hours: 10, available_hours: 30, available_from: null }, fits_hours: true, starts_late: false, existing_allocation_status: null,
}

describe('MatchCard', () => {
  it('summarises the score and explains each requirement on demand', async () => {
    render(<MatchCard match={match} rank={1} />)
    expect(screen.getByText('82')).toBeInTheDocument()
    expect(screen.getByText(/30 h\/week free of 40/)).toBeInTheDocument()
    expect(screen.queryByText(/backed by a document/)).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: /why this score/i }))
    expect(screen.getByText(/backed by a document/)).toBeInTheDocument()
    expect(screen.getByText(/via PostgreSQL/)).toBeInTheDocument()
    expect(screen.getByText('Related skill')).toBeInTheDocument()
  })
  it('warns about a missing must-have and blocks asking when the hours do not fit', () => {
    const tight = { ...match, missing_must: ['Docker'], fits_hours: false }
    render(<MatchCard match={tight} onAllocate={() => {}} />)
    expect(screen.getByText(/Missing must-have: Docker/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /ask to join/i })).toBeDisabled()
  })
  it('offers the request button once and shows the status afterwards', async () => {
    const onAllocate = vi.fn()
    const { rerender } = render(<MatchCard match={match} onAllocate={onAllocate} />)
    await userEvent.click(screen.getByRole('button', { name: /ask to join/i }))
    expect(onAllocate).toHaveBeenCalledWith(match)
    rerender(<MatchCard match={{ ...match, existing_allocation_status: 'PROPOSED' }} onAllocate={onAllocate} />)
    expect(screen.queryByRole('button', { name: /ask to join/i })).toBeNull()
    expect(screen.getByText('Awaiting reply')).toBeInTheDocument()
  })
})
