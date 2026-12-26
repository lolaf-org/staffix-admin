/*
 * Copyright © 2026 Lolaf.org
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { Button, Card, ConfigProvider, Flex, Input, Select, Typography } from 'antd'
import { DeleteOutlined, PlusOutlined } from '@ant-design/icons'
import { useState, type ReactNode } from 'react'
import { SecretEditor } from './editors'
import { sameJson, type JsonObject, type JsonValue } from './json'
import { nameOf, takenKey } from './problems'
import { SECRET_MASK } from './schema'

interface MapRow {
  id: number
  name: string
  value: JsonValue
}

interface Props {
  value?: JsonObject
  onChange: (value: JsonObject | undefined) => void
  /**
   * The only names it can have; any without.
   */
  names?: string[]
  /**
   * Names its entries cannot have, as settings shown elsewhere have them.
   */
  taken?: string[]
  /**
   * The value of a new entry.
   */
  initial?: JsonValue
  /**
   * Its values have fields of their own.
   */
  structured?: boolean
  /**
   * Edits an entry's value; as text without.
   */
  editor?: (value: JsonValue, onChange: (value: JsonValue | undefined) => void) => ReactNode
}

let lastRowId = 0

function rowsOf(value: JsonObject | undefined): MapRow[] {
  return Object.entries(value ?? {}).map(([key, entry]) => ({ id: ++lastRowId, name: nameOf(key), value: entry }))
}

function toObject(rows: MapRow[], taken: string[]): JsonObject {
  const names = new Set(taken)
  return Object.fromEntries(rows.map(({ name, value }) => {
    const key = names.has(name) ? takenKey(name) : name
    names.add(name)
    return [key, value]
  }))
}

/**
 * Keeps its rows apart from the object they make, which cannot hold two of one name while they are typed.
 */
export function MapEditor({ value, onChange, names, taken = [], initial = '', structured, editor }: Props) {
  const [rows, setRows] = useState(() => rowsOf(value))
  const { componentDisabled } = ConfigProvider.useConfig()
  if (!sameJson(toObject(rows, taken), value ?? {})) setRows(rowsOf(value))

  const update = (next: MapRow[]) => {
    setRows(next)
    onChange(next.length > 0 ? toObject(next, taken) : undefined)
  }
  const change = (id: number, changed: Partial<MapRow>) => update(rows.map((row) => (row.id === id ? { ...row, ...changed } : row)))
  const isTaken = (row: MapRow) => taken.includes(row.name) || rows.some((other) => other.id !== row.id && other.name === row.name)

  return (
    <Flex vertical gap={8}>
      {rows.map((row) => {
        const name = (
          <NameEditor name={row.name} names={names?.filter((each) => each === row.name || !rows.some((other) => other.name === each))}
                      stored={row.value === SECRET_MASK} invalid={row.name === '' || isTaken(row)} onChange={(next) => change(row.id, { name: next })} />
        )
        const remove = !componentDisabled && <Button icon={<DeleteOutlined />} aria-label="Remove" onClick={() => update(rows.filter((other) => other.id !== row.id))} />
        const edit = (next: JsonValue | undefined) => change(row.id, { value: next ?? initial })
        if (structured) {
          return <Card key={row.id} size="small" title={name} extra={remove}>{editor!(row.value, edit)}</Card>
        }
        return (
          <Flex key={row.id} gap={8}>
            <div style={{ flex: '1 1 0', minWidth: 0 }}>{name}</div>
            <div style={{ flex: '1 1 0', minWidth: 0 }}>
              {editor ? editor(row.value, edit) : <TextEditor value={row.value} onChange={edit} />}
            </div>
            {remove}
          </Flex>
        )
      })}
      {componentDisabled && rows.length === 0 && <Typography.Text type="secondary">None</Typography.Text>}
      {!componentDisabled && <Button icon={<PlusOutlined />} disabled={names && rows.length >= names.length ? true : undefined} style={{ alignSelf: 'flex-start' }}
              onClick={() => update([...rows, { id: ++lastRowId, name: names?.find((each) => !rows.some((row) => row.name === each)) ?? '', value: initial }])}>
        Add
      </Button>}
    </Flex>
  )
}

interface NameEditorProps {
  name: string
  names?: string[]
  /**
   * Its value is a secret the engine finds by this name, so the name cannot change.
   */
  stored: boolean
  invalid: boolean
  onChange: (name: string) => void
}

function NameEditor({ name, names, stored, invalid, onChange }: NameEditorProps) {
  if (names) return <Select style={{ width: '100%' }} value={name} onChange={onChange} options={names.map((each) => ({ value: each, label: each }))} />
  return <Input placeholder="Name" value={name} readOnly={stored} status={invalid ? 'error' : undefined} onChange={(event) => onChange(event.target.value)} />
}

/**
 * The engine also hides a value whose name looks like a secret's, though the schema does not say it is one.
 */
function TextEditor({ value, onChange }: { value: JsonValue; onChange: (value: JsonValue) => void }) {
  const [secret] = useState(value === SECRET_MASK)
  return secret
    ? <SecretEditor removable={false} value={value as string} onChange={(next) => onChange(next ?? '')} />
    : <Input placeholder="Value" value={String(value ?? '')} onChange={(event) => onChange(event.target.value)} />
}
