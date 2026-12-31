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
import { isObject, type JsonObject, type JsonValue } from './json'
import {
  editableProperties,
  isCode,
  isPlaceholder,
  isStructured,
  itemsOf,
  kindOf,
  referencedType,
  resolve,
  SECRET_MASK,
  valuesOf,
  type JsonSchema,
  type SchemaOf,
} from './schema'

/**
 * Ends the key of a map's entry whose name another has, so that the document keeps both until one is renamed.
 */
const TAKEN = '\u0000'

export function takenKey(name: string): string {
  return name + TAKEN
}

export function nameOf(key: string): string {
  return key.endsWith(TAKEN) ? key.slice(0, -TAKEN.length) : key
}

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
    if (nameOf(name) !== name) return [`another entry is named '${nameOf(name)}'`]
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
  if (node.multipleOf !== undefined && value % node.multipleOf !== 0) return `a multiple of ${node.multipleOf}`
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
          if (typeof values === 'object' && (isStructured(resolve(values, within), within) || values.writeOnly)) walk(values, within, entry, at(path, nameOf(name)))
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
