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
import { LockOutlined } from '@ant-design/icons'
import { Descriptions, Flex, Tag, Tooltip, Typography } from 'antd'
import { durationLabel } from '../settings/duration'
import { isPlaceholder, type JsonObject, type JsonValue } from '../settings/schema'
import { isObject } from './kinds'

/**
 * What staffix sends for a secret that is set; one that is not set is null.
 */
const SECRET_MASK = '******'
const DURATION = /^-?PT?\d/

/**
 * A component's settings under the names its configuration gives them, plain values first. The names are left as they
 * are: a map's keys, such as header names, cannot be told from settings.
 */
export function SettingsView({ settings }: { settings: JsonObject }) {
  const entries = Object.entries(settings)
  const nested = entries.filter(([, value]) => isGroup(value))
  const plain = entries.filter(([, value]) => !isGroup(value))
  return (
    <Flex vertical gap={12}>
      {plain.length > 0 && (
        <Descriptions
          size="small"
          bordered
          column={{ xs: 1, lg: 2 }}
          items={plain.map(([name, value]) => ({ key: name, label: name, children: <Value value={value} /> }))}
        />
      )}
      {nested.map(([name, value]) => (
        <div key={name} role="group" aria-label={name}>
          <Typography.Text strong>{name}</Typography.Text>
          <div style={{ marginTop: 6, paddingLeft: 16 }}>
            <SettingsView settings={value as JsonObject} />
          </div>
        </div>
      ))}
    </Flex>
  )
}

function isGroup(value: JsonValue): boolean {
  return isObject(value) && !isCode(value) && Object.keys(value).length > 0
}

/**
 * A value set in code, which staffix only names by its class.
 */
function isCode(value: JsonObject): boolean {
  return typeof value.javaType === 'string' && Object.keys(value).length === 1
}

function Value({ value }: { value: JsonValue }) {
  if (value === null) return <Typography.Text type="secondary">not set</Typography.Text>
  if (value === SECRET_MASK) return <Tag icon={<LockOutlined />}>secret</Tag>
  if (typeof value === 'boolean') return value ? 'yes' : 'no'
  if (typeof value === 'string') return <Text value={value} />
  if (typeof value === 'number') return String(value)
  if (Array.isArray(value)) {
    if (value.length === 0) return <Typography.Text type="secondary">none</Typography.Text>
    return (
      <Flex wrap gap={4}>
        {value.map((element, index) => (isObject(element) && !isCode(element)
          ? <SettingsView key={index} settings={element} />
          : <Tag key={index}><Value value={element} /></Tag>))}
      </Flex>
    )
  }
  if (isCode(value)) {
    const className = String(value.javaType)
    return (
      <Tooltip title={`Set in code: ${className}`}>
        <Typography.Text code>{className.substring(className.lastIndexOf('.') + 1)}</Typography.Text>
      </Tooltip>
    )
  }
  return <Typography.Text type="secondary">none</Typography.Text>
}

function Text({ value }: { value: string }) {
  if (value === '') return <Typography.Text type="secondary">empty</Typography.Text>
  if (isPlaceholder(value)) return <Typography.Text code style={{ overflowWrap: 'anywhere' }}>{value}</Typography.Text>
  if (DURATION.test(value)) return <Tooltip title={value}><span>{durationLabel(value)}</span></Tooltip>
  return <span style={{ overflowWrap: 'anywhere' }}>{value}</span>
}
