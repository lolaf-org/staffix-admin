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
import { Alert, Flex, Form, Modal, Select, Skeleton, Tag } from 'antd'
import { useState } from 'react'
import { useAddComponent, useComponentSchemas, useComponentTypes } from '../api/queries'
import { ChangeProblems } from '../settings/ChangeProblems'
import { problems, withConstants, type JsonObject } from '../settings/schema'
import { SchemaForm } from '../settings/SchemaForm'
import { ComponentGuides } from './ComponentGuides'
import { NodesHint } from './NodesHint'
import { typeName, type ChangeableKind, type ComponentsStore } from './kinds'

interface Props {
  engineId: string
  kind: ChangeableKind
  title: string
  stores: ComponentsStore[]
  onClose: () => void
}

/**
 * Adds a component to an engine and to one of its components stores, in a form built from the type chosen.
 */
export function AddComponentModal({ engineId, kind, title, stores, onClose }: Props) {
  const types = useComponentTypes(engineId)
  const add = useAddComponent(engineId)
  const [store, setStore] = useState((stores.find((each) => each.persistent) ?? stores[0])?.instanceId)
  const [document, setDocument] = useState<JsonObject>({})
  const [invalid, setInvalid] = useState<string[]>([])
  const schemaOf = useComponentSchemas(engineId, document)
  const type = document.type as string | undefined
  const schema = type === undefined ? undefined : schemaOf(type)

  const save = () => {
    const complete = withConstants(schema!, document)
    const found = problems(schema!, complete, schemaOf)
    setInvalid(found)
    if (found.length === 0) add.mutate({ store: store!, document: complete }, { onSuccess: onClose })
  }

  return (
    <Modal title={`${title}: add to ${engineId}`} open onCancel={onClose} onOk={save} okText="Add" width={900}
           okButtonProps={{ loading: add.isPending, disabled: !store || !schema }}>
      {types.isPending ? <Skeleton active /> : types.isError ? <Alert type="error" title={types.error.message} /> : (
        <Flex vertical gap={12}>
          <Form layout="vertical" component="div">
            <Form.Item label="Type" required extra="Those in the engine's jars; one that does not describe its settings cannot be added here.">
              <Select
                showSearch
                placeholder="Choose a type"
                value={type}
                onChange={(next: string) => {
                  setDocument({ type: next })
                  setInvalid([])
                  add.reset()
                }}
                options={types.data.filter((each) => each.kind === kind).map((each) => ({ value: each.type, label: typeName(each.type), disabled: !each.described }))}
              />
            </Form.Item>
            <Form.Item label="Components store" required>
              <Select
                value={store}
                onChange={setStore}
                options={stores.map((each) => ({
                  value: each.instanceId,
                  label: <>{each.instanceId} {!each.persistent && <Tag>kept in memory, lost on restart</Tag>}</>,
                }))}
              />
            </Form.Item>
          </Form>
          <NodesHint engineId={engineId} />
          <ChangeProblems invalid={invalid} error={add.error} />
          {type !== undefined && schema === undefined && <Skeleton active />}
          {schema && (
            <>
              <ComponentGuides engineId={engineId} settings={document} />
              <SchemaForm key={type} schema={schema} value={document} onChange={setDocument} schemaOf={schemaOf} />
            </>
          )}
        </Flex>
      )}
    </Modal>
  )
}
