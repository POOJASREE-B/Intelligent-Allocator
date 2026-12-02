import React from 'react'
import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import RankingNote from './RankingNote'

describe('RankingNote', () => {
  it('says plainly when the learned model ranked the list and what it was validated on', () => {
    render(<RankingNote model={{ kind: 'learned', outcomes_used: 40, nested_cv_ndcg10: { learned: 0.906 } }} />)
    const text = screen.getByTestId('ranking-note').textContent
    expect(text).toMatch(/learned/i)
    expect(text).toMatch(/40 real accept\/decline decisions/)
    expect(text).toMatch(/0\.91/)
  })
  it('says when the fixed formula was used instead', () => {
    render(<RankingNote model={{ kind: 'formula', detail: 'Fixed formula (no validated learned model is installed)' }} />)
    expect(screen.getByTestId('ranking-note').textContent).toMatch(/Fixed formula/)
  })
  it('renders nothing without model info', () => {
    const { container } = render(<RankingNote model={null} />)
    expect(container).toBeEmptyDOMElement()
  })
})
