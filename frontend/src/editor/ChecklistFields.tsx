import { newUid, type DraftItem } from './draft'
import { NumberField } from './NumberField'
import { OrderedFields } from './OrderedFields'

export function ChecklistFields({ items, onChange }: { items: DraftItem[]; onChange: (items: DraftItem[]) => void }) {
  return (
    <OrderedFields
      legend="Checklist"
      noun="checklist item"
      items={items}
      max={20}
      make={() => ({ uid: newUid(), key: null, label: '', estimatedMinutes: 10 })}
      onChange={onChange}
    >
      {(item, change) => (
        <>
          <label>
            Label
            <input maxLength={160} value={item.label} onChange={(e) => change({ label: e.target.value })} />
          </label>
          <NumberField
            label="Minutes"
            min={1}
            max={10000}
            value={item.estimatedMinutes}
            onChange={(estimatedMinutes) => change({ estimatedMinutes })}
          />
        </>
      )}
    </OrderedFields>
  )
}
