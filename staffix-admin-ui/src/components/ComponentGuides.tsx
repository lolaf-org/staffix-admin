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
import { Collapse, Flex, Typography } from 'antd'
import type { ReactNode } from 'react'
import { componentTypesIn, useComponentSchemas } from '../api/queries'
import type { JsonObject } from '../settings/json'
import { typeName } from './kinds'

/**
 * What the component is, then staffix's advice on it and on those it wraps, folded. A type that does not describe itself
 * has none.
 */
export function ComponentGuides({ engineId, settings }: { engineId: string; settings: JsonObject }) {
  const { schemaOf } = useComponentSchemas(engineId, settings)
  const guided = componentTypesIn(settings).flatMap((type) => {
    const about = schemaOf(type)?.['x-staffix']
    return about?.guide ? [{ type, guide: about.guide, jvmFlags: about.jvmFlags ?? [] }] : []
  })
  if (guided.length === 0) return null
  return (
    <Flex vertical gap={8}>
      <Typography.Text>{guided[0]!.guide.summary}</Typography.Text>
      <Collapse
        size="small"
        items={guided.map(({ type, guide, jvmFlags }, index) => ({
          key: type,
          label: `Guide to ${typeName(type)}`,
          children: (
            <Flex vertical gap={12}>
              {index > 0 && guide.summary}
              <Advice title="In production" entries={guide.production} />
              <Advice title="How it behaves" entries={guide.behaviour} />
              <Advice title="When something is wrong" entries={guide.failures?.map(({ symptom, fix }) => <><Typography.Text strong>{symptom}</Typography.Text> {fix}</>)} />
              <Advice title="JVM options the engine must be started with" entries={jvmFlags.map((flag) => <Typography.Text code>{flag}</Typography.Text>)} />
            </Flex>
          ),
        }))}
      />
    </Flex>
  )
}

function Advice({ title, entries = [] }: { title: string; entries?: ReactNode[] }) {
  if (entries.length === 0) return null
  return (
    <div>
      <Typography.Text strong>{title}</Typography.Text>
      <ul style={{ margin: '4px 0 0', paddingLeft: 20 }}>
        {entries.map((entry, index) => <li key={index}>{entry}</li>)}
      </ul>
    </div>
  )
}
