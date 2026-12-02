import React from 'react'
import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import SuitabilityRing from './SuitabilityRing'
import UtilizationBar from './UtilizationBar'
import Pagination from './Pagination'
import LevelDots from '../skills/LevelDots'

describe('SuitabilityRing', () => {
  it('shows the rounded percentage and clamps', () => {
    const { rerender } = render(<SuitabilityRing value={0.874} />)
    expect(screen.getByText('87')).toBeInTheDocument()
    rerender(<SuitabilityRing value={1.7} />)
    expect(screen.getByText('100')).toBeInTheDocument()
  })
})

describe('UtilizationBar', () => {
  it('clamps to 100 and uses the danger tone at 90%+', () => {
    const { container } = render(<UtilizationBar percent={140} />)
    expect(screen.getByText('100%')).toBeInTheDocument()
    expect(container.querySelector('.bg-match-low')).not.toBeNull()
  })
})

describe('Pagination (1-based, as the API)', () => {
  it('hides itself for a single page', () => {
    const { container } = render(<Pagination page={1} size={12} total={5} onPageChange={() => {}} />)
    expect(container).toBeEmptyDOMElement()
  })
  it('moves between pages and disables the ends', async () => {
    const onPageChange = vi.fn()
    render(<Pagination page={1} size={12} total={30} onPageChange={onPageChange} />)
    expect(screen.getByLabelText('Previous page')).toBeDisabled()
    await userEvent.click(screen.getByLabelText('Next page'))
    expect(onPageChange).toHaveBeenCalledWith(2)
    expect(screen.getByText(/30 total/)).toBeInTheDocument()
  })
})

describe('LevelDots', () => {
  it('names the level for assistive tech', () => {
    render(<LevelDots level={4} />)
    expect(screen.getByTitle('Advanced (4/5)')).toBeInTheDocument()
  })
})
