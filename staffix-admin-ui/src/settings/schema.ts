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
import { durationLabel, durationSeconds } from './duration'

/**
 * What a setting can be set to: an enum's value, or the name of an object of the application, which may tell what it is.
 */
export interface Choice {
  name: string
  description?: string
}

/**
 * The subset of JSON Schema an engine's schemas use, of session settings and of components, with staffix's own keywords.
 */
export interface JsonSchema {
  $ref?: string
  $defs?: Record<string, JsonSchema>
  type?: string
  format?: string
  pattern?: string
  minLength?: number
  maxLength?: number
  minimum?: number
  maximum?: number
  exclusiveMinimum?: number
  minItems?: number
  writeOnly?: boolean
  anyOf?: JsonSchema[]
  enum?: string[]
  description?: string
  default?: unknown
  const?: JsonValue
  properties?: Record<string, JsonSchema>
  required?: string[]
  items?: JsonSchema
  additionalProperties?: JsonSchema | boolean
  propertyNames?: JsonSchema
  /**
   * Null is a value of its own, unlike a setting left out.
   */
  'x-staffix-nullable'?: boolean
  /**
   * The setting holds another component of this kind: its type, with that type's own settings beside it.
   */
  'x-staffix-kind'?: string
  /**
   * The setting names an object of the application, one of these.
   */
  'x-staffix-objects'?: Choice[]
  /**
   * The class of the object named.
   */
  'x-staffix-ref'?: string
  /**
   * Bounds of a duration.
   */
  'x-staffix-minimum'?: string
  'x-staffix-exclusiveMinimum'?: string
  'x-staffix-powerOfTwo'?: boolean
  /**
   * What a component's schema says of the component itself.
   */
  'x-staffix'?: {
    guide?: ComponentGuide
    jvmFlags?: string[]
    /**
     * The setting holding the component whose instance id a wrapper takes as its own.
     */
    instanceIdFrom?: string
  }
}

export interface ComponentGuide {
  summary: string
  behaviour?: string[]
  production?: string[]
  failures?: { symptom: string; fix: string }[]
}

/**
 * The schema of a type of component, for a setting holding one: undefined until loaded, null for a type that does not
 * describe itself.
 */
export type SchemaOf = (type: string) => JsonSchema | null | undefined

export type JsonValue = string | number | boolean | null | JsonValue[] | { [key: string]: JsonValue }
export type JsonObject = { [key: string]: JsonValue }

/**
 * Whether the engine reads the value from elsewhere, such as an environment variable: any setting may hold a `${...}`,
 * whatever its type, though the schema does not say so.
 */
export function isPlaceholder(value: JsonValue | undefined): value is string {
  return typeof value === 'string' && value.includes('${')
}

/**
 * Equal whatever the order of their keys, which an edited document need not keep.
 */
export function sameJson(a: JsonValue | undefined, b: JsonValue | undefined): boolean {
  return JSON.stringify(a, sortedKeys) === JSON.stringify(b, sortedKeys)
}

function sortedKeys(_key: string, value: unknown) {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) return value
  return Object.fromEntries(Object.entries(value).sort(([a], [b]) => a.localeCompare(b)))
}

export type FieldKind = 'object' | 'component' | 'objectList' | 'map' | 'list' | 'reference' | 'enum' | 'boolean' | 'integer' | 'number' | 'duration' | 'localTime' | 'timeZone' | 'string'

/**
 * The node with its reference followed, what stands beside the reference winning, and without its null alternative.
 */
export function resolve(node: JsonSchema, root: JsonSchema): JsonSchema {
  const { $ref, ...own } = node
  const resolved = $ref ? { ...root.$defs?.[$ref.substring($ref.lastIndexOf('/') + 1)], ...own } : node
  if (!resolved['x-staffix-nullable'] || !resolved.anyOf) return resolved
  const { anyOf, ...rest } = resolved
  return { ...anyOf.find((alternative) => alternative.type !== 'null'), ...rest }
}

