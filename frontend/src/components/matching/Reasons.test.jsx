import React from 'react'
import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import Reasons from './Reasons'

const reasons = [
  { feature: 'text_norm', label: 'Problem text vs. profile', value: 0.92, typical: 0.2, contribution: 1.4 },
  { feature: 'must_missing', label: 'Must-have skills with no match', value: 0.5, typical: 0.4, contribution: -0.1 },
]

describe('Reasons', () => {
  it('lists each factor with its value, the typical value and the direction of its push', () => {
    render(<Reasons reasons={reasons} kind="learned" />)
    expect(screen.getByText('Problem text vs. profile')).toBeInTheDocument()
    expect(screen.getByText(/92%/)).toBeInTheDocument()
    expect(screen.getByText(/typical 20%/)).toBeInTheDocument()
    expect(screen.getByLabelText(/raises the ranking by 1\.40/)).toBeInTheDocument()
    expect(screen.getByLabelText(/lowers the ranking by 0\.10/)).toBeInTheDocument()
  })
  it('renders nothing when there is nothing to explain', () => {
    const { container } = render(<Reasons reasons={[]} kind="formula" />)
    expect(container).toBeEmptyDOMElement()
  })
})
