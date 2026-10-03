import { useEffect, useState } from 'react'
import { getHappyHourSavings, getHappyHours, getMeterPoints, getSolarByDay, getSolarByMonth, getSolarDateRanges, getSolarHourly, getSolarLive, getStandingChargesByDay } from '../api/client'
import type { MeterPoint, SolarPowerPoint } from '../api/types'
import { batteryPercentSlots, loadKwSlots, solarKwSlots, type SlotPoint } from '../components/solarTodaySlots'

export interface MpanFigures {
  kwh: number
  avgRate: number | null
  usageCost: number
  stdChg: number
  total: number
  // Off-peak kWh/cost, summed like kwh/usageCost rather than kept as a ratio - null-for-that-
  // period (no peak/off-peak split applicable) contributes 0, the same as "none of this period
  // was off-peak", so aggregate percentages stay meaningful across a mix of split/non-split
  // periods.
  kwhOffPeak: number
  costOffPeak: number
  // kWh/cost that fell in a happy-hour window, summed like the above. A third bucket alongside
  // off-peak and peak: never counted as off-peak, and taken out of "peak" (see the Peak Usage
  // card) - a happy hour isn't part of the tariff's own peak/off-peak split.
  kwhHappyHour: number
  costHappyHour: number
  // Total half-hour intervals this figure is derived from, and how many of them are
  // data-integrity-check placeholders (standing in for a half-hour Octopus never reported)
  // rather than real readings - see intervalCount/missingIntervalCount on the API response.
  // missingIntervalCount > 0 drives the table's "*" marker and its tooltip's "N out of M
  // periods" wording; both are summed (not averaged) by addFigures/averageFigures, so a total
  // or average always reports the true underlying counts, not a diluted fraction.
  intervalCount: number
  missingIntervalCount: number
  // Of missingIntervalCount's placeholders, how many carry a Growatt-derived grid import/export
  // estimate rather than a flat zero (always <= missingIntervalCount - see the API's
  // Usage.estimated). Drives the chart's "Estimated (Growatt)" hatch/legend, same treatment as
  // missingIntervalCount otherwise.
  estimatedIntervalCount: number
}

// One row of a usage-by-X table/chart, generic across granularities - `key` is a
// chronologically-sortable string (e.g. "2026-08-05", "14:30") used for ordering and for the
// "beyond the latest period we have data for" cutoff; `label` is what's actually displayed in
// the table. `chartLabel` is what's shown on the chart's x-axis - usually the same as `label`,
// but a page can shorten it via UsagePeriodConfig.chartLabelForKey where the table has room to
// spell things out (e.g. "Jan 2026") but repeating that on every tick would be cramped/redundant
// (e.g. the year page, where the year is already shown in the page's own heading).
export interface PeriodRow {
  key: string
  label: string
  chartLabel: string
  byMpan: Record<string, MpanFigures>
}

export function emptyFigures(): MpanFigures {
  return {
    kwh: 0,
    avgRate: null,
    usageCost: 0,
    stdChg: 0,
    total: 0,
    kwhOffPeak: 0,
    costOffPeak: 0,
    kwhHappyHour: 0,
    costHappyHour: 0,
    intervalCount: 0,
    missingIntervalCount: 0,
    estimatedIntervalCount: 0,
  }
}

export function addFigures(a: MpanFigures, b: MpanFigures): MpanFigures {
  const kwh = a.kwh + b.kwh
  const usageCost = a.usageCost + b.usageCost
  const stdChg = a.stdChg + b.stdChg
  const kwhOffPeak = a.kwhOffPeak + b.kwhOffPeak
  const costOffPeak = a.costOffPeak + b.costOffPeak
  return {
    kwh,
    usageCost,
    stdChg,
    total: usageCost + stdChg,
    avgRate: kwh !== 0 ? usageCost / kwh : null,
    kwhOffPeak,
    costOffPeak,
    kwhHappyHour: a.kwhHappyHour + b.kwhHappyHour,
    costHappyHour: a.costHappyHour + b.costHappyHour,
    intervalCount: a.intervalCount + b.intervalCount,
    missingIntervalCount: a.missingIntervalCount + b.missingIntervalCount,
    estimatedIntervalCount: a.estimatedIntervalCount + b.estimatedIntervalCount,
  }
}

