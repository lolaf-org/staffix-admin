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
import { useState } from 'react'
import { sameJson, type JsonObject } from './json'
import { problems } from './problems'
import { withConstants, type JsonSchema, type SchemaOf } from './schema'

/**
 * Settings being edited, `stored` until something is changed.
 */
export function useSettingsDraft(stored: JsonObject) {
  const [draft, setDraft] = useState<JsonObject>()
  const [invalid, setInvalid] = useState<string[]>([])
  return {
    current: draft ?? stored,
    changed: draft !== undefined && !sameJson(draft, stored),
    /**
     * What the last check refused.
     */
    invalid,
    setDraft,
    /**
     * Drops the changes once `sent` is saved, unless more were made meanwhile.
     */
    saved: (sent: JsonObject) => setDraft((latest) => (latest === sent ? undefined : latest)),
    discard: () => {
      setDraft(undefined)
      setInvalid([])
    },
    /**
     * The document to send, or nothing when the schema refuses it.
     */
    check: (schema: JsonSchema, schemaOf?: SchemaOf): JsonObject | undefined => {
      const document = withConstants(schema, draft ?? stored)
      const found = problems(schema, document, schemaOf)
      setInvalid(found)
      return found.length === 0 ? document : undefined
    },
  }
}