export function kindOf(node: JsonSchema, root: JsonSchema): FieldKind {
  if (node['x-staffix-kind']) return 'component'
  if (node['x-staffix-objects']) return 'reference'
  if (node.enum) return 'enum'
  switch (node.type) {
    case 'object':
      return node.properties ? 'object' : 'map'
    case 'array':
      return isStructured(itemsOf(node, root), root) ? 'objectList' : 'list'
    case 'boolean':
      return 'boolean'
    case 'integer':
      return 'integer'
    case 'number':
      return 'number'
    default:
      if (node.format === 'duration') return 'duration'
      if (node.format === 'time-zone') return 'timeZone'
      return node.format === 'local-time' ? 'localTime' : 'string'
  }
}

/**
 * The simple name of the class of object a setting, or each of its items, names: `Consumer<MeterRegistry>`.
 */
export function referencedType(node: JsonSchema): string {
  return (node['x-staffix-ref'] ?? node.items?.['x-staffix-ref'] ?? 'object').replace(/(\w+\.)+/g, '')
}

export function itemsOf(list: JsonSchema, root: JsonSchema): JsonSchema {
  return resolve(list.items ?? {}, root)
}

/**
 * What a map's names lead to.
 */
export function valuesOf(map: JsonSchema, root: JsonSchema): JsonSchema {
  return typeof map.additionalProperties === 'object' ? resolve(map.additionalProperties, root) : {}
}

/**
 * Whether it has fields of its own, which a section shows better than a field does.
 */
export function isStructured(node: JsonSchema, root: JsonSchema): boolean {
  const kind = kindOf(node, root)
  return ['object', 'component', 'objectList'].includes(kind) || (kind === 'map' && isStructured(valuesOf(node, root), root))
}

export function isObject(value: JsonValue | undefined): value is JsonObject {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
}

/**
 * A value set in the application's code, which the engine only names by its class.
 */
export function isCode(value: JsonValue | undefined): value is { javaType: string } {
  return isObject(value) && typeof value.javaType === 'string' && Object.keys(value).length === 1
}

export function codeName({ javaType }: { javaType: string }): string {
  return javaType.substring(javaType.lastIndexOf('.') + 1)
}

/**
 * Names a rule cannot phrase: FIX field names operators know as written, and words the rule would split.
 */
const LABELS: Record<string, string> = {
  fixTSession: 'FIXT session',
  heartBeatInterval: 'Heartbeat interval',
  senderCompID: 'SenderCompID',
  senderSubID: 'SenderSubID',
  senderLocationID: 'SenderLocationID',
  targetCompID: 'TargetCompID',
  targetSubID: 'TargetSubID',
  targetLocationID: 'TargetLocationID',
  advertiseMsgTypeGrpOnLogon: 'Advertise MsgTypeGrp on logon',
  enabledLogonNextExpectedMsgSeqNum: 'NextExpectedMsgSeqNum on logon',
  resetSeqNumOnLogon: 'Reset sequence numbers on logon',
  probeTestReqIdPrefix: 'Probe TestReqID prefix',
  expectedDeliverToCompIds: 'Expected DeliverToCompIDs',
  expectedOnBehalfOfCompIds: 'Expected OnBehalfOfCompIDs',
  validateCompId: 'Validate CompIDs',
  validateBeginString: 'Validate BeginString',
  nonStopSchedules: 'Non-stop schedules',
}

const WORDS: Record<string, string> = {
  id: 'ID',
  ids: 'IDs',
  fix: 'FIX',
  rtt: 'RTT',
  cod: 'COD',
  ema: 'EMA',
  otlp: 'OTLP',
  http: 'HTTP',
  grpc: 'gRPC',
  url: 'URL',
  urls: 'URLs',
  ssl: 'SSL',
  w3c: 'W3C',
  api: 'API',
  tls: 'TLS',
  jdbc: 'JDBC',
  mac: 'MAC',
}

/**
 * `logInOrOutResponseTimeout` reads as "Log in or out response timeout"; abbreviations stay capitals.
 */
