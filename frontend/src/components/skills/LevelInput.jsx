import React from 'react'
import { Input } from '../ui/FormControls'

export const LEVEL_EXAMPLES = 'Any format: "expert", "4", "7/10", "80%", "B2", "3 years"'
const SUGGESTIONS = ['beginner', 'intermediate', 'advanced', 'expert', '3/5', '4/5', '70%', 'B2', '2 years', '5 years']

/** Free-format level field. The backend parses it and echoes how it was understood. */
export default function LevelInput({ value, onChange, ...props }) {
  return (
    <>
      <Input value={value} onChange={(e) => onChange(e.target.value)} placeholder="e.g. advanced, 4/5, 80%, 3 years" list="level-examples" {...props} />
      <datalist id="level-examples">{SUGGESTIONS.map((s) => <option key={s} value={s} />)}</datalist>
    </>
  )
}
