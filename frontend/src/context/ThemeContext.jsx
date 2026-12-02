import React, { createContext, useContext, useEffect, useState } from 'react'

const ThemeContext = createContext(null)
const STORAGE_KEY = 'ia_theme'
export const THEME_CHOICES = ['light', 'dark', 'system']

function resolve(preference) {
  if (preference === 'system') return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
  return preference
}

export function ThemeProvider({ children }) {
  const [preference, setPreference] = useState(() => {
    const saved = localStorage.getItem(STORAGE_KEY)
    return THEME_CHOICES.includes(saved) ? saved : 'light'
  })
  const [theme, setTheme] = useState(() => resolve(preference))

  useEffect(() => {
    const apply = () => {
      const next = resolve(preference)
      setTheme(next)
      document.documentElement.classList.toggle('dark', next === 'dark')
    }
    apply()
    localStorage.setItem(STORAGE_KEY, preference)
    if (preference !== 'system') return undefined
    const media = window.matchMedia('(prefers-color-scheme: dark)')
    media.addEventListener('change', apply)
    return () => media.removeEventListener('change', apply)
  }, [preference])

  const toggleTheme = () => setPreference(theme === 'dark' ? 'light' : 'dark')

  return <ThemeContext.Provider value={{ theme, preference, setPreference, toggleTheme }}>{children}</ThemeContext.Provider>
}

export function useTheme() {
  const context = useContext(ThemeContext)
  if (!context) throw new Error('useTheme must be used within a ThemeProvider')
  return context
}
