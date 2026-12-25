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
import { Flex, Tag, Typography } from 'antd'
import { Link } from 'react-router'
import { sessionRoute, useGroups } from '../api/queries'
import type { DescribedComponent, SessionName } from './kinds'

/**
 * How much uses the component, for a glance over the list.
 */
export function UsersTags({ usedBy, usedByHighAvailability }: DescribedComponent) {
  if (!usedBy) return null
  return (
    <>
      {usedBy.length > 0 && <Tag color="blue">{usedBy.length === 1 ? '1 session' : `${usedBy.length} sessions`}</Tag>}
      {usedByHighAvailability && <Tag color="purple">high availability</Tag>}
      {usedBy.length === 0 && !usedByHighAvailability && <Tag>not used</Tag>}
    </>
  )
}

/**
 * The sessions whose settings choose the component, by group. One the engine does not run has no page to link to.
 */
export function Users({ engineId, usedBy, usedByHighAvailability }: DescribedComponent & { engineId: string }) {
  const groups = useGroups(engineId)
  const runs = ({ group, name }: SessionName) => groups.data?.some((each) => each.group === group && each.sessions.some((session) => session.id === name))
  if (!usedBy || (usedBy.length === 0 && !usedByHighAvailability)) return null
  const usingGroups = [...new Set(usedBy.map((session) => session.group))]
  return (
    <div>
      <Typography.Text strong>Used by</Typography.Text>
      <Flex vertical gap={2} style={{ maxHeight: 200, overflowY: 'auto', marginTop: 4 }}>
        {usedByHighAvailability && <span>High availability, so it can be neither replaced nor removed</span>}
        {usingGroups.map((group) => (
          <Flex key={group} wrap gap={8}>
            <Typography.Text type="secondary">{group}</Typography.Text>
            {usedBy.filter((session) => session.group === group).map((session) => (runs(session)
              ? <Link key={session.name} to={sessionRoute({ engineId, group, sessionId: session.name })}>{session.name}</Link>
              : <span key={session.name} title="The engine does not run this session">{session.name}</span>))}
          </Flex>
        ))}
      </Flex>
    </div>
  )
}
