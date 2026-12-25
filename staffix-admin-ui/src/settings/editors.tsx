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
import { Button, Checkbox, ConfigProvider, Flex, Input, InputNumber, Radio, Select, Space, TimePicker, Tooltip } from 'antd'
import { DeleteOutlined } from '@ant-design/icons'
import { useState, type ReactNode } from 'react'
import dayjs from 'dayjs'
import customParseFormat from 'dayjs/plugin/customParseFormat'
import { DURATION_UNITS, durationIn, type DurationUnit, formatDuration, parseDuration } from './duration'
import { isPlaceholder, SECRET_MASK, type JsonValue } from './schema'

dayjs.extend(customParseFormat)

interface OrPlaceholderProps {
  value: JsonValue | undefined
  onChange: (value: JsonValue | undefined) => void
  /**
   * The setting's own editor, which cannot hold a placeholder.
   */
  children: ReactNode
}

/**
 * Lets any setting hold a `${...}` in place of a value of its type. Text that is not one is not kept: the setting goes
 * back to the value it had.
 */
export function OrPlaceholder({ value, onChange, children }: OrPlaceholderProps) {
  const [typed, setTyped] = useState<string>()
  const [replaced, setReplaced] = useState<JsonValue>()
  const { componentDisabled } = ConfigProvider.useConfig()
  const start = () => {
    setTyped(isPlaceholder(value) ? value : '')
    setReplaced(isPlaceholder(value) ? undefined : value)
  }
  if (typed !== undefined || isPlaceholder(value)) {
    return (
      <Input
        allowClear
        autoFocus={typed !== undefined}
        value={typed ?? (value as string)}
        placeholder="Such as ${env:NAME}"
        onFocus={() => typed === undefined && start()}
        onBlur={() => setTyped(undefined)}
        onChange={(event) => {
          setTyped(event.target.value)
          onChange(isPlaceholder(event.target.value) ? event.target.value : replaced)
        }}
      />
    )
  }
  if (componentDisabled) return children
  return (
    <Flex gap={4} align="center">
      <div style={{ flex: '1 1 0', minWidth: 0 }}>{children}</div>
      <Tooltip title="Read it from elsewhere, such as ${env:NAME}">
        <Button type="text" size="small" onClick={start} aria-label="Use a placeholder" style={{ opacity: 0.45, paddingInline: 4 }}>
          {'${ }'}
        </Button>
      </Tooltip>
    </Flex>
  )
}

/**
 * For a setting whose null means something of its own, such as not waiting; left out, it has its default.
 */
export function OrNone({ value, onChange, children }: OrPlaceholderProps) {
  return (
    <Flex gap={8} align="center">
      <div style={{ flex: '1 1 0', minWidth: 0 }}>{value === null ? <Input disabled value="None" /> : children}</div>
      <Checkbox checked={value === null} onChange={(event) => onChange(event.target.checked ? null : undefined)}>
        None
      </Checkbox>
    </Flex>
  )
}

interface SecretEditorProps {
  value: string | undefined
  onChange: (value: string | undefined) => void
  /**
   * False for the value of a map's entry, which is removed as a whole.
   */
  removable?: boolean
}

/**
 * A stored secret is not shown: it is kept unless another is typed, or it is removed.
 */
export function SecretEditor({ value, onChange, removable = true }: SecretEditorProps) {
  const [revealed, setRevealed] = useState(false)
  const [stored, setStored] = useState(value === SECRET_MASK)
  if (value === SECRET_MASK && !stored) setStored(true)
  return (
    <Space.Compact style={{ width: '100%' }}>
      <Input.Password
        autoComplete="new-password"
        value={value === SECRET_MASK ? '' : (value ?? '')}
        placeholder={value === SECRET_MASK ? 'Stored; type to replace it' : 'Not set'}
        visibilityToggle={{ visible: revealed || isPlaceholder(value), onVisibleChange: setRevealed }}
        onChange={(event) => onChange(event.target.value || (stored ? SECRET_MASK : undefined))}
      />
      {stored && removable && (
        <Tooltip title="Remove the stored value">
          <Button
            icon={<DeleteOutlined />}
            aria-label="Remove the stored value"
            onClick={() => {
              setStored(false)
              onChange(undefined)
            }}
          />
        </Tooltip>
      )}
    </Space.Compact>
  )
}

interface ListEditorProps {
  value: JsonValue[]
  onChange: (value: JsonValue[] | undefined) => void
  /**
   * What to choose from; another value can still be typed, such as a placeholder.
   */
  choices?: string[]
  numbers: boolean
}

export function ListEditor({ value, onChange, choices, numbers }: ListEditorProps) {
  return (
    <Select
      mode="tags"
      open={choices?.length ? undefined : false}
      value={value.map(String)}
      placeholder={choices ? (choices.length > 0 ? 'Not set' : 'The application registers none') : 'Type a value and press enter'}
      options={choices?.map((choice) => ({ value: choice, label: choice }))}
      onChange={(next: string[]) => onChange(next.length > 0 ? next.map((item) => (numbers && item.trim() !== '' && !Number.isNaN(Number(item)) ? Number(item) : item)) : undefined)}
    />
  )
}

