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
import { Alert } from 'antd'
import { isObject, sameJson, type JsonObject, type JsonValue } from './json'
import { isPlaceholder } from './schema'

interface Props {
  stored: JsonObject
  current: JsonObject
}

/**
 * Tells which settings stop being read from elsewhere, such as from an environment variable, once these are saved.
 */
export function PlaceholdersWarning({ stored, current }: Props) {
  const dropped = droppedPlaceholders(stored, current)
  if (dropped.length === 0) return null
  return (
    <Alert
      type="warning"
      title="Once saved, these settings no longer follow their placeholder"
      description={
        <>
          The value typed applies instead, or the default if there is none, whatever the environment variable or property says.
          Only a value equal to what the placeholder resolves to keeps the placeholder.
          <ul style={{ margin: 0, paddingLeft: 20 }}>
            {dropped.map(({ path, placeholder }) => (
              <li key={path}><code>{path}</code>: <code>{placeholder}</code></li>
            ))}
          </ul>
        </>
      }
    />
  )
}

interface DroppedPlaceholder {
  path: string
  placeholder: string
}

function droppedPlaceholders(stored: JsonValue, current: JsonValue | undefined, path = ''): DroppedPlaceholder[] {
  if (isPlaceholder(stored)) return isPlaceholder(current) ? [] : [{ path, placeholder: stored }]
  if (Array.isArray(stored)) {
    const items = Array.isArray(current) ? current : []
    return stored.flatMap((item, i) => (items.some((other) => sameJson(other, item)) ? [] : droppedPlaceholders(item, items[i], `${path}[${i}]`)))
  }
  if (!isObject(stored)) return []
  const values = isObject(current) ? current : {}
  return Object.entries(stored).flatMap(([name, value]) => droppedPlaceholders(value, values[name], path ? `${path}.${name}` : name))
}
