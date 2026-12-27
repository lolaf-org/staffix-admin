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
import { DeleteOutlined } from '@ant-design/icons'
import { Alert, App, Button, Checkbox, Flex, Skeleton } from 'antd'
import { useState } from 'react'
import { useComponentDocument, useComponentSchemas, useRemoveComponent, useReplaceComponent, type ComponentRef } from '../api/queries'
import { WriteBlock, WriteButton } from '../sessions/WriteButton'
import { ChangeProblems } from '../settings/ChangeProblems'
import type { JsonObject } from '../settings/json'
import { PlaceholdersWarning } from '../settings/PlaceholdersWarning'
import { RestartModal, savingOf } from '../settings/RestartModal'
import { SchemaForm } from '../settings/SchemaForm'
import { useSettingsDraft } from '../settings/useSettingsDraft'
import { NodesHint } from './NodesHint'
import { instanceIdPath } from './kinds'
import { SchemaError } from './SchemaError'

interface Props {
  componentRef: ComponentRef
  /**
   * How many sessions use it, which then have to move to the new settings.
   */
  sessions: number
}

/**
 * A component's settings, saved by replacing it under the same instance id and with the same type.
 */
export function ComponentEditor({ componentRef, sessions }: Props) {
  const { engineId, kind } = componentRef
  const document = useComponentDocument(componentRef)
  const replace = useReplaceComponent(componentRef)
  const { current, changed, invalid, setDraft, discard, check } = useSettingsDraft((document.data ?? {}) as JsonObject)
  const [toSave, setToSave] = useState<JsonObject>()
  const [acceptMessagesLoss, setAcceptMessagesLoss] = useState(false)
  const { schemaOf, error: schemaError } = useComponentSchemas(engineId, current)
  const type = current.type as string | undefined
  const schema = type === undefined ? undefined : schemaOf(type)

  if (!document.data) return document.isError ? <Alert type="error" title={document.error.message} /> : <Skeleton active />

  const write = (complete: JsonObject, restart: boolean) =>
    replace.mutate({ document: complete, restart, acceptMessagesLoss }, {
      onSuccess: () => setDraft(undefined),
      onSettled: () => setToSave(undefined),
    })
  const save = () => {
    const complete = check(schema!, schemaOf)
    if (!complete) return
    setAcceptMessagesLoss(false)
    if (sessions > 0) setToSave(complete)
    else write(complete, false)
  }

  return (
    <Flex vertical gap={12}>
      {document.isError && <Alert type="error" title={document.error.message} />}
      <Flex gap={8} wrap>
        <Button type="primary" disabled={!changed || !schema} loading={replace.isPending} onClick={save}>Save</Button>
        <Button disabled={!changed} onClick={() => { discard(); replace.reset() }}>Discard</Button>
        <RemoveButton componentRef={componentRef} blocked={sessions > 0 ? USED_BY_SESSIONS : undefined} />
      </Flex>
      {changed && <NodesHint engineId={engineId} />}
      <PlaceholdersWarning stored={document.data as JsonObject} current={current} />
      <ChangeProblems invalid={invalid} error={replace.error} />
      {schemaError && <SchemaError error={schemaError} />}
      {schema ? (
        <SchemaForm schema={schema} value={current} onChange={setDraft} schemaOf={schemaOf} readOnly={[instanceIdPath(current, schemaOf).join('.')]} />
      ) : !schemaError && <Skeleton active />}
      <RestartModal
        title={sessions === 1 ? 'A session uses it' : `${sessions} sessions use it`}
        open={toSave !== undefined}
        saving={savingOf(replace)}
        onCancel={() => setToSave(undefined)}
        onChoose={(restart) => write(toSave!, restart)}
      >
        <Flex vertical gap={12}>
          Restart the ones logged on now (each is logged out and disconnected, then reconnects), or let each move to the new
          settings when it next connects?
          {kind === 'messages-store' && (
            <Checkbox checked={acceptMessagesLoss} onChange={(event) => setAcceptMessagesLoss(event.target.checked)}>
              Accept to lose their stored messages and sequence numbers. The engine requires it when the new settings do not
              store in the same place.
            </Checkbox>
          )}
        </Flex>
      </RestartModal>
    </Flex>
  )
}

export const USED_BY_SESSIONS = 'Sessions use it: have them name another first'

/**
 * Off, saying why, for what the engine would refuse; it refuses more, such as removing the last message store.
 */
export function RemoveButton({ componentRef, blocked }: { componentRef: ComponentRef; blocked?: string }) {
  const remove = useRemoveComponent(componentRef)
  const { message } = App.useApp()
  return (
    <WriteBlock value={blocked}>
      <WriteButton danger icon={<DeleteOutlined />} loading={remove.isPending} confirm={`Remove ${componentRef.instanceId} from ${componentRef.engineId}?`}
                   onConfirm={() => remove.mutate(undefined, { onError: (error) => message.error(error.message) })}>
        Remove
      </WriteButton>
    </WriteBlock>
  )
}