export function humanize(name: string): string {
  if (LABELS[name]) return LABELS[name]
  const words = name.replace(/([a-z0-9])([A-Z])/g, '$1 $2').replace(/([A-Z]+)([A-Z][a-z])/g, '$1 $2').toLowerCase().split(' ')
  const label = words.map((word) => WORDS[word] ?? word).join(' ')
  return words[0]! in WORDS ? label : label.charAt(0).toUpperCase() + label.slice(1)
}

export function getAt(value: JsonValue | undefined, path: string[]): JsonValue | undefined {
  return path.reduce<JsonValue | undefined>(
    (current, key) => (isObject(current) ? current[key] : undefined),
    value,
  )
}

/**
 * A copy of `value` with `path` set; undefined removes it, so the engine applies its default.
 */
export function setAt(value: JsonObject, path: string[], next: JsonValue | undefined): JsonObject {
  const [key, ...rest] = path
  const copy: JsonObject = { ...value }
  if (rest.length === 0) {
    if (next === undefined) delete copy[key!]
    else copy[key!] = next
    return copy
  }
  const child = value[key!]
  copy[key!] = setAt(isObject(child) ? child : {}, rest, next)
  return copy
}

/**
 * The fields a document may set: one the schema fixes with `const`, such as its schema version, is not a choice.
 */
export function editableProperties(node: JsonSchema): [string, JsonSchema][] {
  return Object.entries(node.properties ?? {}).filter(([, child]) => child.const === undefined)
}

/**
 * `value` with the top-level fields the schema fixes, which the form does not show, set as the engine requires.
 */
export function withConstants(root: JsonSchema, value: JsonObject): JsonObject {
  const fixed = Object.entries(root.properties ?? {}).flatMap(([name, node]) => (node.const === undefined ? [] : [[name, node.const]]))
  return { ...value, ...Object.fromEntries(fixed) }
}

/**
 * How the engine shows a secret's value; sent back unchanged, the engine keeps the value it has.
 */
export const SECRET_MASK = '******'

const COMPLETE_PLACEHOLDER = /\$\{[^}]+}/

/**
 * What the schema refuses in a field's value, for its editor to show; the entries of a list or a map included, but not the
 * fields of an object, which have editors of their own. A required value left empty is not one: see `problems`.
 */
export function problemOf(node: JsonSchema, root: JsonSchema, value: JsonValue | undefined): string | undefined {
  if (value === undefined || value === null || value === SECRET_MASK || isCode(value)) return undefined
  const kind = kindOf(node, root)
  const text = typeof value === 'string' ? value : undefined
  if (kind === 'list') return listProblem(node, root, value)
  if (kind === 'map') return isObject(value) ? mapProblem(node, root, value) : undefined
  if (isPlaceholder(value)) return kind === 'string' || COMPLETE_PLACEHOLDER.test(value) ? undefined : 'the placeholder is incomplete'
  if (kind === 'integer' || kind === 'number') return typeof value === 'number' ? numberProblem(node, value) : 'not a number'
  if (text === undefined) return undefined
  if (kind === 'reference' && !node['x-staffix-objects']!.some((object) => object.name === text)) return `no ${referencedType(node)} named '${text}' is available`
  if (node.maxLength !== undefined && text.length > node.maxLength) return `at most ${counted(node.maxLength, 'character')}`
  if (node.minLength !== undefined && text.length < node.minLength) return `at least ${counted(node.minLength, 'character')}`
  if (node.pattern && !new RegExp(node.pattern).test(text)) return 'not a valid value'
  return kind === 'duration' ? durationProblem(node, text) : undefined
}

function listProblem(node: JsonSchema, root: JsonSchema, value: JsonValue): string | undefined {
  if (!Array.isArray(value)) return undefined
  if (node.minItems !== undefined && value.length < node.minItems) return `at least ${counted(node.minItems, 'entry', 'entries')}`
  const items = itemsOf(node, root)
  return value.map((item) => [item, problemOf(items, root, item)] as const).flatMap(([item, problem]) => (problem ? [`${String(item)}: ${problem}`] : []))[0]
}

