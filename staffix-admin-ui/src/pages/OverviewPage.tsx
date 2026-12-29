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
import { Alert, Card, Empty, Flex, Input, Select, Skeleton, Space, Tag, Tooltip, Typography, theme } from 'antd'
import { CaretDownOutlined, CaretRightOutlined, PlusOutlined } from '@ant-design/icons'
import { useState } from 'react'
import { Link, Outlet, useLocation, useNavigate, useParams } from 'react-router'
import type { Schemas } from '../api/client'
import { sessionRoute, useEngineAlerts, useEngines, useGroups, useHaPairs } from '../api/queries'
import { useFolded } from '../layout/useFolded'
import { NodeTag } from '../ha/NodeTag'
import { leaderOf, needsAttention, notLeadingReason, pairOf, replicationState, shownNode, type HaPair } from '../ha/pairs'
import { STATUS_LABELS, STATUSES, type Status } from '../sessions/status'
import { AddSessionModal } from '../sessions/AddSessionModal'
import { StatusBadge } from '../sessions/StatusBadge'
import { SessionBox } from '../sessions/SessionBox'
import { useSessionFilters } from '../sessions/filters'
import { WriteBlock, WriteButton } from '../sessions/WriteButton'
import { AlertBell, UnknownAlertsPill } from '../alerts/AlertBell'
import { useEnginesWithUnknownAlerts } from '../alerts/unknown'
import { ALERT_LEVEL_LABELS, ALERT_LEVELS, worstLevel, type AlertLevel } from '../alerts/levels'

export function OverviewPage() {
  const engines = useEngines()
  const pairs = useHaPairs()
  const filters = useSessionFilters()

  if (!engines.data) return engines.isError ? <Alert type="error" title={engines.error.message} /> : <Skeleton active />

  const isSelected = (engineId: string) => filters.engines.length === 0 || filters.engines.includes(engineId)
  const cards = engines.data.flatMap((engine): { engine: Schemas['Engine']; pair?: HaPair }[] => {
    const pair = pairOf(pairs.data ?? [], engine.engineId)
    if (!pair) return isSelected(engine.engineId) ? [{ engine }] : []
    const shownInPairCard = shownNode(pair).engineId === engine.engineId
    return shownInPairCard && pair.nodes.some((node) => isSelected(node.engineId)) ? [{ engine, pair }] : []
  })

  return (
    <Flex vertical gap={16}>
      {engines.isError && <Alert type="error" title={engines.error.message} />}
      <Flex wrap gap={8}>
        <Input.Search
          placeholder="Group, session, instance or comp id"
          allowClear
          defaultValue={filters.text}
          onChange={(e) => filters.setText(e.target.value)}
          style={{ width: 320, maxWidth: '100%' }}
        />
        <Select<Status[]>
          mode="multiple"
          allowClear
          placeholder="Any status"
          value={filters.statuses}
          onChange={filters.setStatuses}
          options={STATUSES.map((s) => ({ value: s, label: <StatusBadge status={s} /> }))}
          style={{ minWidth: 220, maxWidth: '100%' }}
        />
        <Select<AlertLevel[]>
          mode="multiple"
          allowClear
          placeholder="With or without alerts"
          value={filters.alertLevels}
          onChange={filters.setAlertLevels}
          options={ALERT_LEVELS.map((level) => ({ value: level, label: `In alert, worst ${ALERT_LEVEL_LABELS[level].toLowerCase()}` }))}
          style={{ minWidth: 240, maxWidth: '100%' }}
        />
        <Select<string[]>
          mode="multiple"
          allowClear
          placeholder="Any engine"
          value={filters.engines}
          onChange={filters.setEngines}
          options={engines.data.map((e) => ({ value: e.engineId, label: e.engineId }))}
          style={{ minWidth: 200, maxWidth: '100%' }}
        />
      </Flex>
      {cards.length === 0 && <Empty description="No engine has announced itself yet" />}
      {cards.map(({ engine, pair }) => (
        <EngineCard key={pair?.name ?? engine.engineId} engine={engine} pair={pair} />
      ))}
      <Outlet />
    </Flex>
  )
}