// Averaging cost/kWh totals and re-deriving the rate from them gives the same rate as the
// total's rate (dividing both sides of cost/kWh by the same count cancels out), so the average
// rate is just the total's rate, unchanged.
export function averageFigures(f: MpanFigures, count: number): MpanFigures {
  if (count <= 0) return emptyFigures()
  return {
    kwh: f.kwh / count,
    avgRate: f.avgRate,
    usageCost: f.usageCost / count,
    stdChg: f.stdChg / count,
    total: f.total / count,
    kwhOffPeak: f.kwhOffPeak / count,
    costOffPeak: f.costOffPeak / count,
    kwhHappyHour: f.kwhHappyHour / count,
    costHappyHour: f.costHappyHour / count,
    // Not divided - these are counts of underlying half-hour periods, not amounts, so the
    // AVG row's tooltip should still report the real totals behind it, not a fractional count.
    intervalCount: f.intervalCount,
    missingIntervalCount: f.missingIntervalCount,
    estimatedIntervalCount: f.estimatedIntervalCount,
  }
}

// Off-peak % is derived from the summed kwh/kwhOffPeak at display time (like avgRate), not
// stored directly, so it stays consistent whether reading a single period or an aggregated row.
// The denominator is the full total, happy hour included: happy-hour usage is never counted as
// off-peak (kwhOffPeak excludes it), so it only ever shows up here as usage that wasn't off-peak.
// That keeps off-peak %, happy hour % (below) and the implied peak share three slices of the same
// total.
export function offPeakPct(f: MpanFigures): number | null {
  return f.kwh !== 0 ? (f.kwhOffPeak / f.kwh) * 100 : null
}

// Happy-hour share of the full total - the same denominator as offPeakPct.
export function happyHourPct(f: MpanFigures): number | null {
  return f.kwh !== 0 ? (f.kwhHappyHour / f.kwh) * 100 : null
}

// Peak share of the full total - whatever's left once off-peak and happy-hour are taken out,
// the same "peak" the Peak Usage insight card and the table's own peak bar segment use. Same
// denominator as offPeakPct/happyHourPct, so the three always sum to 100% of kwh.
export function peakPct(f: MpanFigures): number | null {
  return f.kwh !== 0 ? ((f.kwh - f.kwhOffPeak - f.kwhHappyHour) / f.kwh) * 100 : null
}

export function meterPointLabel(meterPoint: MeterPoint): string {
  if (meterPoint.meterType === 'GAS') return 'Gas'
  return meterPoint.isExport ? 'Elec (Export)' : 'Elec (Import)'
}

