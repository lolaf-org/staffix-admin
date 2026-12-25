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
import { Alert, App, Button, Checkbox, Flex, Modal, Skeleton } from 'antd'
import { useState } from 'react'
import { useComponentDocument, useComponentSchemas, useRemoveComponent, useReplaceComponent, type ComponentRef } from '../api/queries'
import { WriteBlock, WriteButton } from '../sessions/WriteButton'
import { ChangeProblems } from '../settings/ChangeProblems'
import { problems, sameJson, withConstants, type JsonObject } from '../settings/schema'
import { SchemaForm } from '../settings/SchemaForm'
import { NodesHint } from './NodesHint'
import { instanceIdPath } from './kinds'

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
  const [draft, setDraft] = useState<JsonObject>()
  const [invalid, setInvalid] = useState<string[]>([])
  const [toSave, setToSave] = useState<JsonObject>()
  const [acceptMessagesLoss, setAcceptMessagesLoss] = useState(false)
  const stored = (document.data ?? {}) as JsonObject
  const current = draft ?? stored
  const schemaOf = useComponentSchemas(engineId, current)
  const type = current.type as string | undefined
  const schema = type === undefined ? undefined : schemaOf(type)
  const changed = draft !== undefined && !sameJson(draft, stored)

  if (document.isPending) return <Skeleton active />
  if (document.isError) return <Alert type="error" title={document.error.message} />

  const discard = () => {
    setDraft(undefined)
    setInvalid([])
    replace.reset()
  }
  const write = (complete: JsonObject, restart: boolean) =>
    replace.mutate({ document: complete, restart, acceptMessagesLoss }, {
      onSuccess: () => setDraft(undefined),
      onSettled: () => setToSave(undefined),
    })
  const save = () => {
    const complete = withConstants(schema!, current)
    const found = problems(schema!, complete, schemaOf)
    setInvalid(found)
    if (found.length > 0) return
    setAcceptMessagesLoss(false)
    if (sessions > 0) setToSave(complete)
    else write(complete, false)
  }

  const restarting = replace.isPending && replace.variables.restart
  const savingForLater = replace.isPending && !replace.variables.restart

  return (
    <Flex vertical gap={12}>
      <Flex gap={8} wrap>
        <Button type="primary" disabled={!changed || !schema} loading={replace.isPending} onClick={save}>Save</Button>
        <Button disabled={!changed} onClick={discard}>Discard</Button>
        <RemoveButton componentRef={componentRef} blocked={sessions > 0 ? USED_BY_SESSIONS : undefined} />
      </Flex>
      {changed && <NodesHint engineId={engineId} />}
      <ChangeProblems invalid={invalid} error={replace.error} />
      {schema ? (
        <SchemaForm schema={schema} value={current} onChange={setDraft} schemaOf={schemaOf} readOnly={[instanceIdPath(current, schemaOf).join('.')]} />
      ) : <Skeleton active />}
      <Modal
        title={sessions === 1 ? 'A session uses it' : `${sessions} sessions use it`}
        open={toSave !== undefined}
        onCancel={() => setToSave(undefined)}
        footer={[
          <Button key="cancel" onClick={() => setToSave(undefined)}>Cancel</Button>,
          <Button key="later" loading={savingForLater} disabled={restarting} onClick={() => write(toSave!, false)}>At next connection</Button>,
          <Button key="restart" type="primary" danger loading={restarting} disabled={savingForLater} onClick={() => write(toSave!, true)}>Restart now</Button>,
        ]}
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
      </Modal>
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
