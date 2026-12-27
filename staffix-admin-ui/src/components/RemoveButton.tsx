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
import { DeleteOutlined } from '@ant-design/icons'
import { App } from 'antd'
import { useRemoveComponent, type ComponentRef } from '../api/queries'
import { WriteBlock, WriteButton } from '../sessions/WriteButton'

const USED_BY_SESSIONS = 'Sessions use it: have them name another first'

/**
 * Off, saying why, for what the engine would refuse; it refuses more, such as removing the last message store.
 */
export function RemoveButton({ componentRef, sessions }: { componentRef: ComponentRef; sessions: number }) {
  const remove = useRemoveComponent(componentRef)
  const { message } = App.useApp()
  return (
    <WriteBlock value={sessions > 0 ? USED_BY_SESSIONS : undefined}>
      <WriteButton danger icon={<DeleteOutlined />} loading={remove.isPending} confirm={`Remove ${componentRef.instanceId} from ${componentRef.engineId}?`}
                   onConfirm={() => remove.mutate(undefined, { onError: (error) => message.error(error.message) })}>
        Remove
      </WriteButton>
    </WriteBlock>
  )
}