export function formatKwh(value: number): string {
  return value.toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

export function formatCost(value: number): string {
  const formatted = Math.abs(value).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
  return value < 0 ? `-${formatted}` : formatted
}

export function formatRate(value: number | null): string {
  if (value === null || !Number.isFinite(value)) return '–'
  return value.toLocaleString(undefined, { minimumFractionDigits: 4, maximumFractionDigits: 4 })
}

export function formatPercent(value: number | null): string {
  if (value === null || !Number.isFinite(value)) return '–'
  return `${value.toLocaleString(undefined, { minimumFractionDigits: 1, maximumFractionDigits: 1 })}%`
}

export type ChartView = 'usage' | 'cost' | 'netUsage' | 'netCost'

export const CHART_VIEWS: { view: ChartView; label: string }[] = [
  { view: 'usage', label: 'kWh' },
  { view: 'cost', label: '£' },
  { view: 'netUsage', label: 'Net kWh' },
  { view: 'netCost', label: 'Net £' },
]

export function isNetView(view: ChartView): boolean {
  return view === 'netUsage' || view === 'netCost'
}

export function isKwhView(view: ChartView): boolean {
  return view === 'usage' || view === 'netUsage'
}

export function pad2(value: number): string {
  return value.toString().padStart(2, '0')
}

// "HH:mm" for every half-hourly interval in a day - shared by the Day page's own period keys
// and the happy-hour overlay below, which both need to enumerate the same 48 slots.
export function halfHourKeys(): string[] {
  const keys: string[] = []
  for (let h = 0; h < 24; h++) {
    for (const m of [0, 30]) {
      keys.push(`${pad2(h)}:${pad2(m)}`)
    }
  }
  return keys
}

export const MONTH_NAMES = [
  'January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December',
]

export const MONTH_NAMES_SHORT = MONTH_NAMES.map((name) => name.slice(0, 3))

// Built from local calendar components (not parsed from an ISO string) so results are always
// correct for the intended calendar date regardless of the viewer's time zone.
export function addDays(dateStr: string, days: number): string {
  const [y, m, d] = dateStr.split('-').map(Number)
  const date = new Date(y, m - 1, d)
  date.setDate(date.getDate() + days)
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`
}

// Matches H2's DATE_TRUNC('WEEK', ...) - the Monday on or before the given date (ISO-8601 week
// start).
export function isoWeekMonday(dateStr: string): string {
  const [y, m, d] = dateStr.split('-').map(Number)
  const date = new Date(y, m - 1, d)
  const weekday = date.getDay()
  const diff = weekday === 0 ? -6 : 1 - weekday
  date.setDate(date.getDate() + diff)
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`
}

export function dayOfWeek(dateStr: string): string {
  const [y, m, d] = dateStr.split('-').map(Number)
  return new Date(y, m - 1, d).toLocaleDateString(undefined, { weekday: 'short' })
}

export function formatDayLabel(dateStr: string): string {
  const [, monthPart, dayPart] = dateStr.split('-')
  const monthIndex = Number(monthPart) - 1
  return `${dayPart}-${MONTH_NAMES[monthIndex].slice(0, 3)}`
}

// Same as formatDayLabel but with a 2-digit year suffix, for views whose rows can span a year
// boundary (e.g. weeks) where "05-Jan" alone would be ambiguous.
export function formatDayLabelWithYear(dateStr: string): string {
  const [year] = dateStr.split('-')
  return `${formatDayLabel(dateStr)}-${year.slice(2)}`
}

// A reader-friendly full date ("10 Aug 2026"), for the Insights section's "Summary for X"
// heading on the half-hour view, which is scoped to a single calendar day.
export function formatFullDate(dateStr: string): string {
  const [year, month, day] = dateStr.split('-')
  return `${Number(day)} ${MONTH_NAMES_SHORT[Number(month) - 1]} ${year}`
}

const CURRENT_YEAR = new Date().getFullYear()
const BASE_YEAR_OPTIONS = Array.from({ length: 6 }, (_, i) => CURRENT_YEAR - i)

// The static range covers typical browsing, but prev/next navigation can walk outside it -
// keep the dropdown in sync with wherever navigation has actually landed.
export function yearOptions(selectedYear: number): number[] {
  if (BASE_YEAR_OPTIONS.includes(selectedYear)) return BASE_YEAR_OPTIONS
  return [...BASE_YEAR_OPTIONS, selectedYear].sort((a, b) => b - a)
}

export function useMeterPoints(): { meterPoints: MeterPoint[] | null; error: string | null } {
  const [meterPoints, setMeterPoints] = useState<MeterPoint[] | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    getMeterPoints()
      .then((points) => {
        if (cancelled) return
        setMeterPoints(points)
      })
      .catch((err: unknown) => {
        if (cancelled) return
        setError(err instanceof Error ? err.message : 'Failed to load meter points')
      })
    return () => {
      cancelled = true
    }
  }, [])

  return { meterPoints, error }
}

export interface RawPeriodItem {
  key: string
  isExport: boolean
  kwh: number
  cost: number
  avgRate: number | null
  kwhOffPeak: number | null
  costOffPeak: number | null
  kwhHappyHour: number
  costHappyHour: number
  intervalCount: number
  missingIntervalCount: number
  estimatedIntervalCount: number
}

