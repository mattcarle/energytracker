export interface MeterPoint {
  id: number
  mpan: string
  isExport: boolean
  meterType: string
  createdAt: string
}

export interface Meter {
  id: number
  serialNumber: string
  meterPointId: number
  createdAt: string
}

export interface Agreement {
  id: number
  tariffCode: string
  validFrom: string
  validTo: string | null
  meterPointId: number
  createdAt: string
}

export interface UsageDayAggregate {
  mpan: string
  meterType: string
  isExport: boolean
  usageDate: string
  intervalCount: number
  missingIntervalCount: number
  estimatedIntervalCount: number
  kwh: number
  cost: number
  avgRate: number | null
  kwhOffPeak: number | null
  costOffPeak: number | null
  kwhHappyHour: number
  costHappyHour: number
}

export interface UsageTotals {
  intervalCount: number
  missingIntervalCount: number
  estimatedIntervalCount: number
  kwh: number
  cost: number
  avgRate: number | null
}

export interface UsageByDayResponse {
  days: UsageDayAggregate[]
  totals: UsageTotals
}

export interface UsageHalfHourAggregate {
  mpan: string
  meterType: string
  isExport: boolean
  usageInterval: string
  intervalCount: number
  missingIntervalCount: number
  estimatedIntervalCount: number
  kwh: number
  cost: number
  avgRate: number | null
  kwhOffPeak: number | null
  costOffPeak: number | null
  kwhHappyHour: number
  costHappyHour: number
}

export interface UsageByHalfHourResponse {
  halfHours: UsageHalfHourAggregate[]
  totals: UsageTotals
}

export interface UsageWeekAggregate {
  mpan: string
  meterType: string
  isExport: boolean
  usageWeek: string
  intervalCount: number
  missingIntervalCount: number
  estimatedIntervalCount: number
  kwh: number
  cost: number
  avgRate: number | null
  kwhOffPeak: number | null
  costOffPeak: number | null
  kwhHappyHour: number
  costHappyHour: number
}

export interface UsageByWeekResponse {
  weeks: UsageWeekAggregate[]
  totals: UsageTotals
}

export interface UsageMonthAggregate {
  mpan: string
  meterType: string
  isExport: boolean
  usageMonth: string
  intervalCount: number
  missingIntervalCount: number
  estimatedIntervalCount: number
  kwh: number
  cost: number
  avgRate: number | null
  kwhOffPeak: number | null
  costOffPeak: number | null
  kwhHappyHour: number
  costHappyHour: number
}

export interface UsageByMonthResponse {
  months: UsageMonthAggregate[]
  totals: UsageTotals
}

export interface UsageYearAggregate {
  mpan: string
  meterType: string
  isExport: boolean
  usageYear: string
  intervalCount: number
  missingIntervalCount: number
  estimatedIntervalCount: number
  kwh: number
  cost: number
  avgRate: number | null
  kwhOffPeak: number | null
  costOffPeak: number | null
  kwhHappyHour: number
  costHappyHour: number
}

export interface UsageByYearResponse {
  years: UsageYearAggregate[]
  totals: UsageTotals
}

export interface StandingChargeByDayEntry {
  chargeDate: string
  amount: number
}

export interface UsageDateRange {
  mpan: string
  earliest: string
  latest: string
}

export type UserRole = 'ADMIN' | 'USER'

export interface AuthUser {
  name: string | null
  email: string | null
  role: UserRole | null
}

export interface AuthStatus {
  user: AuthUser | null
  hasAccess: boolean
  setupRequired: boolean
}

export interface AccountLoadResult {
  meterPointCount: number
  meterCount: number
  agreementCount: number
  standingChargeCount: number
  unitRateCount: number
  unitRatesByHalfHourCount: number
  standingChargesByDayCount: number
  error: string | null
}

export interface UsageLoadResult {
  usageCount: number
  utcToLocalCount: number
  error: string | null
}

export interface PlantLoadResult {
  plantId: string | null
  plantName: string | null
  installDate: string | null
  error: string | null
}

