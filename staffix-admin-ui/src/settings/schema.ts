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
import { isObject, type JsonValue, type JsonObject } from './json'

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
  multipleOf?: number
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

/**
 * Whether the engine reads the value from elsewhere, such as an environment variable: any setting may hold a `${...}`,
 * whatever its type, though the schema does not say so.
 */
export function isPlaceholder(value: JsonValue | undefined): value is string {
  return typeof value === 'string' && value.includes('${')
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
 * The empty list or map, for a setting that has entries by default: left out, it would have those.
 */
export function emptyOf(node: JsonSchema): JsonValue | undefined {
  const hasEntries = isObject(node.default as JsonValue) || Array.isArray(node.default)
  if (!hasEntries || Object.keys(node.default as object).length === 0 || node.minItems) return undefined
  return Array.isArray(node.default) ? [] : {}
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
