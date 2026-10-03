import type {
  AccountLoadResult,
  Agreement,
  AuthUser,
  DataIntegrityReport,
  DayAndNightTariffStatus,
  GrowattCredentialsStatus,
  HappyHour,
  HappyHourSavings,
  Meter,
  MeterPoint,
  PlantLoadResult,
  SetupResult,
  SolarByDayResponse,
  SolarByMonthResponse,
  SolarDateRange,
  SolarHourlyResponse,
  SolarLiveStatus,
  SolarLoadResult,
  StandingChargeByDayEntry,
  UsageByDayResponse,
  UsageByHalfHourResponse,
  UsageByMonthResponse,
  UsageDateRange,
  UsageLoadResult,
  UserRole,
  VatOverride,
} from './types'

export class ApiError extends Error {
  status: number
  code?: string

  constructor(message: string, status: number, code?: string) {
    super(message)
    this.status = status
    this.code = code
  }
}

function getCookie(name: string): string | null {
  const match = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'))
  return match ? decodeURIComponent(match[1]) : null
}

// Derived from Vite's `base` (see vite.config.ts) rather than hardcoded, since a second instance
// of this same app can be built to live at a different path prefix (e.g. /energytracker2/)
// sharing the domain with this one - API calls are namespaced under that same prefix rather than
// the bare `/api/...` a single-instance deployment could get away with. Caddy strips it back off
// before the request reaches the backend (see frontend/Caddyfile).
const API_BASE = import.meta.env.BASE_URL.replace(/\/$/, '')

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const method = (options.method ?? 'GET').toUpperCase()
  const headers = new Headers(options.headers)

  if (method !== 'GET' && method !== 'HEAD') {
    const csrfToken = getCookie('XSRF-TOKEN')
    if (csrfToken) headers.set('X-XSRF-TOKEN', csrfToken)
  }
  if (options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }

  const response = await fetch(`${API_BASE}${path}`, { ...options, headers })

  if (!response.ok) {
    const errorBody = (await response.json().catch(() => null)) as { error?: string } | null
    throw new ApiError(
      errorBody?.error ?? `Request to ${path} failed with status ${response.status}`,
      response.status,
      errorBody?.error,
    )
  }

  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}

function getJson<T>(path: string): Promise<T> {
  return request<T>(path)
}

export function getMeterPoints(): Promise<MeterPoint[]> {
  return getJson('/api/meter-points')
}

export function getMeters(): Promise<Meter[]> {
  return getJson('/api/meters')
}

export function getAgreements(): Promise<Agreement[]> {
  return getJson('/api/agreements')
}

export function getUsageByHalfHour(mpan: string, fromDate: string, toDate: string): Promise<UsageByHalfHourResponse> {
  const params = new URLSearchParams({ mpan, fromDate, toDate })
  return getJson(`/api/usage/by-half-hour?${params.toString()}`)
}

export function getUsageByDay(mpan: string, fromDate: string, toDate: string): Promise<UsageByDayResponse> {
  const params = new URLSearchParams({ mpan, fromDate, toDate })
  return getJson(`/api/usage/by-day?${params.toString()}`)
}

export function getUsageByMonth(mpan: string, fromDate: string, toDate: string): Promise<UsageByMonthResponse> {
  const params = new URLSearchParams({ mpan, fromDate, toDate })
  return getJson(`/api/usage/by-month?${params.toString()}`)
}

export function getUsageDateRanges(): Promise<UsageDateRange[]> {
  return getJson('/api/usage/date-range')
}

export function getHappyHourSavings(mpan: string, fromDate: string, toDate: string): Promise<HappyHourSavings> {
  const params = new URLSearchParams({ mpan, fromDate, toDate })
  return getJson(`/api/usage/happy-hour-savings?${params.toString()}`)
}

export function loadAccountData(deleteAll: boolean): Promise<AccountLoadResult> {
  return request(`/api/load/account?deleteAll=${deleteAll}`, { method: 'POST' })
}

export function loadUsageData(deleteAll: boolean): Promise<UsageLoadResult> {
  return request(`/api/load/usage?deleteAll=${deleteAll}`, { method: 'POST' })
}

export function checkDataIntegrity(): Promise<DataIntegrityReport> {
  return getJson('/api/data-integrity/check')
}

export function getDayAndNightTariffStatus(): Promise<DayAndNightTariffStatus[]> {
  return getJson('/api/day-and-night-tariffs/status')
}

export function createDayAndNightTariff(
  tariffCode: string,
  dayRateValidFrom: string,
  nightRateValidFrom: string,
): Promise<DayAndNightTariffStatus> {
  return request('/api/day-and-night-tariffs', {
    method: 'POST',
    body: JSON.stringify({ tariffCode, dayRateValidFrom, nightRateValidFrom }),
  })
}