export interface UsagePeriodConfig {
  fromDate: string
  toDate: string
  // Rows to show even with zero usage/charges (e.g. every day in a month) - left empty for
  // open-ended views (like "by year") where only periods with actual data should appear.
  expectedKeys: string[]
  labelForKey: (key: string) => string
  // Overrides the chart's x-axis tick text - defaults to labelForKey when omitted. See
  // PeriodRow.chartLabel.
  chartLabelForKey?: (key: string) => string
  // Maps a standing-charge day (the daily standing-charge endpoint is the only granularity that
  // charge is recorded at) onto the period key(s) it should be attributed to - the day's amount
  // is split evenly across however many keys are returned (usually just one, but e.g. the
  // half-hour view spreads a single day's charge across all of that day's half-hour periods).
  bucketKeyForStandingChargeDate: (dateStr: string) => string[]
  fetchUsageItems: (mpan: string, fromDate: string, toDate: string) => Promise<RawPeriodItem[]>
}

export interface UsagePeriodData {
  rows: PeriodRow[] | null
  offPeakAvailableByMpan: Map<string, boolean> | null
  latestPeriodKeyByMpan: Map<string, string | null> | null
  // Calendar dates ("YYYY-MM-DD") a standing charge actually accrued on, per MPAN - independent
  // of the page's own row granularity, so a blended standing-charge rate can always be reported
  // per calendar day (matching how the charge itself accrues) even on a week/month/year/half-hour
  // page whose rows aren't one-per-day. Only dates that have "happened" (same cutoff as above) are
  // included.
  stdChgDaysByMpan: Map<string, Set<string>> | null
  error: string | null
}

