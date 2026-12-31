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
import { keepPreviousData, queryOptions, useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query'
import { App } from 'antd'
import { useState } from 'react'
import { api, call, csrfHeader, isNotFound, ApiError, type Schemas } from './client'
import { isObject, type JsonObject, type JsonValue } from '../settings/json'
import type { JsonSchema, SchemaOf } from '../settings/schema'
import type { paths } from './schema'

const POLL_INTERVAL_MS = 2000

export function useCurrentUser() {
  return useQuery({
    queryKey: ['me'],
    queryFn: () => call(api.GET('/api/me')),
    retry: false,
    staleTime: Infinity,
  })
}

export function useCanWrite(): boolean {
  return useCurrentUser().data?.roles.includes('WRITER') ?? false
}

export function useEngines() {
  return useQuery({
    queryKey: ['engines'],
    queryFn: () => call(api.GET('/api/engines')),
    refetchInterval: POLL_INTERVAL_MS,
  })
}

/**
 * The first engine there was when the page opened: one that sorts before it later does not take its place.
 */
export function useInitialEngine(): string | undefined {
  const first = useEngines().data?.[0]?.engineId
  const [initial, setInitial] = useState<string>()
  if (initial === undefined && first !== undefined) setInitial(first)
  return initial ?? first
}

export function useHaPairs() {
  return useQuery({
    queryKey: ['ha', 'pairs'],
    queryFn: () => call(api.GET('/api/ha/pairs')),
    refetchInterval: POLL_INTERVAL_MS,
  })
}

const HA_ENGINE = '/api/ha/engines/{engineId}'

const SWITCHOVER_MESSAGES: Record<Schemas['SwitchoverResult']['outcome'], string> = {
  TRANSFERRED: 'Leadership switched over',
  NO_FOLLOWER_IN_SYNC: 'Not switched over: no sync follower is in sync',
  FOLLOWER_STORE_BEHIND: 'Not switched over: the sync followers have too much left to store, the sessions stayed here',
  ELECTION_REFUSES_SUCCESSOR: 'Not switched over: the election will not let the follower lead, as in maintenance; the sessions stayed here',
  NOT_HANDED_OVER: 'Not switched over: the follower did not take every write, the sessions resumed here',
  NOT_TRANSFERRED: 'Not switched over: the election did not move leadership, the sessions resumed here',
}

function useHaMutation<V, R>(mutationFn: (variables: V) => Promise<R>, report: (result: R, message: ReturnType<typeof App.useApp>['message']) => void) {
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  return useMutation({
    mutationFn,
    onSuccess: (result) => {
      report(result, message)
      return Promise.all([
        queryClient.invalidateQueries({ queryKey: ['ha'] }),
        queryClient.invalidateQueries({ queryKey: ['groups'] }),
      ])
    },
    onError: (error) => message.error(error.message),
  })
}

export function useSwitchover(engineId: string) {
  return useHaMutation(
    (successor: string | undefined) => call(api.POST(`${HA_ENGINE}/switchover`, { params: { path: { engineId }, query: { to: successor } } })),
    ({ outcome }, message) => (outcome === 'TRANSFERRED' ? message.success : message.warning)(SWITCHOVER_MESSAGES[outcome]),
  )
}

export function useSetElectable(engineId: string) {
  return useHaMutation(
    (electable: boolean) => call(api.POST(`${HA_ENGINE}/electable`, { params: { path: { engineId } }, body: { electable } })),
    (_, message) => message.success(`Electability of ${engineId} changed`),
  )
}

export function useResync(engineId: string) {
  return useHaMutation(
    (_: undefined) => call(api.POST(`${HA_ENGINE}/resync`, { params: { path: { engineId } } })),
    (_, message) => message.success('Re-sync requested'),
  )
}

/**
 * Session ids are unique within their group only, so a session is always named by both.
 */
export interface SessionRef {
  engineId: string
  group: string
  sessionId: string
}

export function sessionPath(ref: SessionRef) {
  return { params: { path: ref } }
}

export function enginePath(engineId: string) {
  return { params: { path: { engineId } } }
}

export function sessionRoute(ref: SessionRef): string {
  return `/engines/${encodeURIComponent(ref.engineId)}/groups/${encodeURIComponent(ref.group)}/sessions/${encodeURIComponent(ref.sessionId)}`
}

export function useGroups(engineId: string | undefined) {
  return useQuery({
    queryKey: ['groups', engineId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/groups', enginePath(engineId!))),
    refetchInterval: POLL_INTERVAL_MS,
    enabled: engineId !== undefined,
  })
}

export function useSession(ref: SessionRef) {
  return useQuery({
    queryKey: ['groups', ref.engineId, ref.group, ref.sessionId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/groups/{group}/sessions/{sessionId}', sessionPath(ref))),
    refetchInterval: POLL_INTERVAL_MS,
    retry: false,
  })
}

/**
 * Every engine's ongoing alerts; the console reads an engine's again only when it reports a change.
 */
export function useAlerts() {
  return useQuery({
    queryKey: ['alerts'],
    queryFn: () => call(api.GET('/api/alerts')),
    refetchInterval: POLL_INTERVAL_MS,
  })
}

/**
 * Polled only while the engine has an alert, which is what its sessions' summaries tell.
 */
export function useEngineAlerts(engineId: string, enabled: boolean) {
  return useQuery({
    queryKey: ['alerts', engineId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/alerts', enginePath(engineId))),
    refetchInterval: POLL_INTERVAL_MS,
    enabled,
  })
}

/**
 * Live states, read from the engine on every call: used only while the session's alerts are shown.
 */
export function useSessionProbes(ref: SessionRef) {
  return useQuery({
    queryKey: ['probes', ref.engineId, ref.group, ref.sessionId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/groups/{group}/sessions/{sessionId}/probes', sessionPath(ref))),
    refetchInterval: POLL_INTERVAL_MS,
  })
}

export function useSessionSettings(ref: SessionRef, runningConfigId: string) {
  return useQuery({
    queryKey: ['settings', ref.engineId, ref.group, ref.sessionId, runningConfigId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/groups/{group}/sessions/{sessionId}/settings', sessionPath(ref))),
  })
}

/**
 * The engine's own: its staffix version defines the settings it accepts. Static for the engine's life.
 */
export function useSessionSettingsSchema(engineId: string) {
  return useQuery({
    queryKey: ['sessionSettingsSchema', engineId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/schemas/session-settings', enginePath(engineId))),
  })
}

export interface ComponentSchemas {
  schemaOf: SchemaOf
  /**
   * Why one could not be read, which says nothing of whether its type describes itself.
   */
  error?: Error
}

/**
 * The schemas of the types of component a document holds, its own included. A type that does not describe itself has none.
 * They are read again at each use, as they list the objects the engine's application registers.
 */
export function useComponentSchemas(engineId: string, document: JsonObject): ComponentSchemas {
  const types = componentTypesIn(document)
  const schemas = useQueries({
    queries: types.map((type) => ({
      queryKey: ['componentSchema', engineId, type],
      queryFn: () => readComponentSchema(engineId, type),
      retry: false,
    })),
  })
  return {
    schemaOf: (type) => schemas[types.indexOf(type)]?.data,
    error: schemas.find(({ data, error }) => data === undefined && error)?.error ?? undefined,
  }
}

/**
 * Null when there is none, as an answer to keep: a failed read starts over each time something else asks for it.
 */
async function readComponentSchema(engineId: string, type: string): Promise<JsonSchema | null> {
  try {
    return (await call(api.GET('/api/engines/{engineId}/schemas/components/{type}', { params: { path: { engineId, type } } }))) as JsonSchema
  } catch (error) {
    if (isNotFound(error)) return null
    throw error
  }
}

export type ComponentType = Schemas['ComponentType']

/**
 * Those the engine can add while it runs.
 */
export function useComponentTypes(engineId: string) {
  return useQuery({
    queryKey: ['componentTypes', engineId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/schemas/components', enginePath(engineId))),
  })
}

/**
 * A component an engine can change while it runs. The type tells apart session plugins sharing an instance id.
 */
export interface ComponentRef {
  engineId: string
  kind: string
  instanceId: string
  type?: string
}

const COMPONENT = '/api/engines/{engineId}/components/{kind}/{instanceId}'

function componentPath({ engineId, kind, instanceId }: ComponentRef) {
  return { engineId, kind, instanceId }
}

/**
 * The component's document as its store holds it, read again each time it is edited.
 */
export function useComponentDocument(ref: ComponentRef) {
  return useQuery({
    queryKey: ['componentDocument', ref.engineId, ref],
    queryFn: () => call(api.GET(COMPONENT, { params: { path: componentPath(ref), query: { type: ref.type } } })),
    gcTime: 0,
    refetchOnWindowFocus: false,
    retry: false,
  })
}

export function useAddComponent(engineId: string) {
  return useComponentMutation(engineId, ({ store, document }: { store: string; document: JsonObject }) =>
    call(api.POST('/api/engines/{engineId}/components-stores/{componentsStore}/components', {
      params: { path: { engineId, componentsStore: store } },
      body: document,
    })), 'Component added')
}

export interface ComponentReplacement {
  document: JsonObject
  restart: boolean
  acceptMessagesLoss: boolean
}

export function useReplaceComponent(ref: ComponentRef) {
  return useComponentMutation(ref.engineId, ({ document, restart, acceptMessagesLoss }: ComponentReplacement) =>
    call(api.PUT(COMPONENT, {
      params: { path: componentPath(ref), query: { type: ref.type, restart, acceptMessagesLoss } },
      body: document,
    })), 'Component replaced')
}

export type ComponentTestResult = Schemas['ComponentTestResult']

/**
 * Has the engine try a component without adding it.
 */
export function useTestNewComponent(engineId: string) {
  return useMutation({
    mutationFn: ({ store, document }: { store: string; document: JsonObject }) =>
      call(api.POST('/api/engines/{engineId}/components-stores/{componentsStore}/components/test', {
        params: { path: { engineId, componentsStore: store } },
        body: document,
      })),
  })
}

/**
 * Has the engine try a component's new settings without replacing it.
 */
export function useTestReplacement(ref: ComponentRef) {
  return useMutation({
    mutationFn: (document: JsonObject) =>
      call(api.POST(`${COMPONENT}/test`, {
        params: { path: componentPath(ref), query: { type: ref.type } },
        body: document,
      })),
  })
}

export function useRemoveComponent(ref: ComponentRef) {
  return useComponentMutation(ref.engineId, () =>
    call(api.DELETE(COMPONENT, { params: { path: componentPath(ref), query: { type: ref.type } } })), 'Component removed')
}

/**
 * Refreshes on a failure too: a component can be replaced while a session fails to restart on it.
 */
function useComponentMutation<V>(engineId: string, mutationFn: (variables: V) => Promise<unknown>, success: string) {
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  return useMutation({
    mutationFn,
    onSuccess: () => { message.success(success) },
    onSettled: () => Promise.all(['engineComponents', 'componentDocument', 'sessionComponents', 'groups'].map((key) => queryClient.invalidateQueries({ queryKey: [key, engineId] }))),
  })
}

/**
 * A component's type and those of the components it holds, each once, outermost first.
 */
export function componentTypesIn(value: JsonValue): string[] {
  const children = Array.isArray(value) ? value : isObject(value) ? Object.values(value) : []
  const own = isObject(value) && typeof value.type === 'string' ? [value.type] : []
  return [...new Set([...own, ...children.flatMap(componentTypesIn)])]
}

export type SessionSettingsStore = Schemas['SessionSettingsStore']
export type ApplicationSetting = Schemas['ApplicationSetting']

export function useSessionSettingsStores(engineId: string) {
  return useQuery({
    queryKey: ['sessionSettingsStores', engineId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/session-settings-stores', enginePath(engineId))),
    staleTime: Infinity,
  })
}

/**
 * Every component the engine has now, by kind, with what uses it.
 */
export function useEngineComponents(engineId: string) {
  return useQuery({
    queryKey: ['engineComponents', engineId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/components', enginePath(engineId))),
  })
}

export type SessionComponents = Schemas['SessionComponents']

/**
 * What a session's settings can name in its engine; an engine not serving it leaves those fields as free text.
 */
export function useSessionComponents(engineId: string) {
  return useQuery({
    queryKey: ['sessionComponents', engineId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/session-components', enginePath(engineId))),
    retry: false,
  })
}

/**
 * Those the session's application declares, with their descriptions and which are secret.
 */
export function useApplicationSettings(ref: SessionRef | undefined) {
  return useQuery({
    queryKey: ['applicationSettings', ref?.engineId, ref?.group, ref?.sessionId],
    queryFn: () => call(api.GET('/api/engines/{engineId}/groups/{group}/sessions/{sessionId}/application-settings', sessionPath(ref!))),
    enabled: ref !== undefined,
  })
}

/**
 * Reads a session's settings once, to start another from. What to do with them goes to `mutate`, which forgets it when another
 * session is asked for before the answer.
 */
export function useSettingsToCopy() {
  return useMutation({
    mutationFn: (ref: SessionRef) => call(api.GET('/api/engines/{engineId}/groups/{group}/sessions/{sessionId}/settings', sessionPath(ref))),
  })
}

/**
 * Without the restart, a live session keeps its current settings until it next connects.
 */
export function useUpdateSessionSettings(ref: SessionRef) {
  return useEngineMutation(ref.engineId, ({ settings, restart }: { settings: Record<string, unknown>; restart: boolean }) =>
    call(api.PUT('/api/engines/{engineId}/groups/{group}/sessions/{sessionId}/settings', {
      params: { path: ref, query: { restart } },
      body: settings,
    })),
  ({ restart }) => restart ? 'Settings saved; the session restarts on them' : 'Settings saved; the session takes them when it next connects',
  SETTINGS_WRITE)
}

export function useRemoveSession(ref: SessionRef) {
  return useEngineMutation(ref.engineId, () =>
    call(api.DELETE('/api/engines/{engineId}/groups/{group}/sessions/{sessionId}/settings', sessionPath(ref))),
  'Session removed', SETTINGS_WRITE)
}

export function useAddSession(engineId: string) {
  return useEngineMutation(engineId, ({ store, settings }: { store: string; settings: Record<string, unknown> }) =>
    call(api.POST('/api/engines/{engineId}/session-settings-stores/{sessionSettingsStore}/sessions', {
      params: { path: { engineId, sessionSettingsStore: store } },
      body: settings,
    })),
  'Session added', SETTINGS_WRITE)
}

const SESSION = '/api/engines/{engineId}/groups/{group}/sessions/{sessionId}'

export function useResyncSession(ref: SessionRef) {
  return useHaMutation(
    (_: undefined) => call(api.POST(`${HA_ENGINE}/groups/{group}/sessions/{sessionId}/resync`, { params: { path: { ...ref } } })),
    (_, message) => message.success(`Re-sync of ${ref.group}.${ref.sessionId} requested`),
  )
}

export function useLogon(ref: SessionRef) {
  return useEngineMutation(ref.engineId, () => call(api.POST(`${SESSION}/logon`, sessionPath(ref))), 'Logon requested')
}

export function useLogout(ref: SessionRef) {
  return useEngineMutation(ref.engineId, () => call(api.POST(`${SESSION}/logout`, sessionPath(ref))), 'Logout requested')
}

const COMPONENT_PROBES = '/api/engines/{engineId}/engine/{component}/probes'

/**
 * Fails for an engine publishing no alerts for the component, which then has nothing to show.
 */
export function useComponentProbes(engineId: string, component: string) {
  return useQuery({
    queryKey: ['component-probes', engineId, component],
    queryFn: () => call(api.GET(COMPONENT_PROBES, { params: { path: { engineId, component } } })),
    refetchInterval: POLL_INTERVAL_MS,
    retry: false,
  })
}

export function useClearComponentAlert(engineId: string, component: string) {
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  return useMutation({
    mutationFn: (probe: string) =>
      call(api.POST(`${COMPONENT_PROBES}/{probe}/clear`, { params: { path: { engineId, component, probe } } })),
    onSuccess: (_, probe) => {
      message.success(`Clear of ${probe} requested`)
      return Promise.all([
        queryClient.invalidateQueries({ queryKey: ['alerts'] }),
        queryClient.invalidateQueries({ queryKey: ['component-probes', engineId, component] }),
      ])
    },
    onError: (error) => message.error(error.message),
  })
}

/**
 * The engine clears the alert at its next evaluation tick, so the refreshed lists may show it until the next poll.
 */
export function useClearAlert(ref: SessionRef) {
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  return useMutation({
    mutationFn: (probe: string) =>
      call(api.POST(`${SESSION}/probes/{probe}/clear`, { params: { path: { ...ref, probe } } })),
    onSuccess: (_, probe) => {
      message.success(`Clear of ${probe} requested`)
      return Promise.all([
        queryClient.invalidateQueries({ queryKey: ['alerts'] }),
        queryClient.invalidateQueries({ queryKey: ['probes', ref.engineId, ref.group, ref.sessionId] }),
        queryClient.invalidateQueries({ queryKey: ['groups', ref.engineId] }),
      ])
    },
    onError: (error) => message.error(error.message),
  })
}

export function useResetSession(ref: SessionRef) {
  return useEngineMutation(ref.engineId, (body: Schemas['ResetRequest']) =>
    call(api.POST(`${SESSION}/reset`, { ...sessionPath(ref), body })), 'Reset requested')
}

export function useSetSeqNums(ref: SessionRef) {
  return useEngineMutation(ref.engineId, (body: Schemas['SeqNumsRequest']) =>
    call(api.PUT(`${SESSION}/seqnums`, { ...sessionPath(ref), body })), 'Sequence numbers updated')
}

export function useActivateConfig(ref: SessionRef) {
  return useEngineMutation(ref.engineId, (configId: string) =>
    call(api.POST(`${SESSION}/activate`, { ...sessionPath(ref), body: { configId } })), 'Switch requested')
}

export function useSendMessages(ref: SessionRef) {
  return useEngineMutation(ref.engineId, (body: Schemas['SendMessageRequest']) =>
    call(api.POST(`${SESSION}/messages`, { ...sessionPath(ref), body })),
  (body) => (body.messages.length === 1 ? 'Message sent' : `${body.messages.length} messages sent`))
}

interface EngineMutationOptions {
  /**
   * Also refreshes the engine's session settings, for a call that wrote some.
   */
  refreshSettings?: boolean
  /**
   * Off for a form that shows the failure itself.
   */
  reportErrors?: boolean
}

/**
 * A session settings write, whose form shows its own failure.
 */
const SETTINGS_WRITE: EngineMutationOptions = { refreshSettings: true, reportErrors: false }

/**
 * A state-changing call on an engine: reports the outcome to the operator and refreshes that engine's sessions.
 */
export function useEngineMutation<V>(engineId: string, mutationFn: (variables: V) => Promise<unknown>,
                                     success: string | ((variables: V) => string),
                                     { refreshSettings = false, reportErrors = true }: EngineMutationOptions = {}) {
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  return useMutation({
    mutationFn,
    onSuccess: (_, variables) => {
      message.success(typeof success === 'string' ? success : success(variables))
      return Promise.all([
        queryClient.invalidateQueries({ queryKey: ['groups', engineId] }),
        ...(refreshSettings ? [queryClient.invalidateQueries({ queryKey: ['settings', engineId] })] : []),
      ])
    },
    onError: reportErrors ? (error) => message.error(error.message) : undefined,
  })
}

export async function login(username: string, password: string): Promise<void> {
  const response = await fetch('/api/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded', ...csrfHeader() },
    body: new URLSearchParams({ username, password }),
  })
  if (!response.ok) {
    throw new ApiError(response.status, response.status === 401 ? 'Wrong username or password' : 'Login failed')
  }
}

export async function logout(): Promise<void> {
  await fetch('/api/logout', { method: 'POST', headers: csrfHeader() })
}

export type Meter = Schemas['Meter']
export type MetricStatistic = paths['/api/metrics']['get']['parameters']['query']['statistic']
export type LogType = NonNullable<Schemas['LogEntry']['type']>

/**
 * The last minutes up to now.
 */
export function lastMinutes(minutes: number): FixedPeriod {
  const to = new Date()
  return { from: new Date(to.getTime() - minutes * 60_000).toISOString(), to: to.toISOString() }
}

/**
 * An engine, one of its groups, or one config of a group.
 */
export interface MetricScope {
  engineId: string
  group?: string
  sessionId?: string
  /** Reads what the engine publishes itself through this plugin rather than through its sessions. */
  monitoringInstanceId?: string
}

/**
 * A period in the past, so not refreshed.
 */
export interface FixedPeriod {
  from: string
  to: string
}

/**
 * What a chart reads: the message rate, or one meter's statistic split by its tags.
 */
export type MetricRequest =
  | { kind: 'messages' }
  | { kind: 'meter'; meter: string; statistic: MetricStatistic; quantile?: number; splitBy: string[]; gaugeUnit?: Meter['unit'] }

/**
 * `period` is the last minutes, refreshed, or a fixed period; `rateWindow` an ISO duration the console may widen,
 * the step when unset. `live` refreshes the last minutes every couple of seconds rather than every 15.
 */
export function useMetrics(scope: MetricScope, request: MetricRequest | undefined, period: number | FixedPeriod, rateWindow?: string, live = false) {
  return useQuery(metricsQuery(scope, request, period, rateWindow, live))
}

/**
 * {@link useMetrics} as query options, for a chart reading one scope per node.
 */
export function metricsQuery(scope: MetricScope, request: MetricRequest | undefined, period: number | FixedPeriod, rateWindow?: string, live = false) {
  const relative = typeof period === 'number'
  return queryOptions({
    queryKey: ['metrics', scope, request, period, rateWindow],
    queryFn: () => {
      const range = relative ? lastMinutes(period) : period
      return request!.kind === 'messages'
        ? call(api.GET('/api/metrics/messages', { params: { query: { ...scope, rateWindow, ...range } } }))
        : call(
            api.GET('/api/metrics', {
              params: {
                query: {
                  ...scope,
                  meter: request!.meter,
                  statistic: request!.statistic,
                  quantile: request!.quantile,
                  splitBy: request!.splitBy,
                  gaugeUnit: request!.gaugeUnit ?? undefined,
                  rateWindow,
                  ...range,
                },
              },
            }),
          )
    },
    enabled: request !== undefined,
    refetchInterval: relative ? (live ? POLL_INTERVAL_MS : 15_000) : false,
    placeholderData: keepPreviousData,
  })
}

export type Availability = Schemas['Availability']

/**
 * `period` resolved once per fetch, so the shares cover the range returned with them.
 */
export function useAvailability(ref: SessionRef, period: number | FixedPeriod) {
  const relative = typeof period === 'number'
  return useQuery({
    queryKey: ['availability', ref, period],
    queryFn: async () => {
      const range = relative ? lastMinutes(period) : period
      return { range, availability: await call(api.GET('/api/availability', { params: { query: { ...ref, ...range } } })) }
    },
    refetchInterval: relative ? 60_000 : false,
    placeholderData: (previous) => previous,
  })
}

/**
 * The meters the scope's running sessions publish, as their engine describes them.
 */
export function useMeters(scope: MetricScope) {
  return useQuery({
    queryKey: ['meters', scope],
    queryFn: () => call(api.GET('/api/metrics/meters', { params: { query: scope } })),
    staleTime: 60_000,
  })
}

/**
 * Refreshed, as an engine lists a meter only once registered, such as a follower's lag once a follower connected.
 */
export function engineMetersQuery(engineId: string) {
  return {
    queryKey: ['engine-meters', engineId],
    queryFn: () => call(api.GET('/api/metrics/engine-meters', { params: { query: { engineId } } })),
    refetchInterval: 60_000,
  }
}

export interface LogSearch {
  engineId: string
  group?: string
  /**
   * A config id; needs the group.
   */
  sessionId?: string
  /**
   * The last minutes up to now, or a fixed period.
   */
  period: number | FixedPeriod
  text?: string
  types: LogType[]
  msgTypes: string[]
  limit: number
}

/**
 * `live` re-reads the last minutes every couple of seconds, keeping the shown entries while it does.
 */
export function useLogs(search: LogSearch, enabled: boolean, live = false) {
  return useQuery({
    queryKey: ['logs', search],
    queryFn: () =>
      call(
        api.GET('/api/logs', {
          params: {
            query: {
              engineId: search.engineId,
              group: search.group,
              sessionId: search.sessionId,
              text: search.text || undefined,
              types: search.types,
              msgTypes: search.msgTypes,
              limit: search.limit,
              ...(typeof search.period === 'number' ? lastMinutes(search.period) : { from: search.period.from, to: search.period.to }),
            },
          },
        }),
      ),
    enabled,
    refetchInterval: live ? POLL_INTERVAL_MS : false,
    placeholderData: live ? (previous) => previous : undefined,
  })
}

export interface DecodeTarget {
  ref: SessionRef
  message: string
  separator: string
  /**
   * When the message was logged, to show the session's metrics around it; unset for a message not sent yet.
   */
  timestamp?: string
}

export function useDecodedMessage(target: DecodeTarget | undefined) {
  return useQuery({
    queryKey: ['decode', target],
    queryFn: () =>
      call(api.POST('/api/messages/decode', { body: { ...target!.ref, message: target!.message, separator: target!.separator } })),
    enabled: target !== undefined,
    staleTime: Infinity,
    retry: false,
  })
}

/**
 * The message types the dictionaries of the sessions in scope define.
 */
export function useMessageTypes(scope: MetricScope) {
  return useQuery(messageTypesQuery(scope))
}

export type TraceSettings = Schemas['TraceSettings']

/**
 * How the order trace follows ids and what it shows: the console's configuration, else its defaults.
 */
export function useTraceSettings() {
  return useQuery({
    queryKey: ['traceSettings'],
    queryFn: () => call(api.GET('/api/trace/settings')),
    staleTime: 5 * 60_000,
  })
}

export type FieldInfo = Schemas['FieldInfo']

/**
 * The fields of `tags` in the session's dictionaries, with their enum values: a session's own, as dictionaries of
 * different FIX versions give a value different meanings.
 */
export function sessionFieldsQuery(ref: SessionRef, tags: number[]) {
  return {
    queryKey: ['fields', ref, tags],
    queryFn: () => call(api.GET('/api/messages/fields', { params: { query: { ...ref, tags } } })),
    staleTime: 5 * 60_000,
  }
}

export function messageTypesQuery(scope: MetricScope) {
  return {
    queryKey: ['messageTypes', scope],
    queryFn: () => call(api.GET('/api/messages/types', { params: { query: scope } })),
    staleTime: 5 * 60_000,
  }
}

export type ConsoleConfig = Schemas['ConsoleConfig']
export type Connector = Schemas['Connector']
export type ConnectorKind = Schemas['ConnectorKind']

export function useConnectors() {
  return useQuery({
    queryKey: ['connectors'],
    queryFn: () => call(api.GET('/api/connectors')),
  })
}

export function useConnectorKinds() {
  return useQuery({
    queryKey: ['connectors', 'kinds'],
    queryFn: () => call(api.GET('/api/connectors/kinds')),
    staleTime: Infinity,
  })
}

export function useConnectorEngines() {
  return useQuery({
    queryKey: ['connectors', 'engines'],
    queryFn: () => call(api.GET('/api/connectors/engines')),
    refetchInterval: 10_000,
  })
}

export function useSaveConnectors() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (config: ConsoleConfig) => call(api.PUT('/api/connectors', { body: config })),
    onSuccess: (saved) => queryClient.setQueryData(['connectors'], saved),
  })
}

export function useTestConnector() {
  return useMutation({
    mutationFn: (connector: Connector) => call(api.POST('/api/connectors/test', { body: connector })),
  })
}
