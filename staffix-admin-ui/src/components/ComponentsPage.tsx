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
import { Alert, Card, Collapse, Empty, Flex, Select, Skeleton, Space, Typography } from 'antd'
import { useSearchParams } from 'react-router'
import { useEngineComponents, useEngines } from '../api/queries'
import type { JsonObject } from '../settings/schema'
import { ComponentGuides } from './ComponentGuides'
import { Users, UsersTags } from './ComponentUsers'
import { describe, kindsOf, typeChain, type ComponentKind, type DescribedComponent } from './kinds'
import { SettingsView } from './SettingsView'

/**
 * What each engine runs with, read-only. The engine lives in the URL, so a view can be shared.
 */
export function ComponentsPage() {
  const engines = useEngines()
  const [params, setParams] = useSearchParams()
  const engineId = params.get('engine') ?? engines.data?.[0]?.engineId

  if (engines.isPending) return <Skeleton active />
  if (engines.isError) return <Alert type="error" title={engines.error.message} />

  return (
    <Flex vertical gap={16}>
      <Flex wrap gap={12} align="center">
        <Select
          placeholder="Engine"
          value={engineId}
          onChange={(value) => setParams({ engine: value }, { replace: true })}
          options={engines.data.map((engine) => ({ value: engine.engineId, label: engine.engineId }))}
          style={{ width: 240 }}
          aria-label="Engine"
        />
        <Typography.Text type="secondary">Read only</Typography.Text>
      </Flex>
      {engineId ? <EngineComponents key={engineId} engineId={engineId} /> : <Empty description="No engine has announced itself yet" />}
    </Flex>
  )
}

function EngineComponents({ engineId }: { engineId: string }) {
  const components = useEngineComponents(engineId)

  if (components.isPending) return <Skeleton active />
  if (components.isError) return <Alert type="error" title={components.error.message} />

  const byKind = components.data as Record<string, JsonObject[]>
  const stores = (byKind.componentsStores ?? []) as unknown as ComponentsStore[]
  return kindsOf(byKind).map((kind) => (kind.key === 'componentsStores'
    ? <StoresCard key={kind.key} kind={kind} stores={stores} />
    : <KindCard key={kind.key} engineId={engineId} kind={kind} stores={stores} />))
}

interface ComponentsStore {
  instanceId: string
  persistent: boolean
}

/**
 * What holds the components that can change while the engine runs.
 */
function StoresCard({ kind, stores }: { kind: ComponentKind; stores: ComponentsStore[] }) {
  return (
    <Card size="small" title={kind.label}>
      <Flex vertical gap={4}>
        {stores.length === 0 && <Typography.Text type="secondary">{kind.none}</Typography.Text>}
        {stores.map((store) => (
          <Space key={store.instanceId} wrap>
            <Typography.Text strong>{store.instanceId}</Typography.Text>
            <Typography.Text type="secondary">{afterRestart(store)}</Typography.Text>
          </Space>
        ))}
      </Flex>
    </Card>
  )
}

function afterRestart(store: ComponentsStore): string {
  return store.persistent ? 'keeps changes when the engine restarts' : 'keeps changes in memory: the engine forgets them when it restarts'
}

function KindCard({ engineId, kind, stores }: { engineId: string; kind: ComponentKind; stores: ComponentsStore[] }) {
  return (
    <Card size="small" title={kind.label}>
      {kind.components.length === 0 ? (
        <Typography.Text type="secondary">{kind.none}</Typography.Text>
      ) : (
        <Collapse
          size="small"
          destroyOnHidden
          items={kind.components.map(describe).map((component, index) => ({
            key: index,
            label: (
              <Space wrap>
                <Typography.Text strong>{String(component.settings.instanceId ?? 'default')}</Typography.Text>
                <Typography.Text type="secondary">{typeChain(component.settings).join(' → ')}</Typography.Text>
                <UsersTags {...component} />
              </Space>
            ),
            children: <Component engineId={engineId} component={component} store={stores.find((store) => store.instanceId === component.componentsStore)} />,
          }))}
        />
      )}
    </Card>
  )
}

function Component({ engineId, component, store }: { engineId: string; component: DescribedComponent; store?: ComponentsStore }) {
  return (
    <Flex vertical gap={12}>
      {component.componentsStore !== undefined && <ComponentGuides engineId={engineId} settings={component.settings} />}
      <Users engineId={engineId} {...component} />
      {store && <Typography.Text type="secondary">Held by components store {store.instanceId}, which {afterRestart(store)}</Typography.Text>}
      <SettingsView settings={component.settings} />
    </Flex>
  )
}
