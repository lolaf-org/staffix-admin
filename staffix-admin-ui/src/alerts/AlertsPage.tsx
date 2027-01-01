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
import { Alert, Empty, Flex, Skeleton, Table, Typography } from 'antd'
import { useNavigate } from 'react-router'
import type { Schemas } from '../api/client'
import { sessionRoute, useAlerts } from '../api/queries'
import { AlertLevelTag } from './AlertLevelTag'
import { AlertSince } from './AlertSince'
import { ClearAlertButton, ClearComponentAlertButton } from './ClearAlertButton'
import { RunbookLink } from './RunbookLink'

type ActiveAlert = Schemas['ActiveAlert']

/**
 * Null for an alert of an engine component, such as its high availability, which belongs to no session.
 */
function sessionRefOf(alert: ActiveAlert) {
  return alert.sessionListed && alert.group != null && alert.sessionId != null
    ? { engineId: alert.engineId, group: alert.group, sessionId: alert.sessionId }
    : null
}

/**
 * Every engine's ongoing alerts in one table, as the console receives them: the worst first, then the oldest.
 */
export function AlertsPage() {
  const alerts = useAlerts()
  const navigate = useNavigate()

  if (alerts.isPending) return <Skeleton active />
  if (alerts.isError) return <Alert type="error" title={alerts.error.message} />

  const now = Date.now()
  return (
    <Flex vertical gap={16}>
      {alerts.data.unavailableEngineIds.length > 0 && (
        <Alert
          type="warning"
          showIcon
          title={`Alerts unknown for ${alerts.data.unavailableEngineIds.join(', ')}: the engine does not answer`}
        />
      )}
      <Table<ActiveAlert>
        size="small"
        rowKey={(alert) => `${alert.engineId}/${alert.component ?? `${alert.group}/${alert.sessionId}`}/${alert.probe}`}
        dataSource={alerts.data.alerts}
        pagination={false}
        locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="No ongoing alert" /> }}
        onRow={(alert) => {
          const sessionRef = sessionRefOf(alert)
          if (sessionRef) {
            return { onClick: () => navigate({ pathname: sessionRoute(sessionRef), search: '?tab=alerts' }), style: { cursor: 'pointer' } }
          }
          return alert.component === 'ha' || alert.component == null ? { onClick: () => navigate('/ha'), style: { cursor: 'pointer' } } : {}
        }}
        columns={[
          { title: 'Level', dataIndex: 'level', width: 100, render: (level: ActiveAlert['level']) => <AlertLevelTag level={level} /> },
          { title: 'Engine', dataIndex: 'engineId', onCell: () => ({ style: { whiteSpace: 'nowrap' } }) },
          {
            title: 'Session or component',
            render: (_, alert) => alert.component != null ? (
              <Typography.Text style={{ whiteSpace: 'nowrap' }}>
                {alert.component}<Typography.Text type="secondary"> component</Typography.Text>
              </Typography.Text>
            ) : (
              <Typography.Text style={{ whiteSpace: 'nowrap' }}>
                {alert.group}.{alert.sessionId}
                {alert.configId !== alert.sessionId && <Typography.Text type="secondary"> on {alert.configId}</Typography.Text>}
                {!alert.sessionListed && <Typography.Text type="secondary"> stored on {alert.engineId}</Typography.Text>}
              </Typography.Text>
            ),
          },
          {
            title: 'Probe',
            onCell: () => ({ style: { whiteSpace: 'nowrap' } }),
            render: (_, alert) => (
              <>
                <Typography.Text code>{alert.probe}</Typography.Text>
                <div><RunbookLink url={alert.runbookUrl} /></div>
              </>
            ),
          },
          { title: 'Message', dataIndex: 'message', onCell: () => ({ style: { overflowWrap: 'anywhere' } }) },
          {
            title: 'Since',
            dataIndex: 'since',
            render: (since: string) => <AlertSince since={since} now={now} />,
          },
          {
            width: 80,
            render: (_, alert) => {
              const sessionRef = sessionRefOf(alert)
              if (sessionRef) return <ClearAlertButton sessionRef={sessionRef} probe={alert.probe} />
              return alert.component != null && <ClearComponentAlertButton engineId={alert.engineId} component={alert.component} probe={alert.probe} />
            },
          },
        ]}
      />
    </Flex>
  )
}
