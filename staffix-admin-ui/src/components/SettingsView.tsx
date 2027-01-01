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
import { Flex, Skeleton } from 'antd'
import { useComponentSchemas } from '../api/queries'
import { withoutUnsent, withUndescribed } from '../settings/inferredSchema'
import type { JsonObject } from '../settings/json'
import { SchemaForm } from '../settings/SchemaForm'
import { SchemaError } from './SchemaError'

/**
 * A component's settings in a form that cannot be edited, those its type does not describe included.
 */
export function SettingsView({ engineId, settings }: { engineId: string; settings: JsonObject }) {
  const { schemaOf, error } = useComponentSchemas(engineId, settings)
  const schema = schemaOf(String(settings.type))
  if (schema === undefined && !error) return <Skeleton active />
  return (
    <Flex vertical gap={12}>
      {error && <SchemaError error={error} />}
      <SchemaForm disabled schema={withUndescribed(withoutUnsent(schema ?? {}, settings), settings)} value={settings} onChange={() => {}} schemaOf={schemaOf} />
    </Flex>
  )
}
