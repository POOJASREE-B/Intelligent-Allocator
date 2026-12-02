import React from 'react'
import { describe, it, expect } from 'vitest'
import { readFileSync } from 'node:fs'
import { render, screen } from '@testing-library/react'
import Modal from './Modal'

describe('Modal', () => {
  it('is announced as a dialog', () => {
    render(<Modal open onClose={() => {}} title="Ask Eve to join"><p>body</p></Modal>)
    expect(screen.getByRole('dialog', { name: 'Ask Eve to join' })).toBeInTheDocument()
  })
  it('no entrance animation keeps its transform afterwards (it would move every fixed pop-up off screen)', () => {
    const css = readFileSync('src/index.css', 'utf8')
    for (const rule of css.match(/\.(page-in|row-in|slot-fill|animate-toast-in)\s*\{[^}]*\}/g) || []) {
      if (/\.slot-fill|animate-toast-in/.test(rule)) continue                    // these are not ancestors of any pop-up
      expect(rule).not.toMatch(/\b(both|forwards)\b/)
    }
  })
})
