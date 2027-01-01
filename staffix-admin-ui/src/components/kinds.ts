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
import { isObject, type JsonObject, type JsonValue } from '../settings/json'
import type { SchemaOf } from '../settings/schema'

/**
 * The kinds an engine's components come in, as staffix's `GET components` keys them, with what an engine without one
 * does; a kind this console does not know is shown under its key.
 */
const KINDS: Record<string, { label: string; none: string; changeable?: ChangeableKind }> = {
  applicationFactories: { label: 'Application factories', none: 'None' },
  sessionsSettingsStores: { label: 'Session settings stores', none: 'None' },
  messagesStores: { label: 'Message stores', none: 'None', changeable: 'messages-store' },
  messagesLoggers: { label: 'Messages loggers', none: 'None: messages are not logged', changeable: 'messages-logger' },
  messagesPipelines: { label: 'Messages pipelines', none: 'None: sessions store and log on their own thread', changeable: 'messages-pipeline' },
  alertsPublishers: { label: 'Alerts publishers', none: 'None: alerts are evaluated but published nowhere', changeable: 'alerts-publisher' },
  sessionsPlugins: { label: 'Session plugins', none: 'None', changeable: 'session-plugin' },
  adminApiExporters: { label: 'Admin API', none: 'None' },
  highAvailability: { label: 'High availability', none: 'None' },
  componentsStores: { label: 'Components stores', none: 'None' },
}

/**
 * The kinds that can change while an engine runs, as its API names them.
 */
export type ChangeableKind = 'messages-store' | 'messages-logger' | 'messages-pipeline' | 'alerts-publisher' | 'session-plugin'

export interface ComponentKind {
  key: string
  label: string
  none: string
  changeable?: ChangeableKind
  components: JsonObject[]
}

export function kindsOf(components: Record<string, JsonObject[]>): ComponentKind[] {
  const known = Object.keys(KINDS).filter((key) => key in components)
  const others = Object.keys(components).filter((key) => !(key in KINDS))
  return [...known, ...others].map((key) => ({ key, ...(KINDS[key] ?? { label: key, none: 'None' }), components: components[key]! }))
}

/**
 * Where the document holds the component's instance id: a wrapper has that of the component it wraps.
 */
export function instanceIdPath(document: JsonObject, schemaOf: SchemaOf): string[] {
  const wrapping = typeof document.type === 'string' ? schemaOf(document.type)?.['x-staffix']?.instanceIdFrom : undefined
  if (!wrapping) return ['instanceId']
  const wrapped = document[wrapping]
  return [wrapping, ...(isObject(wrapped) ? instanceIdPath(wrapped, schemaOf) : ['instanceId'])]
}

export interface SessionName {
  group: string
  name: string
}

/**
 * A component's settings apart from what the engine says of it, which it only knows for the kinds that can change while
 * it runs.
 */
export interface DescribedComponent {
  settings: JsonObject
  componentsStore?: string
  /**
   * For a components store: whether it keeps changes when the engine restarts.
   */
  persistent?: boolean
  /**
   * What sessions name a session plugin by, with its instance id.
   */
  pluginTypes?: string[]
  usedBy?: SessionName[]
  usedByHighAvailability: boolean
}

export function describe({ componentsStore, persistent, pluginTypes, usedBy, usedByHighAvailability, ...settings }: JsonObject): DescribedComponent {
  return {
    settings,
    componentsStore: componentsStore as string | undefined,
    persistent: persistent as boolean | undefined,
    pluginTypes: pluginTypes as string[] | undefined,
    usedBy: usedBy as SessionName[] | undefined,
    usedByHighAvailability: usedByHighAvailability === true,
  }
}

/**
 * A component's type and those of the components it wraps, outermost first.
 */
export function typeChain(settings: JsonObject): string[] {
  const wrapped = Object.values(settings).filter(isComponent).flatMap(typeChain)
  return [typeName(String(settings.type ?? 'unknown')), ...wrapped]
}

export function typeName(settingsClass: string): string {
  return settingsClass.replace(/^.*\$/, '').replace(/Settings$/, '')
}

function isComponent(value: JsonValue): value is JsonObject {
  return isObject(value) && typeof value.type === 'string'
}
