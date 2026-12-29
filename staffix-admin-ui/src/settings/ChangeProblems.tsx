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
import { Alert } from 'antd'
import { ApiError } from '../api/client'

interface Props {
  /**
   * What the form itself refuses.
   */
  invalid: string[]
  /**
   * What the engine answered.
   */
  error: Error | null
}

/**
 * Why settings were not saved.
 */
export function ChangeProblems({ invalid, error }: Props) {
  return (
    <>
      {invalid.length > 0 && <Alert type="error" title="Fix these fields first" description={<ProblemsList problems={invalid} />} />}
      {error && (
        <Alert
          type="error"
          title={error.message}
          description={error instanceof ApiError && error.problems.length > 0 ? <ProblemsList problems={error.problems} /> : undefined}
        />
      )}
    </>
  )
}

function ProblemsList({ problems }: { problems: string[] }) {
  return (
    <ul style={{ margin: 0, paddingLeft: 20 }}>
      {problems.map((problem) => (
        <li key={problem}>{problem}</li>
      ))}
    </ul>
  )
}
