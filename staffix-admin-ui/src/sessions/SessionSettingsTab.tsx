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
import { Alert, Button, Flex, Skeleton, Typography } from 'antd'
import { useContext, useState } from 'react'
import type { Schemas } from '../api/client'
import {
  useApplicationSettings,
  useCanWrite,
  useHaPairs,
  useSessionComponents,
  useSessionSettings,
  useSessionSettingsSchema,
  useSessionSettingsStores,
  useUpdateSessionSettings,
  type SessionRef,
} from '../api/queries'
import { pairOf, REPLICATED_CHANGE_HINT } from '../ha/pairs'
import { ApplicationSettingsEditor } from '../settings/ApplicationSettingsEditor'
import { ChangeProblems } from '../settings/ChangeProblems'
import { PlaceholdersWarning } from '../settings/PlaceholdersWarning'
import { SchemaForm } from '../settings/SchemaForm'
import { WriteBlock } from './WriteButton'
import { sameJson, type JsonObject } from '../settings/json'
import { RestartModal, savingOf } from '../settings/RestartModal'
import type { JsonSchema } from '../settings/schema'
import { useSettingsDraft } from '../settings/useSettingsDraft'
import { sessionComponentOverrides } from './sessionComponentFields'
import { PENDING_SETTINGS_LABEL } from './status'

interface Props {
  sessionRef: SessionRef
  detail: Schemas['SessionDetail']
}

export function SessionSettingsTab({ sessionRef, detail }: Props) {
  const settings = useSessionSettings(sessionRef, detail.summary.runningConfigId)
  const schema = useSessionSettingsSchema(sessionRef.engineId)
  const stores = useSessionSettingsStores(sessionRef.engineId)
  const declared = useApplicationSettings(sessionRef)
  const components = useSessionComponents(sessionRef.engineId)
  const update = useUpdateSessionSettings(sessionRef)
  const canWrite = useCanWrite()
  const blocked = useContext(WriteBlock)
  const pairs = useHaPairs()
  const stored = (settings.data ?? {}) as JsonObject
  const { current, changed, invalid, setDraft, saved, discard, check } = useSettingsDraft(stored)
  const [documentToSave, setDocumentToSave] = useState<JsonObject>()

  if (settings.isError && !settings.data) return <Alert type="error" title={settings.error.message} />
  if (schema.error && !schema.data) return <Alert type="error" title={schema.error.message} />
  if (!settings.data || !schema.data) return <Skeleton active />

  const store = stores.data?.find((s) => s.instanceId === detail.sessionSettingsStore)
  const editable = canWrite && !blocked && detail.sessionSettingsStore !== undefined
  const acceptor = detail.summary.type === 'ACCEPTOR'
  const live = detail.summary.status === 'LOGGED_IN'
  const idChanges = !sameJson(current.fixSessionId, stored.fixSessionId)

  const write = (document: JsonObject, restart: boolean) =>
    update.mutate({ settings: document, restart }, {
      onSuccess: () => saved(current),
      onSettled: () => setDocumentToSave(undefined),
    })

  const save = () => {
    const document = check(schema.data as JsonSchema)
    if (!document) return
    if (live) setDocumentToSave(document)
    else write(document, idChanges)
  }

  return (
    <Flex vertical gap={12}>
      {settings.isError && <Alert type="error" title={settings.error.message} />}
      {detail.sessionSettingsStore === undefined ? (
        <Alert type="warning" title="No session settings store holds this session: its settings cannot be changed here." />
      ) : store && !store.persistent ? (
        <Alert
          type="info"
          title={`Store ${store.instanceId} keeps changes in memory: the engine forgets them when it restarts.`}
        />
      ) : null}
      {detail.summary.pendingSettingsUpdate && (
        <Alert type="info" title={PENDING_SETTINGS_LABEL} />
      )}
      {editable && pairOf(pairs.data ?? [], sessionRef.engineId) && <Alert type="info" title={REPLICATED_CHANGE_HINT} />}
      {editable && (
        <Flex gap={8} wrap>
          <Button type="primary" disabled={!changed} loading={update.isPending} onClick={save}>
            Save
          </Button>
          <Button disabled={!changed} onClick={() => { discard(); update.reset() }}>
            Discard
          </Button>
        </Flex>
      )}
      <RestartModal
        title={`${sessionRef.group}.${sessionRef.sessionId} is logged on`}
        open={documentToSave !== undefined}
        saving={savingOf(update)}
        restartOnly={idChanges}
        onCancel={() => setDocumentToSave(undefined)}
        onChoose={(restart) => write(documentToSave!, restart)}
      >
        {idChanges
          ? 'Changing its id replaces the session: it is logged out and disconnected, then runs under the new id.'
          : 'Restart it on the new settings now (it is logged out and disconnected, then reconnects), or keep it running on its current ones until it next connects?'}
      </RestartModal>
      <PlaceholdersWarning stored={stored} current={current} />
      <ChangeProblems invalid={invalid} error={update.error} />
      <Typography.Text type="secondary">Hover a label for the setting's name and what it does. Any setting can hold a placeholder, such as {'${env:NAME}'}.</Typography.Text>
      <SchemaForm
        schema={schema.data as JsonSchema}
        value={current}
        onChange={setDraft}
        disabled={!editable}
        firstSection="fixSessionId"
        readOnly={acceptor ? ['fixSessionType'] : ['fixSessionType', 'fixSessionId']}
        overrides={{
          ...sessionComponentOverrides(components.data, current),
          fixApplicationSessionSettings: ({ value, onChange }) => (
            <ApplicationSettingsEditor
              value={value}
              onChange={onChange}
              declared={declared.data ?? []}
            />
          ),
          allowedCertificates: () => (
            <Typography.Text type="secondary">
              Read from the engine's session files and kept as they are when the settings are saved.
            </Typography.Text>
          ),
        }}
      />
    </Flex>
  )
}
