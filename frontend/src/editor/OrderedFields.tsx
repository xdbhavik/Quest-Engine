import { useEffect, useRef, type ReactNode } from 'react'

interface Props<T extends { uid: number }> {
  legend: string
  /** What one entry is called, in lower case. */
  noun: string
  items: T[]
  max: number
  make: () => T
  onChange: (items: T[]) => void
  children: (item: T, change: (patch: Partial<T>) => void) => ReactNode
}

/** A list whose entries are added, removed and reordered with buttons. */
export function OrderedFields<T extends { uid: number }>(props: Props<T>) {
  const { legend, noun, items, max, make, onChange, children } = props
  const root = useRef<HTMLFieldSetElement>(null)
  /** Where focus goes once the change is on screen, so that it is never lost. */
  const focus = useRef<string[]>([])
  const name = noun.charAt(0).toUpperCase() + noun.slice(1)

  useEffect(() => {
    for (const selector of focus.current) {
      const found = root.current?.querySelector<HTMLElement>(selector)
      if (found && !found.matches(':disabled')) {
        found.focus()
        break
      }
    }
    focus.current = []
  })

  function move(from: number, to: number) {
    const moved = [...items]
    const [item] = moved.splice(from, 1)
    moved.splice(to, 0, item!)
    const at = `[data-uid="${item!.uid}"]`
    const [same, other] = to < from ? ['up', 'down'] : ['down', 'up']
    focus.current = [`${at} [data-move="${same}"]`, `${at} [data-move="${other}"]`]
    onChange(moved)
  }

  return (
    <fieldset ref={root}>
      <legend>{legend}</legend>
      {items.map((item, index) => (
        <fieldset key={item.uid} data-uid={item.uid}>
          <legend>
            {name} {index + 1}
          </legend>
          {children(item, (patch) => onChange(items.map((each) => (each === item ? { ...each, ...patch } : each))))}
          <button
            type="button"
            data-move="up"
            aria-label={`Move ${noun} ${index + 1} up`}
            disabled={index === 0}
            onClick={() => move(index, index - 1)}
          >
            Up
          </button>
          <button
            type="button"
            data-move="down"
            aria-label={`Move ${noun} ${index + 1} down`}
            disabled={index === items.length - 1}
            onClick={() => move(index, index + 1)}
          >
            Down
          </button>
          <button
            type="button"
            aria-label={`Remove ${noun} ${index + 1}`}
            onClick={() => {
              focus.current = ['[data-add]']
              onChange(items.filter((each) => each !== item))
            }}
          >
            Remove
          </button>
        </fieldset>
      ))}
      <button
        type="button"
        data-add
        disabled={items.length >= max}
        onClick={() => {
          const item = make()
          focus.current = [`[data-uid="${item.uid}"] :is(input, select)`]
          onChange([...items, item])
        }}
      >
        Add {noun}
      </button>
    </fieldset>
  )
}