function EngineCard({ engine, pair }: { engine: Schemas['Engine']; pair?: HaPair }) {
  const groups = useGroups(engine.engineId)
  const filters = useSessionFilters()
  const [adding, setAdding] = useState(false)
  const [folded, toggleFolded] = useFolded(pair?.name ?? engine.engineId)
  const leader = pair && leaderOf(pair)
  const alertsUnknown = useEnginesWithUnknownAlerts().has(engine.engineId) || groups.isError

  const shown = (groups.data ?? [])
    .map((group) => ({ ...group, sessions: group.sessions.filter((session) => filters.matches(session, !alertsUnknown)) }))
    .filter((group) => group.sessions.length > 0)
  const counts = STATUSES.map((status) => ({
    status,
    count: (groups.data ?? []).flatMap((g) => g.sessions).filter((s) => s.status === status).length,
  }))
  const sessions = (groups.data ?? []).flatMap((g) => g.sessions)
  const alerts = useEngineAlerts(engine.engineId, sessions.some((s) => s.alertCount > 0))
  const alertsBySession = new Map<string, Schemas['ActiveAlert'][]>()
  for (const alert of alerts.data ?? []) {
    const key = `${alert.group}.${alert.sessionId}`
    alertsBySession.set(key, [...(alertsBySession.get(key) ?? []), alert])
  }
  const replications = pair?.name ? sessions.map((s) => replicationState(pair, s.group, s.id)) : []
  const notReplicating = replications.filter(needsAttention)
  const alertCounts = ALERT_LEVELS.map((level) => ({
    level,
    count: sessions.filter((s) => s.alertLevel === level).length,
  })).filter(({ count }) => count > 0)

  return (
    <Card
      size="small"
      styles={{ body: folded ? { display: 'none' } : undefined }}
      title={
        <Space wrap>
          <span
            role="button"
            aria-expanded={!folded}
            aria-label={folded ? 'Show sessions' : 'Hide sessions'}
            onClick={toggleFolded}
            style={{ cursor: 'pointer' }}
          >
            {folded ? <CaretRightOutlined /> : <CaretDownOutlined />}
          </span>
          {pair?.name ? (
            <span>
              <Typography.Text type="secondary">HA group: </Typography.Text>
              <Link to="/ha"><Typography.Text strong>{pair.name}</Typography.Text></Link>
            </span>
          ) : (
            <>
              <span>
                <Typography.Text type="secondary">Fix engine: </Typography.Text>
                <Tooltip title={engine.staffixVersion ? `staffix ${engine.staffixVersion}` : 'staffix version unknown'}>
                  <Typography.Text strong>{engine.engineId}</Typography.Text>
                </Tooltip>
              </span>
              {engine.reachable ? <Tag color="success">reachable</Tag> : <Tag color="error">unreachable</Tag>}
            </>
          )}
          {pair?.nodes.map((node) => <NodeTag key={node.engineId} node={node} leads={node === leader} />)}
          {notReplicating.length > 0 && (
            <Tag color={notReplicating.some((replication) => replication.health === 'error') ? 'error' : 'warning'}>
              {notReplicating.length} session{notReplicating.length > 1 ? 's' : ''} not replicating
            </Tag>
          )}
        </Space>
      }
      extra={
        <Space>
          {counts.map(({ status, count }) => (
            <StatusBadge key={status} status={status} text={count} title={STATUS_LABELS[status]} />
          ))}
          {alertsUnknown && <UnknownAlertsPill />}
          {!alertsUnknown && alertCounts.map(({ level, count }) => {
            const filtering = filters.alertLevels.length === 1 && filters.alertLevels[0] === level
            return (
              <AlertBell
                key={level}
                level={level}
                count={count}
                active={filtering}
                tooltip={`${count} session${count > 1 ? 's' : ''} in alert, worst ${ALERT_LEVEL_LABELS[level].toLowerCase()}: ${filtering ? 'click to show all sessions' : 'click to show only them'}`}
                onClick={() => filters.setAlertLevels(filtering ? [] : [level])}
              />
            )
          })}
          <WriteBlock value={pair && notLeadingReason([pair], engine.engineId)}>
            <WriteButton size="small" icon={<PlusOutlined />} onConfirm={() => setAdding(true)}>
              Acceptor session
            </WriteButton>
          </WriteBlock>
          <AddSessionModal engineId={engine.engineId} open={adding} onClose={() => setAdding(false)} groups={groups.data ?? []} />
        </Space>
      }
    >
      {pair && !leader && <Alert type="warning" title="No leader: sessions shown as last known" style={{ marginBottom: 12 }} />}
      {pair && !pair.name && <Alert type="info" title="High availability without a pair name: set pairName, the same on every node, to group this node with the others" style={{ marginBottom: 12 }} />}
      {groups.isPending && <Skeleton active paragraph={{ rows: 2 }} />}
      {groups.isError && <Alert type="error" title={groups.error.message} />}
      {groups.isSuccess && shown.length === 0 && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="No matching session" />}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(min(100%, 480px), 1fr))', gap: 12 }}>
        {shown.map((group) => (
          <GroupBox key={group.group} engineId={engine.engineId} group={group} alertsBySession={alertsBySession} stale={alertsUnknown} pair={pair?.name ? pair : undefined} />
        ))}
      </div>
    </Card>
  )
}

