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
import { DeleteOutlined, EditOutlined } from '@ant-design/icons'
import { Alert, App, Flex } from 'antd'
import { useState } from 'react'
import { useComponentSchemas, useRemoveComponent, type ComponentRef } from '../api/queries'
import { WriteBlock, WriteButton } from '../sessions/WriteButton'
import { EditComponentModal } from './EditComponentModal'
import type { ChangeableKind, DescribedComponent } from './kinds'

/**
 * A button is off, saying why, for what the engine would refuse; it refuses more, such as removing the last message store.
 */
export function ComponentActions({ engineId, kind, component }: { engineId: string; kind: ChangeableKind; component: DescribedComponent }) {
  const type = String(component.settings.type)
  const componentRef: ComponentRef = {
    engineId,
    kind,
    instanceId: String(component.settings.instanceId),
    type: kind === 'session-plugin' ? type : undefined,
  }
  const [editing, setEditing] = useState(false)
  const remove = useRemoveComponent(componentRef)
  const { message } = App.useApp()
  const undescribed = useComponentSchemas(engineId, { type })(type) === null
  const sessions = component.usedBy?.length ?? 0
  const usedByHa = component.usedByHighAvailability ? 'High availability uses it' : undefined
  return (
    <>
      <Flex gap={8}>
        <WriteBlock value={usedByHa ?? (undescribed ? 'It does not describe its settings' : undefined)}>
          <WriteButton icon={<EditOutlined />} onConfirm={() => setEditing(true)}>Edit</WriteButton>
        </WriteBlock>
        <WriteBlock value={usedByHa ?? (sessions > 0 ? 'Sessions use it: have them name another first' : undefined)}>
          <WriteButton danger icon={<DeleteOutlined />} loading={remove.isPending} confirm={`Remove ${componentRef.instanceId} from ${engineId}?`}
                       onConfirm={() => remove.mutate(undefined, { onError: (error) => message.error(error.message) })}>
            Remove
          </WriteButton>
        </WriteBlock>
      </Flex>
      {undescribed && (
        <Alert
          type="info"
          title={<>Its type does not describe its settings, so they cannot be edited here. Build it with <a href="https://staffix.lolaf.org/writing-components/#describing-it-for-tools" target="_blank" rel="noreferrer">staffix's Maven plugin</a> to get a form.</>}
        />
      )}
      {editing && <EditComponentModal componentRef={componentRef} sessions={sessions} onClose={() => setEditing(false)} />}
    </>
  )
}
