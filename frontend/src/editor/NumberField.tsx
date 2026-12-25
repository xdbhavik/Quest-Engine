interface Props {
  label: string
  value: number
  min: number
  max: number
  onChange: (value: number) => void
}

/** An emptied field is NaN, so that it can stay empty while being retyped. */
export function NumberField({ label, value, min, max, onChange }: Props) {
  return (
    <label>
      {label}
      <input
        type="number"
        min={min}
        max={max}
        step="1"
        value={Number.isNaN(value) ? '' : value}
        onChange={(e) => onChange(e.target.valueAsNumber)}
      />
    </label>
  )
}