export function updateDayAndNightTariff(
  id: number,
  tariffCode: string,
  dayRateValidFrom: string,
  nightRateValidFrom: string,
): Promise<DayAndNightTariffStatus> {
  return request(`/api/day-and-night-tariffs/${id}`, {
    method: 'PUT',
    body: JSON.stringify({ tariffCode, dayRateValidFrom, nightRateValidFrom }),
  })
}

export function deleteDayAndNightTariff(id: number): Promise<void> {
  return request(`/api/day-and-night-tariffs/${id}`, { method: 'DELETE' })
}

export function getHappyHours(): Promise<HappyHour[]> {
  return getJson('/api/happy-hours')
}

export function createHappyHour(validFrom: string, validTo: string, rate: number): Promise<HappyHour> {
  return request('/api/happy-hours', {
    method: 'POST',
    body: JSON.stringify({ validFrom, validTo, rate }),
  })
}

export function deleteHappyHour(id: number): Promise<void> {
  return request(`/api/happy-hours/${id}`, { method: 'DELETE' })
}

export function getVatOverrides(): Promise<VatOverride[]> {
  return getJson('/api/vat-overrides')
}

export function createVatOverride(validFrom: string, validTo: string | null, vatRate: number): Promise<VatOverride> {
  return request('/api/vat-overrides', {
    method: 'POST',
    body: JSON.stringify({ validFrom, validTo, vatRate }),
  })
}

export function deleteVatOverride(id: number): Promise<void> {
  return request(`/api/vat-overrides/${id}`, { method: 'DELETE' })
}

export function getStandingChargesByDay(
  mpan: string,
  fromDate: string,
  toDate: string,
): Promise<StandingChargeByDayEntry[]> {
  const params = new URLSearchParams({ mpan, fromDate, toDate })
  return getJson(`/api/standing-charges/by-day?${params.toString()}`)
}

export function getSolarDateRanges(): Promise<SolarDateRange[]> {
  return getJson('/api/solar/date-range')
}

export function getSolarByDay(fromDate: string, toDate: string): Promise<SolarByDayResponse> {
  const params = new URLSearchParams({ fromDate, toDate })
  return getJson(`/api/solar/by-day?${params.toString()}`)
}

export function getSolarByMonth(fromDate: string, toDate: string): Promise<SolarByMonthResponse> {
  const params = new URLSearchParams({ fromDate, toDate })
  return getJson(`/api/solar/by-month?${params.toString()}`)
}

export function getSolarHourly(date: string): Promise<SolarHourlyResponse> {
  const params = new URLSearchParams({ date })
  return getJson(`/api/solar/hourly?${params.toString()}`)
}

export function getSolarLive(): Promise<SolarLiveStatus> {
  return getJson('/api/solar/live')
}

export function getGrowattCredentialsStatus(): Promise<GrowattCredentialsStatus> {
  return getJson('/api/growatt/credentials/status')
}

export function saveGrowattCredentials(apiToken: string): Promise<PlantLoadResult> {
  return request('/api/growatt/credentials', {
    method: 'POST',
    body: JSON.stringify({ apiToken }),
  })
}

export function loadGrowattSolarData(deleteAll: boolean): Promise<SolarLoadResult> {
  const params = new URLSearchParams({ deleteAll: String(deleteAll) })
  return request(`/api/growatt/load?${params.toString()}`, { method: 'POST' })
}

export function getSetupStatus(): Promise<{ setupRequired: boolean }> {
  return getJson('/api/auth/setup-status')
}

export function setupAdmin(
  password: string,
  octopusAccountNumber: string,
  octopusAuthToken: string,
  growattApiToken?: string,
): Promise<SetupResult> {
  return request('/api/auth/setup', {
    method: 'POST',
    body: JSON.stringify({ password, octopusAccountNumber, octopusAuthToken, growattApiToken }),
  })
}

export function login(username: string, password: string): Promise<AuthUser> {
  return request('/api/auth/login', { method: 'POST', body: JSON.stringify({ username, password }) })
}

export function logout(): Promise<void> {
  return request('/api/auth/logout', { method: 'POST' })
}

export function getCurrentUser(): Promise<AuthUser> {
  return getJson('/api/auth/me')
}

export function changePassword(currentPassword: string, newPassword: string): Promise<void> {
  return request('/api/auth/change-password', {
    method: 'POST',
    body: JSON.stringify({ currentPassword, newPassword }),
  })
}

export function getUsers(): Promise<AuthUser[]> {
  return getJson('/api/users')
}

export function createUser(username: string, initialPassword: string, role: UserRole): Promise<AuthUser> {
  return request('/api/users', { method: 'POST', body: JSON.stringify({ username, initialPassword, role }) })
}

export function deleteUser(id: number): Promise<void> {
  return request(`/api/users/${id}`, { method: 'DELETE' })
}
