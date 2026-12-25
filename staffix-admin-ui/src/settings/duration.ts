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
 * An ISO-8601 duration as the engine writes it (`PT10S`, `PT1H30M`, `P2D`), as an amount in the
 * largest unit it is a whole number of.
 */
export const DURATION_UNITS = [
  { value: 'd', label: 'days', seconds: 86400 },
  { value: 'h', label: 'hours', seconds: 3600 },
  { value: 'min', label: 'minutes', seconds: 60 },
  { value: 's', label: 'seconds', seconds: 1 },
  { value: 'ms', label: 'milliseconds', seconds: 0.001 },
] as const

const HALF_NANOSECOND = 5e-10

export type DurationUnit = (typeof DURATION_UNITS)[number]['value']

const ISO = /^(-)?P(?:(\d+(?:\.\d+)?)D)?(?:T(?:(\d+(?:\.\d+)?)H)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)S)?)?$/

export function parseDuration(iso: string): { amount: number; unit: DurationUnit } | undefined {
  const match = ISO.exec(iso)
  if (!match) return undefined
  const [, negative, days, hours, minutes, seconds] = match
  const total = (Number(days ?? 0) * 86400 + Number(hours ?? 0) * 3600 + Number(minutes ?? 0) * 60 + Number(seconds ?? 0)) * (negative ? -1 : 1)
  const unit = (total === 0 ? DURATION_UNITS.find((u) => u.value === 's') : DURATION_UNITS.find((u) => isMultiple(total, u.seconds))) ?? DURATION_UNITS[DURATION_UNITS.length - 1]!
  return { amount: round(total / unit.seconds), unit: unit.value }
}

export function durationLabel(iso: string): string {
  const duration = parseDuration(iso)
  return duration ? `${duration.amount} ${duration.unit}` : iso
}

export function durationSeconds(iso: string): number | undefined {
  const duration = parseDuration(iso)
  return duration && round(duration.amount * DURATION_UNITS.find((u) => u.value === duration.unit)!.seconds)
}

export function durationIn(unit: DurationUnit, iso: string): number | undefined {
  const seconds = durationSeconds(iso)
  return seconds === undefined ? undefined : round(seconds / DURATION_UNITS.find((u) => u.value === unit)!.seconds)
}

export function formatDuration(amount: number, unit: DurationUnit): string {
  const seconds = round(amount * DURATION_UNITS.find((u) => u.value === unit)!.seconds)
  return `PT${seconds.toFixed(9).replace(/\.?0+$/, '')}S`
}

function isMultiple(seconds: number, unit: number): boolean {
  return Math.abs(Math.round(seconds / unit) * unit - seconds) < HALF_NANOSECOND
}

/**
 * Nine decimals, a nanosecond, which is what the engine's durations resolve to.
 */
function round(value: number): number {
  return Number(value.toFixed(9))
}