export function ReferenceEditor({ value, choices, onChange }: { value?: string; choices: string[]; onChange: (value: string | undefined) => void }) {
  return (
    <Select
      allowClear
      showSearch
      value={value}
      placeholder={choices.length > 0 ? 'Not set' : 'The application registers none'}
      notFoundContent="The application registers none for this setting"
      onChange={(next) => onChange(next ?? undefined)}
      options={choices.map((choice) => ({ value: choice, label: choice }))}
    />
  )
}

/**
 * A boolean with no default is one whose unset value means something of its own, such as following the counterparty:
 * a switch would show it as false.
 */
export function UnsetBooleanEditor({ value, onChange }: { value?: boolean; onChange: (value: boolean | undefined) => void }) {
  return (
    <Radio.Group
      optionType="button"
      value={value === undefined ? '' : String(value)}
      onChange={(event) => onChange(event.target.value === '' ? undefined : event.target.value === 'true')}
      options={[{ value: '', label: 'Not set' }, { value: 'true', label: 'Yes' }, { value: 'false', label: 'No' }]}
    />
  )
}

interface DurationEditorProps {
  value?: string
  /**
   * What applies when it is left unset, as an ISO-8601 duration.
   */
  defaultValue?: string
  onChange: (value: string | undefined) => void
}

/**
 * Keeps the unit it is typed in, though 60 seconds is also a minute.
 */
export function DurationEditor({ value, defaultValue, onChange }: DurationEditorProps) {
  const [chosenUnit, setChosenUnit] = useState<DurationUnit>()
  const parsed = value ? parseDuration(value) : undefined
  if (value && !parsed) {
    return <Input allowClear value={value} onChange={(event) => onChange(event.target.value === '' ? undefined : event.target.value)} />
  }
  const unit: DurationUnit = chosenUnit ?? parsed?.unit ?? (defaultValue ? parseDuration(defaultValue)?.unit : undefined) ?? 's'
  const amountOf = (duration: string | undefined) => (duration ? durationIn(unit, duration) : undefined)
  const change = (amount: number | null | undefined, inUnit: DurationUnit) => {
    setChosenUnit(inUnit)
    onChange(amount === null || amount === undefined ? undefined : formatDuration(amount, inUnit))
  }
  return (
    <Space.Compact style={{ width: '100%' }}>
      <InputNumber
        style={{ width: '100%' }}
        min={0}
        value={amountOf(value)}
        placeholder={amountOf(defaultValue)?.toString()}
        onChange={(amount) => change(amount, unit)}
      />
      <Select
        style={{ width: 140 }}
        value={unit}
        onChange={(next: DurationUnit) => change(amountOf(value), next)}
        options={DURATION_UNITS.map((u) => ({ value: u.value, label: u.label }))}
      />
    </Space.Compact>
  )
}

const LOCAL_TIME_FORMATS = ['HH:mm:ss.SSS', 'HH:mm:ss', 'HH:mm']

/**
 * Writes the time picked as `HH:mm:ss`; a value with more precision than the picker shows is kept until another time
 * is picked.
 */
export function LocalTimeEditor({ value, placeholder, onChange }: { value?: string; placeholder?: string; onChange: (value: string | undefined) => void }) {
  const parsed = value ? dayjs(value.replace(/\.(\d{1,3})\d*$/, (_, millis: string) => `.${millis.padEnd(3, '0')}`), LOCAL_TIME_FORMATS, true) : undefined
  if (value && !parsed?.isValid()) {
    return <Input allowClear status="error" value={value} onChange={(event) => onChange(event.target.value === '' ? undefined : event.target.value)} />
  }
  return (
    <TimePicker
      style={{ width: '100%' }}
      format="HH:mm:ss"
      needConfirm={false}
      value={parsed}
      placeholder={placeholder}
      onChange={(time) => onChange(time ? time.format('HH:mm:ss') : undefined)}
    />
  )
}

const TIME_ZONES = Intl.supportedValuesOf('timeZone')

/**
 * The browser's IANA zones, plus the current value: Java also knows ids such as GMT or EST.
 */
export function TimeZoneEditor({ value, placeholder, onChange }: { value?: string; placeholder?: string; onChange: (value: string | undefined) => void }) {
  const zones = value && !TIME_ZONES.includes(value) ? [value, ...TIME_ZONES] : TIME_ZONES
  return (
    <Select
      allowClear
      showSearch
      value={value}
      placeholder={placeholder ?? 'The engine\'s own zone'}
      onChange={(next) => onChange(next ?? undefined)}
      options={zones.map((zone) => ({ value: zone, label: zone }))}
    />
  )
}
