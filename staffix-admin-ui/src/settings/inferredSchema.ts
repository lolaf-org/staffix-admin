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
import { parseDuration } from './duration'
import { isObject, type JsonObject, type JsonValue } from './json'
import { isCode, type JsonSchema } from './schema'

const SETTING_NAME = /^[a-z][A-Za-z0-9]*$/

/**
 * What the values of a component that does not describe its settings tell of them, enough to show them in a form but not
 * to edit them. All are required, so that none is said to be optional.
 */
function inferSchema(settings: JsonObject): JsonSchema {
  const properties = Object.entries(settings).filter(([name]) => name !== 'type')
  return {
    type: 'object',
    properties: Object.fromEntries(properties.map(([name, value]) => [name, infer(value)])),
    required: properties.map(([name]) => name),
  }
}

/**
 * A read-only component's schema with the settings it leaves out, which only code can set.
 */
export function withUndescribed(schema: JsonSchema, settings: JsonObject): JsonSchema {
  const left = inferSchema(Object.fromEntries(Object.entries(settings).filter(([name]) => !(name in (schema.properties ?? {})))))
  return { ...schema, properties: { ...schema.properties, ...left.properties }, required: [...(schema.required ?? []), ...left.required!] }
}

/**
 * A schema without the settings the engine does not send, such as the components a memory components store was built
 * with: shown empty, they would read as not set.
 */
export function withoutUnsent(schema: JsonSchema, settings: JsonObject): JsonSchema {
  return { ...schema, properties: Object.fromEntries(Object.entries(schema.properties ?? {}).filter(([name]) => name in settings)) }
}

function infer(value: JsonValue): JsonSchema {
  if (value === null) return {}
  if (isCode(value)) return { 'x-staffix-objects': [] }
  if (Array.isArray(value)) return { type: 'array', items: inferItems(value) }
  if (isObject(value)) return inferObject(value)
  if (typeof value === 'string') return parseDuration(value) ? { type: 'string', format: 'duration' } : { type: 'string' }
  return { type: typeof value }
}

function inferItems(items: JsonValue[]): JsonSchema {
  const objects = items.filter((item) => isObject(item) && !isCode(item)) as JsonObject[]
  if (objects.length === 0) return items.length > 0 ? infer(items[0]!) : {}
  const known = objects.flatMap(Object.entries).filter(([, value]) => value !== null)
  return infer({ ...Object.assign({}, ...objects), ...Object.fromEntries(known) })
}

/**
 * A map's names, such as those of HTTP headers, are told from settings by their case only.
 */
function inferObject(value: JsonObject): JsonSchema {
  if (typeof value.type === 'string') return { type: 'object', 'x-staffix-kind': 'component', properties: { type: { enum: [value.type] } } }
  const names = Object.keys(value)
  if (names.length > 0 && names.every((name) => SETTING_NAME.test(name))) return inferSchema(value)
  return { type: 'object', additionalProperties: names.length > 0 ? infer(value[names[0]!]!) : {} }
}
