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
import { useCanWrite, useComponentSchemas, type ComponentRef } from '../api/queries'
import { ComponentEditor } from './ComponentEditor'
import type { ChangeableKind, DescribedComponent } from './kinds'
import { SettingsView } from './SettingsView'
import { UneditableComponent } from './UneditableComponent'

interface Props {
  engineId: string
  component: DescribedComponent
  /**
   * Left out for one that cannot change while the engine runs.
   */
  kind?: ChangeableKind
}

/**
 * A component's settings in a form: editable when the operator and the engine allow it.
 */
export function ComponentSettings({ engineId, component, kind }: Props) {
  const canWrite = useCanWrite()
  const { settings, usedByHighAvailability } = component
  const type = String(settings.type)
  const undescribed = useComponentSchemas(engineId, { type }).schemaOf(type) === null
  if (!kind || !canWrite || usedByHighAvailability) return <SettingsView engineId={engineId} settings={settings} />

  const sessions = component.usedBy?.length ?? 0
  const componentRef: ComponentRef = { engineId, kind, instanceId: String(settings.instanceId), type: kind === 'session-plugin' ? type : undefined }
  if (!undescribed) return <ComponentEditor componentRef={componentRef} sessions={sessions} settings={settings} />
  return (
    <UneditableComponent componentRef={componentRef} sessions={sessions} settings={settings} reason={(
      <Alert
        type="info"
        title={<>Its type does not describe its settings, so they cannot be edited here. Build it with <a href="https://staffix.lolaf.org/writing-components/#describing-it-for-tools" target="_blank" rel="noreferrer">staffix's Maven plugin</a> to get a form.</>}
      />
    )} />
  )
}