// Shared by every usage-by-X page: fetches usage + standing charges for every meter point,
// buckets both into PeriodRow keyed by the granularity's period key, and applies the same
// "don't show a standing charge for a period beyond the latest one we actually have usage data
// for" cutoff that avoids implying a future/not-yet-happened period has already been charged.
// Callers MUST memoize `config` (e.g. via useMemo) - its identity is an effect dependency.
export function useUsagePeriodData(meterPoints: MeterPoint[] | null, config: UsagePeriodConfig): UsagePeriodData {
  const [rows, setRows] = useState<PeriodRow[] | null>(null)
  const [offPeakAvailableByMpan, setOffPeakAvailableByMpan] = useState<Map<string, boolean> | null>(null)
  const [latestPeriodKeyByMpan, setLatestPeriodKeyByMpan] = useState<Map<string, string | null> | null>(null)
  const [stdChgDaysByMpan, setStdChgDaysByMpan] = useState<Map<string, Set<string>> | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!meterPoints) return
    let cancelled = false
    setError(null)
    setRows(null)

    Promise.all(
      meterPoints.map((mp) =>
        Promise.all([
          config.fetchUsageItems(mp.mpan, config.fromDate, config.toDate),
          getStandingChargesByDay(mp.mpan, config.fromDate, config.toDate),
        ]).then(([items, standingCharges]) => ({ mpan: mp.mpan, items, standingCharges })),
      ),
    )
      .then((perMpanResults) => {
        if (cancelled) return

        const chartLabelForKey = config.chartLabelForKey ?? config.labelForKey
        function buildRow(key: string): PeriodRow {
          return { key, label: config.labelForKey(key), chartLabel: chartLabelForKey(key), byMpan: {} }
        }

        const rowByKey = new Map<string, PeriodRow>()
        for (const key of config.expectedKeys) {
          rowByKey.set(key, buildRow(key))
        }
        function rowFor(key: string): PeriodRow {
          let row = rowByKey.get(key)
          if (!row) {
            row = buildRow(key)
            rowByKey.set(key, row)
          }
          return row
        }

        const offPeakAvailable = new Map<string, boolean>()
        const latestKeyByMpan = new Map<string, string | null>()
        const stdChgDays = new Map<string, Set<string>>()

        for (const { mpan, items, standingCharges } of perMpanResults) {
          const stdChgByKey = new Map<string, number>()
          for (const s of standingCharges) {
            const bucketKeys = config.bucketKeyForStandingChargeDate(s.chargeDate)
            const share = s.amount / bucketKeys.length
            for (const bucketKey of bucketKeys) {
              stdChgByKey.set(bucketKey, (stdChgByKey.get(bucketKey) ?? 0) + share)
            }
          }

          offPeakAvailable.set(mpan, items.some((item) => item.kwhOffPeak !== null))

          for (const item of items) {
            const row = rowFor(item.key)
            const stdChg = stdChgByKey.get(item.key) ?? 0
            // Exported energy earns money rather than costing it, so it's shown as negative
            // usage/cost - this makes the TOTAL column a genuine net figure.
            const sign = item.isExport ? -1 : 1
            const kwh = item.kwh * sign
            const usageCost = item.cost * sign
            row.byMpan[mpan] = {
              kwh,
              avgRate: item.avgRate,
              usageCost,
              stdChg,
              total: usageCost + stdChg,
              kwhOffPeak: item.kwhOffPeak !== null ? item.kwhOffPeak * sign : 0,
              costOffPeak: item.costOffPeak !== null ? item.costOffPeak * sign : 0,
              kwhHappyHour: item.kwhHappyHour * sign,
              costHappyHour: item.costHappyHour * sign,
              intervalCount: item.intervalCount,
              missingIntervalCount: item.missingIntervalCount,
              estimatedIntervalCount: item.estimatedIntervalCount,
            }
          }

          // A standing charge still applies to a period with zero consumption, so make sure
          // those periods aren't left without a figure just because there was no usage row.
          for (const [key, amount] of stdChgByKey) {
            const row = rowFor(key)
            if (row.byMpan[mpan]) continue
            row.byMpan[mpan] = { kwh: 0, avgRate: null, usageCost: 0, stdChg: amount, total: amount, kwhOffPeak: 0, costOffPeak: 0, kwhHappyHour: 0, costHappyHour: 0, intervalCount: 0, missingIntervalCount: 0, estimatedIntervalCount: 0 }
          }

          // Standing charges are typically known in advance, but usage data can lag behind
          // (e.g. a smart meter reading not in yet), so only treat a period as "happened" for
          // this MPAN up to the latest period we have usage data for. No usage data at all
          // means no period has happened yet.
          const latestKey = items.reduce<string | null>(
            (latest, item) => (latest === null || item.key > latest ? item.key : latest),
            null,
          )
          latestKeyByMpan.set(mpan, latestKey)
          for (const row of rowByKey.values()) {
            if (latestKey !== null && row.key <= latestKey) continue
            const f = row.byMpan[mpan]
            if (!f) continue
            row.byMpan[mpan] = { ...f, stdChg: 0, total: f.usageCost }
          }

          // Same "happened yet" cutoff as above, but tracked by actual calendar date rather than
          // by period key - a half-hour page's single day maps to 48 period keys via
          // bucketKeyForStandingChargeDate, which would otherwise make its charge look like it
          // spans 48 days instead of 1.
          const chargedDays = new Set<string>()
          for (const s of standingCharges) {
            if (s.amount === 0) continue
            const bucketKeys = config.bucketKeyForStandingChargeDate(s.chargeDate)
            const hasHappened = latestKey !== null && bucketKeys.some((k) => k <= latestKey)
            if (hasHappened) chargedDays.add(s.chargeDate)
          }
          stdChgDays.set(mpan, chargedDays)
        }

        setOffPeakAvailableByMpan(offPeakAvailable)
        setLatestPeriodKeyByMpan(latestKeyByMpan)
        setStdChgDaysByMpan(stdChgDays)
        setRows(Array.from(rowByKey.values()).sort((a, b) => a.key.localeCompare(b.key)))
      })
      .catch((err: unknown) => {
        if (cancelled) return
        setError(err instanceof Error ? err.message : 'Failed to load usage data')
      })

    return () => {
      cancelled = true
    }
  }, [meterPoints, config])

  return { rows, offPeakAvailableByMpan, latestPeriodKeyByMpan, stdChgDaysByMpan, error }
}

