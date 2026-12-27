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
import { Flex } from 'antd'
import type { ReactNode } from 'react'
import type { ComponentRef } from '../api/queries'
import type { JsonObject } from '../settings/json'
import { RemoveButton } from './RemoveButton'
import { SettingsView } from './SettingsView'

interface Props {
  componentRef: ComponentRef
  sessions: number
  settings: JsonObject
  /**
   * Why no form can change it.
   */
  reason: ReactNode
}

/**
 * A component the engine lets change but no form can: it is shown, and can still be removed.
 */
export function UneditableComponent({ componentRef, sessions, settings, reason }: Props) {
  return (
    <Flex vertical gap={12}>
      <Flex><RemoveButton componentRef={componentRef} sessions={sessions} /></Flex>
      {reason}
      <SettingsView engineId={componentRef.engineId} settings={settings} />
    </Flex>
  )
}
