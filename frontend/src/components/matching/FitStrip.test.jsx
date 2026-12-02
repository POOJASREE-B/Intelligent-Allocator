import React from 'react'
import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import FitStrip, { describeSlot } from './FitStrip'

const requirements = [
  { label: 'Python', importance: 'MUST', required_level: 3, status: 'matched', level: 4 },
  { label: 'MySQL', importance: 'MUST', required_level: 3, status: 'related', level: 4, via: 'PostgreSQL' },
  { label: 'Docker', importance: 'NICE', required_level: 2, status: 'below_level', level: 1 },
  { label: 'Kubernetes', importance: 'NICE', required_level: 2, status: 'missing' },
]

describe('FitStrip', () => {
  it('has one slot per requirement and says in words what each slot shows', () => {
    render(<FitStrip requirements={requirements} />)
    expect(screen.getAllByRole('listitem')).toHaveLength(4)
    expect(screen.getByText('Python: has it at 4 of 5 (must have, needs 3 of 5)')).toBeInTheDocument()
    expect(screen.getByText(/Docker: has it at 1 of 5, below the level asked/)).toBeInTheDocument()
    expect(screen.getByText(/Kubernetes: missing/)).toBeInTheDocument()
  })
  it('describes a related-skill slot by the skill that covers it', () => {
    expect(describeSlot(requirements[1])).toContain('related skill PostgreSQL')
  })
  it('renders nothing for a posting without requirements', () => {
    const { container } = render(<FitStrip requirements={[]} />)
    expect(container).toBeEmptyDOMElement()
  })
})
