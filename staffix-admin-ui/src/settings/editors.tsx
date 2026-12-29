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
import { Button, Checkbox, ConfigProvider, Flex, Input, InputNumber, Radio, Select, Space, TimePicker, Tooltip, Typography, type SelectProps } from 'antd'
import { DeleteOutlined } from '@ant-design/icons'
import { useState, type CSSProperties, type ReactNode } from 'react'
import dayjs from 'dayjs'
import customParseFormat from 'dayjs/plugin/customParseFormat'
import { DURATION_UNITS, durationIn, type DurationUnit, formatDuration, parseDuration } from './duration'
import { sameJson, type JsonValue } from './json'
import { SECRET_MASK, codeName, isCode, isPlaceholder, type Choice } from './schema'

dayjs.extend(customParseFormat)

interface OrNoneProps {
  value: JsonValue | undefined
  onChange: (value: JsonValue | undefined) => void
  /**
   * The setting's own editor.
   */
  children: ReactNode
}

interface OrPlaceholderProps extends OrNoneProps {
  /**
   * In a row with no label above it, whose space the button would take.
   */
  unlabelled?: boolean
}

const IN_LABEL_ROW: CSSProperties = { position: 'absolute', right: 0, bottom: '100%', height: 30, paddingBottom: 8 }

/**
 * Lets any setting hold a `${...}` in place of a value of its type. Text that is not one is not kept: the setting goes
 * back to the value it had. The button only shows on the field in use, as nearly every field of a form has one.
 */
export function OrPlaceholder({ value, onChange, unlabelled, children }: OrPlaceholderProps) {
  const [typed, setTyped] = useState<string>()
  const [replaced, setReplaced] = useState<JsonValue>()
  const [hovered, setHovered] = useState(false)
  const [focused, setFocused] = useState(false)
  const { componentDisabled } = ConfigProvider.useConfig()
  const start = () => {
    setTyped(isPlaceholder(value) ? value : '')
    setReplaced(isPlaceholder(value) ? undefined : value)
    setHovered(false)
    setFocused(false)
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
    <Flex
      gap={4}
      align="center"
      style={{ position: 'relative' }}
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
      onFocus={() => setFocused(true)}
      onBlur={() => setFocused(false)}
    >
      <div style={{ flex: '1 1 0', minWidth: 0 }}>{children}</div>
      <Tooltip title="Read it from elsewhere, such as ${env:SAMPLE_VAR} or ${sysprop:SAMPLE_SYS_PROP}">
        <Button
          type="link"
          size="small"
          onClick={start}
          aria-label="Use a placeholder"
          style={{ opacity: hovered || focused ? 1 : 0, paddingInline: 4, fontSize: 12, ...(unlabelled ? {} : IN_LABEL_ROW) }}
        >
          {unlabelled ? '${ }' : 'Use a placeholder'}
        </Button>
      </Tooltip>
    </Flex>
  )
}

/**
 * For a setting whose null, or whose empty list or map, means something of its own, such as not waiting; left out, it has
 * its default.
 */
export function OrNone({ value, none = null, onChange, children }: OrNoneProps & { none?: JsonValue }) {
  return (
    <Flex gap={8} align="center">
      <div style={{ flex: '1 1 0', minWidth: 0 }}>{value === null ? <Input disabled value="None" /> : children}</div>
      <Checkbox checked={sameJson(value, none)} onChange={(event) => onChange(event.target.checked ? none : undefined)}>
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

/**
 * Shows what no form can edit.
 */
export function CodeValue({ value }: { value: { javaType: string } }) {
  return (
    <Tooltip title={`Set in code: ${value.javaType}`}>
      <Input disabled value={codeName(value)} />
    </Tooltip>
  )
}

interface ListEditorProps {
  value: JsonValue[]
  onChange: (value: JsonValue[] | undefined) => void
  /**
   * What to choose from; only a placeholder can be typed beside them.
   */
  choices?: Choice[]
  /**
   * The type of the objects it names, when it does.
   */
  objectsType?: string
  numbers: boolean
}

export function ListEditor({ value, onChange, choices, objectsType, numbers }: ListEditorProps) {
  const { componentDisabled } = ConfigProvider.useConfig()
  const [searched, setSearched] = useState('')
  const noneOf = !componentDisabled && !choices?.length ? objectsType : undefined
  return (
    <Select
      mode={choices && !searched.startsWith('$') ? 'multiple' : 'tags'}
      open={choices?.length || noneOf ? undefined : false}
      value={value.map((item) => (isCode(item) ? codeName(item) : String(item)))}
      placeholder={noneOf ? `No ${noneOf} available` : componentDisabled || choices ? 'Not set' : 'Type a value and press enter'}
      notFoundContent={noneOf && <ProvidingObjects type={noneOf} />}
      {...choicesOf(choices ?? [], setSearched)}
      onChange={(next: string[]) => onChange(next.length > 0 ? next.map((item) => (numbers && item.trim() !== '' && !Number.isNaN(Number(item)) ? Number(item) : item)) : undefined)}
    />
  )
}

interface ReferenceEditorProps {
  value?: string
  choices: Choice[]
  /**
   * The type of the object it names.
   */
  type: string
  required?: boolean
  onChange: (value: string | undefined) => void
}

export function ReferenceEditor({ value, choices, type, required, onChange }: ReferenceEditorProps) {
  const { componentDisabled } = ConfigProvider.useConfig()
  const available = componentDisabled || choices.length > 0
  return (
    <Select
      allowClear
      value={value}
      placeholder={!available ? `No ${type} available` : required ? `Choose ${withArticle(type)}` : 'Not set'}
      notFoundContent={available ? undefined : <ProvidingObjects type={type} />}
      onChange={(next) => onChange(next ?? undefined)}
      {...choicesOf(choices)}
    />
  )
}

/**
 * Shows what each choice is with its name beside it, which is what the document holds, and finds it by either.
 */
function choicesOf(choices: Choice[], onSearch?: (searched: string) => void): Pick<SelectProps, 'options' | 'optionRender' | 'showSearch'> {
  return {
    options: choices.map(({ name, description }) => ({ value: name, label: description ? `${description} (${name})` : name, description })),
    optionRender: ({ value, label, data }) => data.description
      ? <Flex vertical>{data.description}<Typography.Text type="secondary" style={{ fontSize: 12 }}>{value}</Typography.Text></Flex>
      : label,
    showSearch: { optionFilterProp: 'label', onSearch },
  }
}

/**
 * How to have something to choose from.
 */
function ProvidingObjects({ type }: { type: string }) {
  return (
    <Typography.Text type="secondary" style={{ whiteSpace: 'normal' }}>
      The application has to provide one for this component in its code: register {withArticle(type)} on the engine under a name, or declare a bean
      in Spring Boot, then restart it.{' '}
      <a href="https://staffix.lolaf.org/getting-started/#objects-of-your-application" target="_blank" rel="noreferrer" onMouseDown={(event) => event.stopPropagation()}>How to</a>
    </Typography.Text>
  )
}

function withArticle(type: string): string {
  return `${/^[AEIOU]/.test(type) ? 'an' : 'a'} ${type}`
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
