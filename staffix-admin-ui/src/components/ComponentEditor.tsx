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
import { Alert, Button, Checkbox, Flex, Skeleton } from 'antd'
import { useState } from 'react'
import { isConflict } from '../api/client'
import { useComponentDocument, useComponentSchemas, useReplaceComponent, useTestReplacement, type ComponentRef } from '../api/queries'
import { ChangeProblems } from '../settings/ChangeProblems'
import type { JsonObject } from '../settings/json'
import { PlaceholdersWarning } from '../settings/PlaceholdersWarning'
import { RestartModal, savingOf } from '../settings/RestartModal'
import { SchemaForm } from '../settings/SchemaForm'
import { useSettingsDraft } from '../settings/useSettingsDraft'
import { TestButton, TestResult } from './ComponentTest'
import { NodesHint } from './NodesHint'
import { instanceIdPath } from './kinds'
import { RemoveButton } from './RemoveButton'
import { SchemaError } from './SchemaError'
import { UneditableComponent } from './UneditableComponent'

interface Props {
  componentRef: ComponentRef
  /**
   * How many sessions use it, which then have to move to the new settings.
   */
  sessions: number
  /**
   * As the engine runs with them, shown when it has no document to edit.
   */
  settings: JsonObject
}

/**
 * A component's settings, saved by replacing it under the same instance id and with the same type.
 */
export function ComponentEditor({ componentRef, sessions, settings }: Props) {
  const { engineId, kind } = componentRef
  const document = useComponentDocument(componentRef)
  const replace = useReplaceComponent(componentRef)
  const test = useTestReplacement(componentRef)
  const { current, changed, invalid, setDraft, saved, discard, check } = useSettingsDraft((document.data ?? {}) as JsonObject)
  const [toSave, setToSave] = useState<JsonObject>()
  const [acceptMessagesLoss, setAcceptMessagesLoss] = useState(false)
  const { schemaOf, error: schemaError } = useComponentSchemas(engineId, current)
  const type = current.type as string | undefined
  const schema = type === undefined ? undefined : schemaOf(type)

  if (!document.data) {
    return document.isError ? (
      <UneditableComponent componentRef={componentRef} sessions={sessions} settings={settings}
                           reason={<Alert type={isConflict(document.error) ? 'info' : 'error'} title={document.error.message} />} />
    ) : <Skeleton active />
  }

  const write = (complete: JsonObject, restart: boolean) =>
    replace.mutate({ document: complete, restart, acceptMessagesLoss }, {
      onSuccess: () => saved(current),
      onSettled: () => setToSave(undefined),
    })
  const save = () => {
    const complete = check(schema!, schemaOf)
    if (!complete) return
    setAcceptMessagesLoss(false)
    if (sessions > 0) setToSave(complete)
    else write(complete, false)
  }
  const runTest = () => {
    const complete = check(schema!, schemaOf)
    if (complete) test.mutate(complete)
  }

  return (
    <Flex vertical gap={12}>
      {document.isError && <Alert type="error" title={document.error.message} />}
      <Flex gap={8} wrap>
        <Button type="primary" disabled={!changed || !schema} loading={replace.isPending} onClick={save}>Save</Button>
        <Button disabled={!changed} onClick={() => { discard(); replace.reset(); test.reset() }}>Discard</Button>
        <TestButton testing={test.isPending} disabled={!schema} onTest={runTest} />
        <RemoveButton componentRef={componentRef} sessions={sessions} />
      </Flex>
      {changed && <NodesHint engineId={engineId} />}
      <PlaceholdersWarning stored={document.data as JsonObject} current={current} />
      <ChangeProblems invalid={invalid} error={replace.error} />
      <TestResult result={test.data} error={test.error} />
      {schemaError && <SchemaError error={schemaError} />}
      {schema ? (
        <SchemaForm schema={schema} value={current} onChange={(next) => { setDraft(next); test.reset() }} schemaOf={schemaOf} readOnly={[instanceIdPath(current, schemaOf).join('.')]} />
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
