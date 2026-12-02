import React from 'react'
import { describe, it, expect } from 'vitest'
import { render, screen, act } from '@testing-library/react'
import { ThemeProvider, useTheme } from './ThemeContext'

function Probe() {
  const { theme, preference, setPreference, toggleTheme } = useTheme()
  return (
    <div>
      <span data-testid="state">{preference}:{theme}</span>
      <button onClick={toggleTheme}>toggle</button>
      <button onClick={() => setPreference('light')}>light</button>
      <button onClick={() => setPreference('system')}>system</button>
    </div>
  )
}

describe('ThemeProvider', () => {
  it('defaults to light and leaves the dark class off', () => {
    render(<ThemeProvider><Probe /></ThemeProvider>)
    expect(screen.getByTestId('state')).toHaveTextContent('light:light')
    expect(document.documentElement.classList.contains('dark')).toBe(false)
  })
  it('lets the user choose light and persists the choice', () => {
    render(<ThemeProvider><Probe /></ThemeProvider>)
    act(() => screen.getByText('light').click())
    expect(document.documentElement.classList.contains('dark')).toBe(false)
    expect(localStorage.getItem('ia_theme')).toBe('light')
  })
  it('toggles between light and dark', () => {
    render(<ThemeProvider><Probe /></ThemeProvider>)
    act(() => screen.getByText('toggle').click())
    expect(screen.getByTestId('state')).toHaveTextContent('dark:dark')
    act(() => screen.getByText('toggle').click())
    expect(screen.getByTestId('state')).toHaveTextContent('light:light')
  })
  it('resolves "system" using the device preference', () => {
    render(<ThemeProvider><Probe /></ThemeProvider>)
    act(() => screen.getByText('system').click())
    expect(screen.getByTestId('state')).toHaveTextContent('system:light')
  })
  it('restores a saved preference on load', () => {
    localStorage.setItem('ia_theme', 'light')
    render(<ThemeProvider><Probe /></ThemeProvider>)
    expect(screen.getByTestId('state')).toHaveTextContent('light:light')
  })
})
