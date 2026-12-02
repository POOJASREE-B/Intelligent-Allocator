/** @type {import('tailwindcss').Config} */
function withOpacity(variableName) {
  return ({ opacityValue }) =>
    opacityValue !== undefined ? `rgb(var(${variableName}) / ${opacityValue})` : `rgb(var(${variableName}))`
}
export default {
  darkMode: 'class',
  content: ['./index.html', './src/**/*.{js,jsx}'],
  theme: {
    extend: {
      colors: {
        bg: withOpacity('--color-bg'),
        surface: withOpacity('--color-surface'),
        'surface-alt': withOpacity('--color-surface-alt'),
        border: withOpacity('--color-border'),
        'border-strong': withOpacity('--color-ink-faint'),
        ink: withOpacity('--color-ink'),
        'ink-muted': withOpacity('--color-ink-muted'),
        'ink-faint': withOpacity('--color-ink-faint'),
        primary: { DEFAULT: withOpacity('--color-primary'), light: withOpacity('--color-primary-light') },
        accent: { DEFAULT: withOpacity('--color-accent'), hover: withOpacity('--color-accent-hover'), light: withOpacity('--color-accent-light'), ink: withOpacity('--color-accent-ink') },
        match: { low: withOpacity('--color-match-low'), mid: withOpacity('--color-match-mid'), high: withOpacity('--color-match-high') },
      },
      fontSize: {
        xs: ['0.875rem', { lineHeight: '1.25rem' }],
        sm: ['1rem', { lineHeight: '1.5rem' }],
        base: ['1.0625rem', { lineHeight: '1.65rem' }],
      },
      fontFamily: {
        // One family on purpose: its width and weight axes do the work of a second typeface.
        display: ['"Bricolage Grotesque Variable"', 'system-ui', 'sans-serif'],
        sans: ['"Bricolage Grotesque Variable"', 'system-ui', 'sans-serif'],
        mono: ['"Bricolage Grotesque Variable"', 'system-ui', 'sans-serif'],
      },
      // Panels are flat and carry their structure in borders; only floating things (toasts, menus) get a shadow.
      boxShadow: { card: 'none', popover: '0 12px 32px -10px rgb(var(--color-ink) / 0.35)' },
      // Different things have different shapes: slots are almost square, panels a little softer, controls are pills.
      borderRadius: { slot: '3px', xl: '0.625rem', lg: '0.5rem' },
    },
  },
  plugins: [],
}
