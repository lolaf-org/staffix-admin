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
import { useState } from 'react'
import { useAddComponent, useComponentSchemas, useComponentTypes, useTestNewComponent } from '../api/queries'
import { ChangeProblems } from '../settings/ChangeProblems'
import { SchemaForm } from '../settings/SchemaForm'
import { preferredStore, StoreSelect, type Store } from '../settings/StoreSelect'
import { useSettingsDraft } from '../settings/useSettingsDraft'
import { ComponentGuides } from './ComponentGuides'
import { TestButton, TestResult } from './ComponentTest'
import { NodesHint } from './NodesHint'
import { typeName, type ChangeableKind } from './kinds'
import { SchemaError } from './SchemaError'

interface Props {
  engineId: string
  kind: ChangeableKind
  title: string
  stores: Store[]
  onClose: () => void
}

/**
 * Adds a component to an engine and to one of its components stores, in a form built from the type chosen.
 */
export function AddComponentModal({ engineId, kind, title, stores, onClose }: Props) {
  const types = useComponentTypes(engineId)
  const add = useAddComponent(engineId)
  const test = useTestNewComponent(engineId)
  const [store, setStore] = useState(preferredStore(stores))
  const { current: document, invalid, setDraft, discard, check } = useSettingsDraft({})
  const { schemaOf, error: schemaError } = useComponentSchemas(engineId, document)
  const type = document.type as string | undefined
  const schema = type === undefined ? undefined : schemaOf(type)

  const save = () => {
    const complete = check(schema!, schemaOf)
    if (complete) add.mutate({ store: store!, document: complete }, { onSuccess: onClose })
  }

  const tryIt = () => {
    const complete = check(schema!, schemaOf)
    if (complete) test.mutate({ store: store!, document: complete })
  }

  // closed meanwhile, the dialog could not show why the engine refused
  const closeUnlessAdding = () => { if (!add.isPending) onClose() }

  return (
    <Modal title={`${title}: add to ${engineId}`} open onCancel={closeUnlessAdding} onOk={save} okText="Add" width={900}
           okButtonProps={{ loading: add.isPending, disabled: !store || !schema }} cancelButtonProps={{ disabled: add.isPending }}
           footer={(_, { OkBtn, CancelBtn }) => (
             <Flex vertical gap={12}>
               <div style={{ textAlign: 'start' }}><TestResult result={test.data} error={test.error} /></div>
               <Flex gap={8} justify="end">
                 <TestButton testing={test.isPending} disabled={!store || !schema || add.isPending} onTest={tryIt} />
                 <CancelBtn />
                 <OkBtn />
               </Flex>
             </Flex>
           )}>
      {!types.data ? (types.error ? <Alert type="error" title={types.error.message} /> : <Skeleton active />) : (
        <Flex vertical gap={12} inert={add.isPending}>
          <Form layout="vertical" component="div">
            <Form.Item label="Type" required extra="Those in the engine's jars; one that does not describe its settings cannot be added here.">
              <Select
                showSearch
                placeholder="Choose a type"
                value={type}
                onChange={(next: string) => {
                  discard()
                  setDraft({ type: next })
                  add.reset()
                  test.reset()
                }}
                options={types.data.filter((each) => each.kind === kind).map((each) => ({ value: each.type, label: typeName(each.type), disabled: !each.described }))}
              />
            </Form.Item>
            <StoreSelect label="Components store" stores={stores} value={store} onChange={(next) => { setStore(next); test.reset() }} />
          </Form>
          <NodesHint engineId={engineId} />
          <ChangeProblems invalid={invalid} error={add.error} />
          {schemaError && <SchemaError error={schemaError} />}
          {type !== undefined && schema === undefined && !schemaError && <Skeleton active />}
          {schema && (
            <>
              <ComponentGuides engineId={engineId} settings={document} />
              <SchemaForm key={type} schema={schema} value={document} onChange={(next) => { setDraft(next); test.reset() }} schemaOf={schemaOf} />
            </>
          )}
        </Flex>
      )}
    </Modal>
  )
}
