import { newUid, type DraftResource } from './draft'
import { OrderedFields } from './OrderedFields'
import { isWebAddress } from './webAddress'

interface Props {
  items: DraftResource[]
  onChange: (items: DraftResource[]) => void
}

export function ResourceFields({ items, onChange }: Props) {
  return (
    <OrderedFields
      legend="Resources"
      noun="resource"
      items={items}
      max={10}
      make={(): DraftResource => ({
        uid: newUid(),
        kind: 'DOC',
        url: '',
        title: '',
        cost: 'FREE',
        language: 'en',
        level: null,
      })}
      onChange={onChange}
    >
      {(item, change) => (
        <>
          <label>
            Kind
            <select value={item.kind} onChange={(e) => change({ kind: e.target.value as DraftResource['kind'] })}>
              <option value="DOC">Document</option>
              <option value="VIDEO">Video</option>
              <option value="PRACTICE">Practice</option>
            </select>
          </label>
          <label>
            Resource title
            <input maxLength={120} value={item.title} onChange={(e) => change({ title: e.target.value })} />
          </label>
          <label>
            Address
            <input type="url" maxLength={1000} value={item.url} onChange={(e) => change({ url: e.target.value })} />
          </label>
          {item.url !== '' && !isWebAddress(item.url) && <p>Only http and https addresses can be saved.</p>}
          <label>
            Cost
            <select value={item.cost} onChange={(e) => change({ cost: e.target.value as DraftResource['cost'] })}>
              <option value="FREE">Free</option>
              <option value="PAID">Paid</option>
            </select>
          </label>
          <label>
            Language
            <input maxLength={35} value={item.language} onChange={(e) => change({ language: e.target.value })} />
          </label>
          <label>
            Level
            <select
              value={item.level ?? ''}
              onChange={(e) => change({ level: (e.target.value || null) as DraftResource['level'] })}
            >
              <option value="">Not said</option>
              <option value="BEGINNER">Beginner</option>
              <option value="INTERMEDIATE">Intermediate</option>
              <option value="ADVANCED">Advanced</option>
            </select>
          </label>
        </>
      )}
    </OrderedFields>
  )
}
