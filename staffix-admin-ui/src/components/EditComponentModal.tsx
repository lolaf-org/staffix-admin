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
import { Alert, Button, Checkbox, Flex, Form, Modal, Select, Skeleton } from 'antd'
import { useState } from 'react'
import { useComponentDocument, useComponentSchemas, useComponentTypes, useReplaceComponent, type ComponentRef } from '../api/queries'
import { ChangeProblems } from '../settings/ChangeProblems'
import { problems, sameJson, withConstants, type JsonObject } from '../settings/schema'
import { SchemaForm } from '../settings/SchemaForm'
import { NodesHint } from './NodesHint'
import { instanceIdPath, typeName } from './kinds'

interface Props {
  componentRef: ComponentRef
  /**
   * How many sessions use it, which then have to move to the new settings.
   */
  sessions: number
  onClose: () => void
}

/**
 * Replaces a component, under the same instance id. All but a session plugin, whose type sessions name, may change type.
 */
export function EditComponentModal({ componentRef, sessions, onClose }: Props) {
  const { engineId, kind, instanceId } = componentRef
  const stored = useComponentDocument(componentRef)
  const types = useComponentTypes(engineId)
  const replace = useReplaceComponent(componentRef)
  const [draft, setDraft] = useState<JsonObject>()
  const [invalid, setInvalid] = useState<string[]>([])
  const [toSave, setToSave] = useState<JsonObject>()
  const [acceptMessagesLoss, setAcceptMessagesLoss] = useState(false)
  const storedDocument = (stored.data ?? {}) as JsonObject
  const document = draft ?? storedDocument
  const schemaOf = useComponentSchemas(engineId, document)
  const type = document.type as string | undefined
  const schema = type === undefined ? undefined : schemaOf(type)
  const changed = draft !== undefined && !sameJson(draft, storedDocument)

  const write = (complete: JsonObject, restart: boolean) =>
    replace.mutate({ document: complete, restart, acceptMessagesLoss }, { onSuccess: onClose, onSettled: () => setToSave(undefined) })

  const save = () => {
    const complete = withConstants(schema!, document)
    const found = problems(schema!, complete, schemaOf)
    setInvalid(found)
    if (found.length > 0) return
    setAcceptMessagesLoss(false)
    if (sessions > 0) setToSave(complete)
    else write(complete, false)
  }

  const restarting = replace.isPending && replace.variables.restart
  const savingForLater = replace.isPending && !replace.variables.restart
  const choices = types.data?.filter((each) => each.kind === kind && (each.described || each.type === type)) ?? []

  return (
    <Modal title={`${instanceId} on ${engineId}`} open onCancel={onClose} onOk={save} okText="Save" width={900}
           okButtonProps={{ loading: replace.isPending, disabled: !changed || !schema }}>
      {stored.isPending ? <Skeleton active /> : stored.isError ? <Alert type="error" title={stored.error.message} /> : (
        <Flex vertical gap={12}>
          {kind !== 'session-plugin' && (
            <Form layout="vertical" component="div">
              <Form.Item label="Type" extra="Another type starts from its own defaults, under the same instance ID.">
                <Select
                  showSearch
                  value={type}
                  onChange={(next: string) => setDraft(next === storedDocument.type ? undefined : {
                    type: next,
                    ...(document.instanceId === undefined ? {} : { instanceId: document.instanceId }),
                  })}
                  options={choices.map((each) => ({ value: each.type, label: typeName(each.type) }))}
                />
              </Form.Item>
            </Form>
          )}
          <NodesHint engineId={engineId} />
          <ChangeProblems invalid={invalid} error={replace.error} />
          {schema === undefined && <Skeleton active />}
          {schema && (
            <SchemaForm key={type} schema={schema} value={document} onChange={setDraft} schemaOf={schemaOf}
                        readOnly={[instanceIdPath(document, schemaOf).join('.')]} />
          )}
        </Flex>
      )}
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
    </Modal>
  )
}
