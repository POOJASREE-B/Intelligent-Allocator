import { describe, it, expect } from 'vitest'
import { formatPercent, formatScore, titleCase, initials, formatDate } from './format'

describe('format utils', () => {
  it('formats percentages and handles missing values', () => {
    expect(formatPercent(72)).toBe('72%')
    expect(formatPercent(null)).toBe('—')
  })
  it('turns a 0-1 score into a percentage', () => {
    expect(formatScore(0.847)).toBe('85%')
    expect(formatScore(undefined)).toBe('—')
  })
  it('title-cases enum values', () => { expect(titleCase('PROJECT_MANAGER')).toBe('Project Manager') })
  it('builds initials from names', () => {
    expect(initials('Jane Mary Doe')).toBe('JM')
    expect(initials('')).toBe('?')
  })
  it('returns a dash for invalid dates', () => { expect(formatDate('not-a-date')).toBe('—') })
})