// Solar overlay, shared by every usage-by-X page. `byKey` is keyed the same way PeriodRow.key
// is built for that page so it joins 1:1 - for the period-based pages (Week/Month/Year) that's
// kWh per period; for the Day page (see useSolarDayOverlay) it's a half-hour-bucketed intraday
// power curve in Watts instead, since a single day has no per-period kWh series of its own.
// `totalKwh` is always kWh regardless of what byKey holds - the actual total solar generation
// for whatever range is currently shown, used for the toolbar/insights figures.
export interface SolarOverlayData {
  byKey: Map<string, number> | null
  totalKwh: number | null
  available: boolean
  error: string | null
  // Day page only (see useSolarDayOverlay) - the same solar power curve as byKey (kW) but at its
  // native 5-minute resolution rather than averaged per half hour: 288 slots across the day, null
  // where there's no reading. Drawn as the visible solar line, with byKey's half-hour averages
  // kept for the tooltip so it lines up with the half-hourly bars.
  solarFine?: SlotPoint[] | null
  // Day page only - the battery (percent) and load (kW) curves at native 5-minute resolution, same
  // idea as solarFine.
  batteryFine?: SlotPoint[] | null
  loadFine?: SlotPoint[] | null
  // Day page only (see useSolarDayOverlay) - battery state of charge (0-100), averaged per half
  // hour. Undefined/null on the period-based pages, which have no equivalent intraday data to
  // derive it from.
  batteryByKey?: Map<string, number> | null
  // Day page only - house load consumption in kW, averaged per half hour. Same "no period-level
  // equivalent" reasoning as batteryByKey.
  loadByKey?: Map<string, number> | null
}

const EMPTY_SOLAR: SolarOverlayData = {
  solarFine: null,
  batteryFine: null,
  loadFine: null,
  byKey: null,
  totalKwh: null,
  available: false,
  error: null,
  batteryByKey: null,
  loadByKey: null,
}

// /api/growatt/** (which would otherwise answer "is Growatt configured?" directly) is admin-only,
// but every usage page is visible to any authenticated user - so availability is inferred from
// /api/solar/date-range instead (plain authenticated, like /api/usage/**): a non-empty result
// means at least one plant has ever been backfilled, independent of whatever date range the
// current page happens to be showing.
export async function solarIsAvailable(): Promise<boolean> {
  const ranges = await getSolarDateRanges()
  return ranges.length > 0
}

export async function fetchSolarDayItems(fromDate: string, toDate: string): Promise<{ key: string; kwh: number }[]> {
  const response = await getSolarByDay(fromDate, toDate)
  return response.days.map((d) => ({ key: d.date, kwh: d.kwh }))
}

export async function fetchSolarMonthItems(fromDate: string, toDate: string): Promise<{ key: string; kwh: number }[]> {
  const response = await getSolarByMonth(fromDate, toDate)
  return response.months.map((m) => ({ key: m.period, kwh: m.kwh }))
}

// Used by UsageByWeek/UsageByMonth (fetchItems = fetchSolarDayItems) and UsageByYear
// (fetchItems = fetchSolarMonthItems) - the fetch itself is the only thing that differs between
// them, everything else (availability check, byKey/total assembly) is identical.
export function useSolarPeriodOverlay(
  fromDate: string,
  toDate: string,
  fetchItems: (fromDate: string, toDate: string) => Promise<{ key: string; kwh: number }[]>,
): SolarOverlayData {
  const [data, setData] = useState<SolarOverlayData>(EMPTY_SOLAR)

  useEffect(() => {
    let cancelled = false
    Promise.all([solarIsAvailable(), fetchItems(fromDate, toDate)])
      .then(([available, items]) => {
        if (cancelled) return
        if (!available) {
          setData(EMPTY_SOLAR)
          return
        }
        const byKey = new Map(items.map((i) => [i.key, i.kwh]))
        const totalKwh = items.reduce((sum, i) => sum + i.kwh, 0)
        setData({ byKey, totalKwh, available: true, error: null })
      })
      .catch((err: unknown) => {
        if (cancelled) return
        setData((d) => ({ ...d, error: err instanceof Error ? err.message : 'Failed to load solar data' }))
      })
    return () => {
      cancelled = true
    }
  }, [fromDate, toDate, fetchItems])

  return data
}

const WATTS_PER_KW = 1000

