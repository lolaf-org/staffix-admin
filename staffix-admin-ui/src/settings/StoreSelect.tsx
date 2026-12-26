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
import { Form, Select, Tag } from 'antd'

export interface Store {
  instanceId: string
  persistent: boolean
}

interface Props {
  label: string
  stores: Store[]
  value?: string
  onChange: (instanceId: string) => void
}

/**
 * Chooses the store to keep a new session or component in.
 */
export function StoreSelect({ label, stores, value, onChange }: Props) {
  return (
    <Form.Item label={label} required>
      <Select
        value={value}
        onChange={onChange}
        options={stores.map(({ instanceId, persistent }) => ({
          value: instanceId,
          label: <>{instanceId} {!persistent && <Tag>kept in memory, lost on restart</Tag>}</>,
        }))}
      />
    </Form.Item>
  )
}

/**
 * One that keeps changes when the engine restarts, when there is one.
 */
export function preferredStore(stores: Store[]): string | undefined {
  return (stores.find((store) => store.persistent) ?? stores[0])?.instanceId
}
