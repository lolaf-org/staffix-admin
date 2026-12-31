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
import { Alert, Button, Tooltip } from 'antd'
import { isConflict } from '../api/client'
import type { ComponentTestResult } from '../api/queries'

export function TestButton({ testing, disabled, onTest }: { testing: boolean; disabled: boolean; onTest: () => void }) {
  return (
    <Tooltip title="The engine tries these settings, such as connecting to the database, and changes nothing">
      <Button disabled={disabled} loading={testing} onClick={onTest}>Test</Button>
    </Tooltip>
  )
}

/**
 * What the last test found, until the settings change. A failed test is a warning only: the settings can still be saved.
 */
export function TestResult({ result, error }: { result?: ComponentTestResult; error: Error | null }) {
  if (error) return isConflict(error)
    ? <Alert type="warning" showIcon title="The test failed" description={error.message} />
    : <Alert type="error" showIcon title="The test could not run" description={error.message} />
  if (!result) return null
  return result.tried
    ? <Alert type="success" showIcon title="The test passed" description={result.tried} />
    : <Alert type="info" showIcon title="The settings are valid, and there is nothing to connect to" />
}