// Averages the (up to 6) 5-minute readings falling in each half-hour into one point, so the
// curve aligns with UsageByDay's 48 half-hourly bars - a category-axis bar chart has no defined
// position for a denser line series otherwise. A bucket with no non-null readings (e.g. a
// not-yet-elapsed half hour) is left out of the map entirely, rendering as a gap rather than a
// fabricated flat value. `pick` selects which field of a point to bucket - shared between the
// solar (ppv-derived) and battery (state of charge) curves, which otherwise only differ in that
// field and in `divisor` (Watts -> kW for solar so it's the same order of magnitude as the
// half-hourly kWh bars it shares an axis with; battery's 0-100 percent needs no conversion).
function bucketToHalfHours(
  points: SolarPowerPoint[],
  pick: (p: SolarPowerPoint) => number | null,
  divisor: number,
): Map<string, number> {
  const sums = new Map<string, { total: number; count: number }>()
  for (const p of points) {
    const value = pick(p)
    if (value === null) continue
    const timePart = p.time.slice(11, 16) // "YYYY-MM-DD HH:mm" -> "HH:mm"
    const [h, m] = timePart.split(':').map(Number)
    const bucketKey = `${pad2(h)}:${m < 30 ? '00' : '30'}`
    const entry = sums.get(bucketKey) ?? { total: 0, count: 0 }
    entry.total += value
    entry.count += 1
    sums.set(bucketKey, entry)
  }
  const result = new Map<string, number>()
  for (const [key, { total, count }] of sums) result.set(key, total / count / divisor)
  return result
}

function bucketPowerCurveToHalfHours(points: SolarPowerPoint[]): Map<string, number> {
  return bucketToHalfHours(points, (p) => p.powerWatts, WATTS_PER_KW)
}

function bucketBatteryCurveToHalfHours(points: SolarPowerPoint[]): Map<string, number> {
  return bucketToHalfHours(points, (p) => p.batteryPercent, 1)
}

function bucketLoadCurveToHalfHours(points: SolarPowerPoint[]): Map<string, number> {
  return bucketToHalfHours(points, (p) => p.loadWatts, WATTS_PER_KW)
}

export interface HappyHourOverlayData {
  keys: Set<string>
  error: string | null
}

const EMPTY_HAPPY_HOURS: HappyHourOverlayData = { keys: new Set(), error: null }

// Day page only - maps each of the day's 48 half-hour keys to whether its start instant falls
// within a configured happy-hour window, using the same boundary semantics the backend applies
// when it rates usage (z.local_time >= valid_from AND z.local_time < valid_to - see
// UsageRepositoryImpl), so the highlighted band always agrees with which periods were actually
// billed at the happy-hour rate. validFrom/validTo are naive local-time strings (like every
// other LocalDateTime this app sends over the wire), so `new Date(...)` parses them in the
// viewer's own time zone - the same assumption ManageData's formatDate already relies on.
export function useHappyHourDayOverlay(date: string): HappyHourOverlayData {
  const [data, setData] = useState<HappyHourOverlayData>(EMPTY_HAPPY_HOURS)

  useEffect(() => {
    let cancelled = false
    getHappyHours()
      .then((happyHours) => {
        if (cancelled) return
        if (happyHours.length === 0) {
          setData(EMPTY_HAPPY_HOURS)
          return
        }
        const windows = happyHours.map((hh) => ({
          from: new Date(hh.validFrom).getTime(),
          to: new Date(hh.validTo).getTime(),
        }))
        const keys = new Set<string>()
        for (const key of halfHourKeys()) {
          const slotStart = new Date(`${date}T${key}:00`).getTime()
          if (windows.some((w) => slotStart >= w.from && slotStart < w.to)) {
            keys.add(key)
          }
        }
        setData({ keys, error: null })
      })
      .catch((err: unknown) => {
        if (cancelled) return
        setData((d) => ({ ...d, error: err instanceof Error ? err.message : 'Failed to load happy hours' }))
      })
    return () => {
      cancelled = true
    }
  }, [date])

  return data
}

export interface HappyHourSavingsData {
  kwh: number
  moneySaved: number
  error: string | null
}

const EMPTY_HAPPY_HOUR_SAVINGS: HappyHourSavingsData = { kwh: 0, moneySaved: 0, error: null }

