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
import { Alert, Flex, Form, Modal, Select, Skeleton } from 'antd'
import { useEffect, useState } from 'react'
import type { Schemas } from '../api/client'
import {
  useAddSession,
  useApplicationSettings,
  useHaPairs,
  useSessionComponents,
  useSessionSettingsSchema,
  useSessionSettingsStores,
  useSettingsToCopy,
  type SessionRef,
} from '../api/queries'
import { pairOf, REPLICATED_CHANGE_HINT } from '../ha/pairs'
import { ApplicationSettingsEditor } from '../settings/ApplicationSettingsEditor'
import { ChangeProblems } from '../settings/ChangeProblems'
import { SchemaForm } from '../settings/SchemaForm'
import type { JsonObject } from '../settings/json'
import { SECRET_MASK, type JsonSchema } from '../settings/schema'
import { preferredStore, StoreSelect } from '../settings/StoreSelect'
import { useSettingsDraft } from '../settings/useSettingsDraft'
import { sessionComponentOverrides } from './sessionComponentFields'

const NEW_ACCEPTOR: JsonObject = { fixSessionType: 'ACCEPTOR', fixSessionId: {} }

interface Props {
  engineId: string
  open: boolean
  onClose: () => void
  /**
   * The engine's sessions, the acceptor ones offered as a starting point.
   */
  groups: Schemas['SessionGroup'][]
}

/**
 * Adds an acceptor session: an initiator's sessions are the targets it was built with, so the console adds none.
 */
export function AddSessionModal({ engineId, open, onClose, groups }: Props) {
  const schema = useSessionSettingsSchema(engineId)
  const stores = useSessionSettingsStores(engineId)
  const add = useAddSession(engineId)
  const copy = useSettingsToCopy()
  const pairs = useHaPairs()
  const [store, setStore] = useState<string>()
  const [source, setSource] = useState<SessionRef>()
  const declared = useApplicationSettings(source)
  const components = useSessionComponents(engineId)
  const { current, invalid, setDraft, discard, check } = useSettingsDraft(NEW_ACCEPTOR)
  const [secretsDropped, setSecretsDropped] = useState(false)

  useEffect(() => {
    if (open) {
      discard()
      setSource(undefined)
      setSecretsDropped(false)
      add.reset()
      copy.reset()
      setStore(preferredStore(stores.data ?? []))
    }
  }, [open, stores.data])

  const startFrom = (ref: SessionRef | undefined) => {
    discard()
    setSource(ref)
    setSecretsDropped(false)
    if (ref) copy.mutate(ref, { onSuccess: (settings) => fillWith(settings as JsonObject), onError: () => setSource(undefined) })
    else copy.reset()
  }

  const fillWith = (settings: JsonObject) => {
    const application = { ...((settings.fixApplicationSessionSettings as JsonObject | undefined) ?? {}) }
    const secrets = Object.keys(application).filter((id) => application[id] === SECRET_MASK)
    secrets.forEach((id) => delete application[id])
    setSecretsDropped(secrets.length > 0)
    setDraft({ ...settings, fixApplicationSessionSettings: application })
  }

  const save = () => {
    const settings = check(schema.data as JsonSchema)
    if (settings && store) {
      add.mutate({ store, settings }, { onSuccess: onClose })
    }
  }

  const acceptors = groups.flatMap((group) =>
    group.sessions.filter((session) => session.type === 'ACCEPTOR').map((session) => ({ group: group.group, sessionId: session.id })),
  )

  // closed meanwhile, the dialog could not show why the engine refused
  const closeUnlessAdding = () => { if (!add.isPending) onClose() }

  return (
    <Modal
      title={`New acceptor session on ${engineId}`}
      open={open}
      onCancel={closeUnlessAdding}
      onOk={save}
      okText="Add"
      okButtonProps={{ loading: add.isPending, disabled: !store || copy.isPending }}
      cancelButtonProps={{ disabled: add.isPending }}
      width={900}
      destroyOnHidden
    >
      {schema.error && !schema.data ? (
        <Alert type="error" title={schema.error.message} />
      ) : !schema.data || stores.isPending ? (
        <Skeleton active />
      ) : (
        <div inert={add.isPending}>
          <Form layout="vertical" component="div">
            <StoreSelect label="Session settings store" stores={stores.data ?? []} value={store} onChange={setStore} />
            <Form.Item label="Start from" extra="Copies an acceptor session's settings; change at least its name.">
              <Select
                allowClear
                placeholder="A blank session"
                value={source ? `${source.group}.${source.sessionId}` : undefined}
                onChange={(key?: string) => startFrom(acceptors.map((a) => ({ engineId, ...a })).find((a) => `${a.group}.${a.sessionId}` === key))}
                options={acceptors.map((a) => ({ value: `${a.group}.${a.sessionId}`, label: `${a.group}.${a.sessionId}` }))}
              />
            </Form.Item>
          </Form>
          {copy.isError && <Alert type="error" title={`Cannot start from ${copy.variables.group}.${copy.variables.sessionId}: ${copy.error.message}`} style={{ marginBottom: 12 }} />}
          {pairOf(pairs.data ?? [], engineId) && <Alert type="info" title={REPLICATED_CHANGE_HINT} style={{ marginBottom: 12 }} />}
          {secretsDropped && <Alert type="info" title="Secret application settings are not copied: type them again." style={{ marginBottom: 12 }} />}
          <Flex vertical gap={12} style={{ marginBottom: 12 }}>
            <ChangeProblems invalid={invalid} error={add.error} />
          </Flex>
          {copy.isPending ? <Skeleton active /> : <SchemaForm
            schema={schema.data as JsonSchema}
            value={current}
            onChange={setDraft}
            firstSection="fixSessionId"
            readOnly={['fixSessionType']}
            overrides={{
              ...sessionComponentOverrides(components.data, current),
              fixApplicationSessionSettings: ({ value, onChange }) => (
                <ApplicationSettingsEditor value={value} onChange={onChange} declared={source ? (declared.data ?? []) : []} />
              ),
              allowedCertificates: () => <>Configured in the engine's session files.</>,
            }}
          />}
        </div>
      )}
    </Modal>
  )
}
