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
import { Button, Modal } from 'antd'
import type { ReactNode } from 'react'

interface Props {
  title: string
  open: boolean
  /**
   * The choice being carried out.
   */
  saving?: 'restart' | 'later'
  /**
   * For a change that cannot wait for the next connection.
   */
  restartOnly?: boolean
  onCancel: () => void
  onChoose: (restart: boolean) => void
  children: ReactNode
}

/**
 * Asks when live sessions take up a change: now, by a restart, or when they next connect.
 */
export function RestartModal({ title, open, saving, restartOnly, onCancel, onChoose, children }: Props) {
  return (
    <Modal
      title={title}
      open={open}
      onCancel={onCancel}
      footer={[
        <Button key="cancel" onClick={onCancel}>Cancel</Button>,
        !restartOnly && (
          <Button key="later" loading={saving === 'later'} disabled={saving === 'restart'} onClick={() => onChoose(false)}>At next connection</Button>
        ),
        <Button key="restart" type="primary" danger loading={saving === 'restart'} disabled={saving === 'later'} onClick={() => onChoose(true)}>Restart now</Button>,
      ]}
    >
      {children}
    </Modal>
  )
}

/**
 * What a mutation given the choice is carrying out.
 */
export function savingOf({ isPending, variables }: { isPending: boolean; variables?: { restart: boolean } }): Props['saving'] {
  if (!isPending) return undefined
  return variables?.restart ? 'restart' : 'later'
}
