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
import { isObject, type JsonObject, type JsonValue } from '../settings/schema'

/**
 * The kinds an engine's components come in, as staffix's `GET components` keys them, with what an engine without one
 * does; a kind this console does not know is shown under its key.
 */
const KINDS: Record<string, { label: string; none: string }> = {
  applicationFactories: { label: 'Application factories', none: 'None' },
  sessionsSettingsStores: { label: 'Session settings stores', none: 'None' },
  messagesStores: { label: 'Message stores', none: 'None' },
  messagesLoggers: { label: 'Messages loggers', none: 'None: messages are not logged' },
  messagesPipelines: { label: 'Messages pipelines', none: 'None: sessions store and log on their own thread' },
  alertsPublishers: { label: 'Alerts publishers', none: 'None: alerts are evaluated but published nowhere' },
  sessionsPlugins: { label: 'Session plugins', none: 'None' },
  adminApiExporters: { label: 'Admin API', none: 'None' },
  highAvailability: { label: 'High availability', none: 'None' },
  componentsStores: { label: 'Components stores', none: 'None' },
}

export interface ComponentKind {
  key: string
  label: string
  none: string
  components: JsonObject[]
}

export function kindsOf(components: Record<string, JsonObject[]>): ComponentKind[] {
  const known = Object.keys(KINDS).filter((key) => key in components)
  const others = Object.keys(components).filter((key) => !(key in KINDS))
  return [...known, ...others].map((key) => ({ key, ...(KINDS[key] ?? { label: key, none: 'None' }), components: components[key]! }))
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
  usedBy?: SessionName[]
  usedByHighAvailability: boolean
}

export function describe({ componentsStore, usedBy, usedByHighAvailability, ...settings }: JsonObject): DescribedComponent {
  return {
    settings,
    componentsStore: componentsStore as string | undefined,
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