interface GroupBoxProps {
  engineId: string
  group: Schemas['SessionGroup']
  alertsBySession: Map<string, Schemas['ActiveAlert'][]>
  /**
   * The engine does not answer: its sessions are shown as last known.
   */
  stale: boolean
  /**
   * Named pairs only: an unnamed node's follower is unknown.
   */
  pair?: HaPair
}

function GroupBox({ engineId, group, alertsBySession, stale, pair }: GroupBoxProps) {
  const { token } = theme.useToken()
  const navigate = useNavigate()
  const location = useLocation()
  const selected = useParams()
  const groupLevel = worstLevel(group.sessions.map((s) => s.alertLevel))
  const groupAlertCount = group.sessions.reduce((total, s) => total + s.alertCount, 0)

  return (
    <section
      aria-label={`Group ${group.group}`}
      style={{
        border: `1px dashed ${token.colorBorder}`,
        borderRadius: token.borderRadiusLG,
        padding: 12,
        background: token.colorFillQuaternary,
      }}
    >
      <Flex gap={6} align="center" style={{ marginBottom: 8 }}>
        <Typography.Text type="secondary" style={{ fontSize: 11, textTransform: 'uppercase', letterSpacing: '0.06em' }}>
          group
        </Typography.Text>
        <Typography.Text strong style={{ fontSize: 15 }}>
          {group.group}
        </Typography.Text>
        {!stale && groupLevel && <AlertBell level={groupLevel} count={groupAlertCount} tooltip={`${groupAlertCount} alert${groupAlertCount > 1 ? 's' : ''} in this group`} />}
      </Flex>
      <Flex wrap gap={8} align="flex-start">
        {group.sessions.map((session) => {
          const ref = { engineId, group: group.group, sessionId: session.id }
          return (
            <SessionBox
              key={session.id}
              session={session}
              alerts={alertsBySession.get(`${group.group}.${session.id}`) ?? []}
              stale={stale}
              replication={pair && replicationState(pair, group.group, session.id)}
              selected={selected.engineId === engineId && selected.group === group.group && selected.sessionId === session.id}
              onClick={() => navigate({ pathname: sessionRoute(ref), search: location.search })}
            />
          )
        })}
      </Flex>
    </section>
  )
}