function mapProblem(node: JsonSchema, root: JsonSchema, value: JsonObject): string | undefined {
  const values = valuesOf(node, root)
  return Object.entries(value).flatMap(([name, entry]) => {
    if (name === '') return ['an entry has no name']
    if (isStructured(values, root)) return []
    const problem = entry === null ? 'a value is needed' : problemOf(values, root, entry)
    return problem ? [`${name}: ${problem}`] : []
  })[0]
}

function numberProblem(node: JsonSchema, value: number): string | undefined {
  if (node.type === 'integer' && !Number.isInteger(value)) return 'not a whole number'
  if (node.minimum !== undefined && value < node.minimum) return `at least ${node.minimum}`
  if (node.exclusiveMinimum !== undefined && value <= node.exclusiveMinimum) return `more than ${node.exclusiveMinimum}`
  if (node.maximum !== undefined && value > node.maximum) return `at most ${node.maximum}`
  if (node['x-staffix-powerOfTwo'] && (value & (value - 1)) !== 0) return 'a power of two, such as 512 or 1024'
  return undefined
}

function durationProblem(node: JsonSchema, value: string): string | undefined {
  const seconds = durationSeconds(value)
  const atLeast = node['x-staffix-minimum']
  const moreThan = node['x-staffix-exclusiveMinimum']
  if (seconds === undefined) return undefined
  if (atLeast && seconds < durationSeconds(atLeast)!) return `at least ${durationLabel(atLeast)}`
  if (moreThan && seconds <= durationSeconds(moreThan)!) return `more than ${durationLabel(moreThan)}`
  return undefined
}

function counted(count: number, one: string, many = `${one}s`): string {
  return `${count} ${count === 1 ? one : many}`
}

/**
 * Each problem as `path: message`: the required fields left empty and the values the schema refuses. The engine checks
 * the rest.
 */
export function problems(root: JsonSchema, value: JsonObject, schemaOf: SchemaOf = () => undefined): string[] {
  const found: string[] = []
  const walk = (node: JsonSchema, within: JsonSchema, current: JsonValue | undefined, path: string) => {
    const schema = resolve(node, within)
    const kind = kindOf(schema, within)
    if (schema.writeOnly && current === SECRET_MASK && path.includes('[')) {
      found.push(`${path}: type it again, the engine cannot tell which entry of a list a stored secret belongs to`)
    } else if (kind === 'object') {
      walkFields(schema, within, current, path)
    } else if (kind === 'component') {
      const type = isObject(current) ? current.type : undefined
      const component = typeof type === 'string' ? schemaOf(type) : undefined
      if (current !== undefined && type === undefined) found.push(`${at(path, 'type')}: required`)
      if (component) walkFields(component, component, current, path)
    } else if (kind === 'objectList' && Array.isArray(current)) {
      const problem = listProblem(schema, within, current)
      if (problem) found.push(`${path}: ${problem}`)
      current.forEach((item, i) => walk(schema.items!, within, item, `${path}[${i}]`))
    } else {
      const problem = problemOf(schema, within, current)
      if (problem) found.push(`${path}: ${problem}`)
      if (kind === 'map' && isObject(current)) {
        const values = schema.additionalProperties
        Object.entries(current).forEach(([name, entry]) => {
          if (typeof values === 'object' && (isStructured(resolve(values, within), within) || values.writeOnly)) walk(values, within, entry, at(path, name))
        })
      }
    }
  }
  const walkFields = (schema: JsonSchema, within: JsonSchema, current: JsonValue | undefined, path: string) => {
    const object = isObject(current) ? current : undefined
    editableProperties(schema).forEach(([name, child]) => {
      const childValue = object?.[name]
      const missing = schema.required?.includes(name) && (childValue === undefined || childValue === null || childValue === '')
      if (missing && resolve(child, within).required && kindOf(resolve(child, within), within) === 'object') {
        walk(child, within, {}, at(path, name))
      } else if (missing) {
        if (object || !path) found.push(`${at(path, name)}: required`)
      } else {
        walk(child, within, childValue, at(path, name))
      }
    })
  }
  walkFields(root, root, value, '')
  return found
}

function at(path: string, name: string): string {
  return path ? `${path}.${name}` : name
}