export interface SolarLoadResult {
  dayCount: number
  error: string | null
}

export interface GrowattCredentialsStatus {
  configured: boolean
  plantId: string | null
}

export interface SolarDayEntry {
  date: string
  kwh: number
}

// Reused for month/year rows - only the granularity of `period` differs (first of month / of year).
export interface SolarPeriodEntry {
  period: string
  kwh: number
}

export interface SolarTotals {
  periodCount: number
  kwh: number
}

export interface SolarByDayResponse {
  days: SolarDayEntry[]
  totals: SolarTotals
}

export interface SolarByMonthResponse {
  months: SolarPeriodEntry[]
  totals: SolarTotals
}

export interface SolarPowerPoint {
  time: string
  powerWatts: number | null
  // Battery state of charge, 0-100, null when not reported.
  batteryPercent: number | null
  // House load consumption power, Watts, null when not reported.
  loadWatts: number | null
}

export interface SolarHourlyResponse {
  points: SolarPowerPoint[]
}

// Live tab snapshot - the most recent of today's mix_data points, all Watts except
// solarTodayKwh. gridWatts/batteryWatts are signed: positive means energy flowing in
// (importing from grid / charging the battery), negative means flowing out (exporting /
// discharging) - same convention as import/export usage elsewhere in this app. Any field can be
// null if Growatt hasn't reported anything yet today.
export interface SolarLiveStatus {
  solarWatts: number | null
  gridWatts: number | null
  loadWatts: number | null
  batteryWatts: number | null
  batterySoc: number | null
  solarTodayKwh: number | null
  // The device's own reported time for this reading ("yyyy-MM-dd HH:mm:ss"), not when the
  // request was made - lets the UI show how stale the snapshot is.
  time: string | null
  // Every reading Growatt has reported so far today, oldest first (empty until the first one) -
  // the same points the Day page's curve is built from, times in Growatt's own local time.
  points: SolarPowerPoint[]
  // Set only on a genuine Growatt API failure (rate limiting, a bad token, an HTTP/parse error) -
  // null otherwise, including when Growatt simply has nothing to report yet (not an error).
  error: string | null
}

export interface SolarDateRange {
  plantId: string
  earliest: string
  latest: string
}

export interface SetupResult {
  accountLoad: AccountLoadResult
  usageLoad: UsageLoadResult
  integrityReport: DataIntegrityReport
  // Both null when the Growatt step of the wizard was skipped.
  plantLoad: PlantLoadResult | null
  solarLoad: SolarLoadResult | null
}

export interface DataIntegrityGap {
  from: string | null
  to: string | null
}

export interface IntegrityCheckResult {
  earliest: string | null
  latest: string | null
  gaps: DataIntegrityGap[]
}

export interface MpanIntegrityReport {
  mpan: string
  meterType: string
  isExport: boolean
  agreements: IntegrityCheckResult
  standingCharges: IntegrityCheckResult
  unitRates: IntegrityCheckResult
  usage: IntegrityCheckResult
}

export interface DataIntegrityReport {
  mpans: MpanIntegrityReport[]
}

export interface DayAndNightTariffStatus {
  id: number | null
  tariffCode: string
  dayRateValidFrom: string | null
  nightRateValidFrom: string | null
}

export interface HappyHour {
  id: number
  // LocalDateTime strings ("YYYY-MM-DDTHH:mm[:ss]"), local wall-clock time - the same local time
  // usage intervals themselves are keyed by, not UTC.
  validFrom: string
  validTo: string
  // £ per kWh.
  rate: number
}

export interface HappyHourSavings {
  kwh: number
  // What that usage would have cost at the ordinary unit rate, minus what it actually cost.
  moneySaved: number
}

export interface VatOverride {
  id: number
  // Local dates ("YYYY-MM-DD"); validTo is inclusive and null means open-ended.
  validFrom: string
  validTo: string | null
  // A percentage, e.g. 5 for 5%.
  vatRate: number
}
