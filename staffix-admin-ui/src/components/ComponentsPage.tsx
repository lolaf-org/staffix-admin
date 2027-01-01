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
import { Alert, Card, Collapse, Empty, Flex, Select, Skeleton, Space, Tag, Tooltip, Typography } from 'antd'
import { LockOutlined, PlusOutlined } from '@ant-design/icons'
import { useState } from 'react'
import { useSearchParams } from 'react-router'
import { useCanWrite, useEngineComponents, useEngines, useInitialEngine } from '../api/queries'
import { WriteButton } from '../sessions/WriteButton'
import type { JsonObject } from '../settings/json'
import type { Store } from '../settings/StoreSelect'
import { AddComponentModal } from './AddComponentModal'
import { ComponentGuides } from './ComponentGuides'
import { ComponentSettings } from './ComponentSettings'
import { Users, UsersTags } from './ComponentUsers'
import { describe, kindsOf, typeChain, type ChangeableKind, type ComponentKind, type DescribedComponent } from './kinds'
import { simpleName } from '../sessions/sessionComponentFields'

/**
 * What each engine runs with, and changes to it. The engine lives in the URL, so a view can be shared.
 */
export function ComponentsPage() {
  const engines = useEngines()
  const initialEngine = useInitialEngine()
  const [params, setParams] = useSearchParams()
  const engineId = params.get('engine') ?? initialEngine

  if (!engines.data) return engines.isError ? <Alert type="error" title={engines.error.message} /> : <Skeleton active />

  return (
    <Flex vertical gap={16}>
      {engines.isError && <Alert type="error" title={engines.error.message} />}
      <Flex wrap gap={12} align="center">
        <Select
          placeholder="Engine"
          value={engineId}
          onChange={(value) => setParams({ engine: value }, { replace: true })}
          options={engines.data.map((engine) => ({ value: engine.engineId, label: engine.engineId }))}
          style={{ width: 240 }}
          aria-label="Engine"
        />
      </Flex>
      {engineId ? <EngineComponents key={engineId} engineId={engineId} /> : <Empty description="No engine has announced itself yet" />}
    </Flex>
  )
}

function EngineComponents({ engineId }: { engineId: string }) {
  const components = useEngineComponents(engineId)
  const canWrite = useCanWrite()

  if (!components.data) return components.isError ? <Alert type="error" title={components.error.message} /> : <Skeleton active />

  const byKind = components.data as Record<string, JsonObject[]>
  const stores = (byKind.componentsStores ?? []) as unknown as Store[]
  const kinds = kindsOf(byKind)
  const cards = (shown: ComponentKind[]) => shown.map((kind) => <KindCard key={kind.key} engineId={engineId} kind={kind} stores={stores} />)
  return (
    <>
      {components.isError && <Alert type="error" title={components.error.message} />}
      <SectionTitle title="Editable while the engine runs"
                    description={canWrite ? 'Add, change or remove these here, without restarting the engine.' : 'Changing these requires the writer role.'} />
      {cards(kinds.filter((kind) => kind.changeable))}
      <SectionTitle title="Set when the engine is built" description="Read-only here: change these in the application, then restart it." />
      {cards(kinds.filter((kind) => !kind.changeable))}
    </>
  )
}

function SectionTitle({ title, description }: { title: string; description: string }) {
  return (
    <Flex wrap gap={8} align="baseline">
      <Typography.Title level={5} style={{ margin: 0 }}>{title}</Typography.Title>
      <Typography.Text type="secondary">{description}</Typography.Text>
    </Flex>
  )
}

function ReadOnlyTag({ reason }: { reason: string }) {
  return <Tooltip title={reason}><Tag icon={<LockOutlined />} style={{ marginInlineEnd: 0 }}>read-only</Tag></Tooltip>
}

function afterRestart(persistent: boolean): string {
  return persistent ? 'keeps changes when the engine restarts' : 'keeps changes in memory: the engine forgets them when it restarts'
}

function KindCard({ engineId, kind, stores }: { engineId: string; kind: ComponentKind; stores: Store[] }) {
  const [adding, setAdding] = useState(false)
  return (
    <Card size="small" title={kind.label}
          extra={kind.changeable
            ? stores.length > 0 && <WriteButton size="small" icon={<PlusOutlined />} onConfirm={() => setAdding(true)}>Add</WriteButton>
            : <ReadOnlyTag reason="Set when the engine is built" />}>
      {adding && <AddComponentModal engineId={engineId} kind={kind.changeable!} title={kind.label} stores={stores} onClose={() => setAdding(false)} />}
      {kind.components.length === 0 ? (
        <Typography.Text type="secondary">{kind.none}</Typography.Text>
      ) : (
        <Collapse
          size="small"
          items={kind.components.map(describe).map((component, index) => ({
            key: keyOf(kind, component, index),
            label: (
              <Space wrap>
                <Typography.Text strong>{String(component.settings.instanceId ?? 'default')}</Typography.Text>
                <Typography.Text type="secondary">{typeChain(component.settings).join(' → ')}</Typography.Text>
                <UsersTags {...component} />
                {component.usedByHighAvailability && <ReadOnlyTag reason="High availability uses it, so it can be neither changed nor removed" />}
                {component.persistent !== undefined && <Typography.Text type="secondary">{afterRestart(component.persistent)}</Typography.Text>}
              </Space>
            ),
            children: <Component engineId={engineId} kind={kind.changeable} component={component} store={stores.find((store) => store.instanceId === component.componentsStore)} />,
          }))}
        />
      )}
    </Card>
  )
}

/**
 * The same after a change, so the component stays open: only session plugins share an id, and they keep their type.
 */
function keyOf({ changeable }: ComponentKind, { settings }: DescribedComponent, index: number): string {
  if (!changeable) return String(index)
  return changeable === 'session-plugin' ? `${String(settings.type)} ${String(settings.instanceId)}` : String(settings.instanceId)
}

interface ComponentProps {
  engineId: string
  kind?: ChangeableKind
  component: DescribedComponent
  store?: Store
}

function Component({ engineId, kind, component, store }: ComponentProps) {
  return (
    <Flex vertical gap={12}>
      <ComponentGuides engineId={engineId} settings={component.settings} />
      <Users engineId={engineId} {...component} />
      {store && <Typography.Text type="secondary">Held by components store {store.instanceId}, which {afterRestart(store.persistent)}</Typography.Text>}
      {component.pluginTypes && <Typography.Text type="secondary">Plugin type: {component.pluginTypes.map(simpleName).join(', ')}</Typography.Text>}
      <ComponentSettings engineId={engineId} component={component} kind={store && kind} />
    </Flex>
  )
}
