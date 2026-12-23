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
import { kindsOf, typeChain, type ComponentKind } from './kinds'
import { SettingsView } from './SettingsView'

/**
 * What each engine is built with, read-only. The engine lives in the URL, so a view can be shared.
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
        <Typography.Text type="secondary">Read only: components are set when the engine is built</Typography.Text>
      </Flex>
      {engineId ? <EngineComponents key={engineId} engineId={engineId} /> : <Empty description="No engine has announced itself yet" />}
    </Flex>
  )
}

function EngineComponents({ engineId }: { engineId: string }) {
  const components = useEngineComponents(engineId)

  if (components.isPending) return <Skeleton active />
  if (components.isError) return <Alert type="error" title={components.error.message} />

  return kindsOf(components.data as Record<string, JsonObject[]>).map((kind) => <KindCard key={kind.key} kind={kind} />)
}

function KindCard({ kind }: { kind: ComponentKind }) {
  return (
    <Card size="small" title={kind.label}>
      {kind.components.length === 0 ? (
        <Typography.Text type="secondary">{kind.none}</Typography.Text>
      ) : (
        <Collapse
          size="small"
          destroyOnHidden
          items={kind.components.map((settings, index) => ({
            key: index,
            label: (
              <Space wrap>
                <Typography.Text strong>{String(settings.instanceId ?? 'default')}</Typography.Text>
                <Typography.Text type="secondary">{typeChain(settings).join(' → ')}</Typography.Text>
              </Space>
            ),
            children: <SettingsView settings={settings} />,
          }))}
        />
      )}
    </Card>
  )
}