// Day page only, and only fetched when `enabled` (the day actually overlaps a happy hour - see
// useHappyHourDayOverlay, whose `keys` the caller checks before enabling this) - summed across
// every electricity import meter point, independent of the MPAN checkbox filter, the same way
// solar/battery/load are: "how much did I save today" is a whole-account figure, not a
// per-selection one.
export function useHappyHourSavings(meterPoints: MeterPoint[] | null, date: string, enabled: boolean): HappyHourSavingsData {
  const [data, setData] = useState<HappyHourSavingsData>(EMPTY_HAPPY_HOUR_SAVINGS)

  useEffect(() => {
    if (!enabled || !meterPoints) {
      setData(EMPTY_HAPPY_HOUR_SAVINGS)
      return
    }
    const importMpans = meterPoints.filter((mp) => mp.meterType !== 'GAS' && !mp.isExport)
    if (importMpans.length === 0) {
      setData(EMPTY_HAPPY_HOUR_SAVINGS)
      return
    }
    let cancelled = false
    Promise.all(importMpans.map((mp) => getHappyHourSavings(mp.mpan, date, addDays(date, 1))))
      .then((results) => {
        if (cancelled) return
        setData({
          kwh: results.reduce((sum, r) => sum + r.kwh, 0),
          moneySaved: results.reduce((sum, r) => sum + r.moneySaved, 0),
          error: null,
        })
      })
      .catch((err: unknown) => {
        if (cancelled) return
        setData((d) => ({ ...d, error: err instanceof Error ? err.message : 'Failed to load happy hour savings' }))
      })
    return () => {
      cancelled = true
    }
  }, [meterPoints, date, enabled])

  return data
}

// The viewer's local calendar date ("YYYY-MM-DD") - what "today" means for the Day page.
export function todayIso(): string {
  const now = new Date()
  return `${now.getFullYear()}-${pad2(now.getMonth() + 1)}-${pad2(now.getDate())}`
}

// One day's solar/battery/load readings and its solar kWh total. Today comes from the live
// endpoint - the same source and figures as the Live tab: the day so far straight from Growatt,
// with its own running kWh total - rather than the stored daily totals, which never include today
// (the backfill only records finished days). Any other day reads the day's curve plus its stored
// total. A Growatt failure on the live call surfaces as an error rather than as an empty day.
async function fetchSolarDay(date: string): Promise<{ points: SolarPowerPoint[]; totalKwh: number }> {
  if (date === todayIso()) {
    const live = await getSolarLive()
    if (live.error !== null) throw new Error(live.error)
    return { points: live.points, totalKwh: live.solarTodayKwh ?? 0 }
  }
  const [hourly, dayTotal] = await Promise.all([getSolarHourly(date), getSolarByDay(date, addDays(date, 1))])
  return { points: hourly.points, totalKwh: dayTotal.days[0]?.kwh ?? 0 }
}

// Day page's solar overlay: the intraday power curve (kW, bucketed to half hours) for the
// line, plus that single day's own kWh total (fetched separately, since a power curve alone can't
// cheaply be summed back into an accurate energy total) - see fetchSolarDay for where each comes
// from.
export function useSolarDayOverlay(date: string): SolarOverlayData {
  const [data, setData] = useState<SolarOverlayData>(EMPTY_SOLAR)

  useEffect(() => {
    let cancelled = false
    Promise.all([solarIsAvailable(), fetchSolarDay(date)])
      .then(([available, day]) => {
        if (cancelled) return
        if (!available) {
          setData(EMPTY_SOLAR)
          return
        }
        setData({
          byKey: bucketPowerCurveToHalfHours(day.points),
          solarFine: solarKwSlots(day.points),
          batteryFine: batteryPercentSlots(day.points),
          loadFine: loadKwSlots(day.points),
          totalKwh: day.totalKwh,
          available: true,
          error: null,
          batteryByKey: bucketBatteryCurveToHalfHours(day.points),
          loadByKey: bucketLoadCurveToHalfHours(day.points),
        })
      })
      .catch((err: unknown) => {
        if (cancelled) return
        // Start from empty rather than the previous date's data: leaving that in place would show
        // another day's curve under this day's error.
        setData({ ...EMPTY_SOLAR, error: err instanceof Error ? err.message : 'Failed to load solar data' })
      })
    return () => {
      cancelled = true
    }
  }, [date])

  return data
}
