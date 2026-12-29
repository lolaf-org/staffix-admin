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
/**
 * Names a rule cannot phrase: FIX field names operators know as written, and words the rule would split.
 */
const LABELS: Record<string, string> = {
  fixTSession: 'FIXT session',
  heartBeatInterval: 'Heartbeat interval',
  senderCompID: 'SenderCompID',
  senderSubID: 'SenderSubID',
  senderLocationID: 'SenderLocationID',
  targetCompID: 'TargetCompID',
  targetSubID: 'TargetSubID',
  targetLocationID: 'TargetLocationID',
  advertiseMsgTypeGrpOnLogon: 'Advertise MsgTypeGrp on logon',
  enabledLogonNextExpectedMsgSeqNum: 'NextExpectedMsgSeqNum on logon',
  resetSeqNumOnLogon: 'Reset sequence numbers on logon',
  probeTestReqIdPrefix: 'Probe TestReqID prefix',
  expectedDeliverToCompIds: 'Expected DeliverToCompIDs',
  expectedOnBehalfOfCompIds: 'Expected OnBehalfOfCompIDs',
  validateCompId: 'Validate CompIDs',
  validateBeginString: 'Validate BeginString',
  nonStopSchedules: 'Non-stop schedules',
}

const WORDS: Record<string, string> = {
  id: 'ID',
  ids: 'IDs',
  fix: 'FIX',
  rtt: 'RTT',
  cod: 'COD',
  ema: 'EMA',
  otlp: 'OTLP',
  http: 'HTTP',
  grpc: 'gRPC',
  url: 'URL',
  urls: 'URLs',
  ssl: 'SSL',
  w3c: 'W3C',
  api: 'API',
  tls: 'TLS',
  jdbc: 'JDBC',
  mac: 'MAC',
}

/**
 * `logInOrOutResponseTimeout` reads as "Log in or out response timeout"; abbreviations stay capitals.
 */
export function humanize(name: string): string {
  if (LABELS[name]) return LABELS[name]
  const words = name.replace(/([a-z0-9])([A-Z])/g, '$1 $2').replace(/([A-Z]+)([A-Z][a-z])/g, '$1 $2').toLowerCase().split(' ')
  const label = words.map((word) => WORDS[word] ?? word).join(' ')
  return words[0]! in WORDS ? label : label.charAt(0).toUpperCase() + label.slice(1)
}
