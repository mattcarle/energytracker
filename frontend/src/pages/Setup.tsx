import { useState, type FormEvent } from 'react'
import { setupApp } from '../api/client'
import type { SetupResult } from '../api/types'
import DataIntegrityReportView from '../components/DataIntegrityReportView'
import Modal from '../components/Modal'
import PasswordInput from '../components/PasswordInput'
import './AuthScreen.css'

interface SetupProps {
  onComplete: () => void
}

type Step = 'account' | 'growatt'

export default function Setup({ onComplete }: SetupProps) {
  const [step, setStep] = useState<Step>('account')
  const [octopusAccountNumber, setOctopusAccountNumber] = useState('')
  const [octopusAuthToken, setOctopusAuthToken] = useState('')
  const [growattApiToken, setGrowattApiToken] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [result, setResult] = useState<SetupResult | null>(null)
  const [showIntegrityReport, setShowIntegrityReport] = useState(false)

  function handleAccountStepSubmit(event: FormEvent) {
    event.preventDefault()
    setError(null)

    setStep('growatt')
  }

  // Shared by both the "Finish setup" submit and "Skip" - skip just forces an empty token so
  // whatever's still sitting in the field (if the user typed something then changed their mind)
  // is never sent.
  function submit(apiToken: string) {
    setError(null)
    setSubmitting(true)
    setupApp(octopusAccountNumber, octopusAuthToken, apiToken || undefined)
      .then((setupResult) => {
        setResult(setupResult)
        setShowIntegrityReport(true)
      })
      .catch((err: unknown) => setError(err instanceof Error ? err.message : 'Setup failed'))
      .finally(() => setSubmitting(false))
  }

  function handleGrowattStepSubmit(event: FormEvent) {
    event.preventDefault()
    submit(growattApiToken)
  }

  function handleSkip() {
    submit('')
  }

  if (result) {
    return (
      <div className="auth-screen">
        <div className="auth-screen__card">
          <h1 className="auth-screen__title">You&apos;re all set</h1>
          <p className="auth-screen__subtitle">
            {result.plantLoad ? 'Octopus Energy and Growatt solar connected.' : 'Octopus Energy connected.'}
          </p>
          <p>
            {result.accountLoad.error
              ? `Loading account data failed: ${result.accountLoad.error}`
              : `Loaded ${result.accountLoad.meterPointCount} meter point(s) and ${result.accountLoad.meterCount} meter(s).`}
          </p>
          <p>
            {result.usageLoad.error
              ? `Loading usage data failed: ${result.usageLoad.error}`
              : `Loaded ${result.usageLoad.usageCount} usage record(s).`}
          </p>
          {result.plantLoad && (
            <p>
              {result.plantLoad.error
                ? `Connecting to Growatt failed: ${result.plantLoad.error}`
                : `Connected to plant "${result.plantLoad.plantName}".` +
                  (result.solarLoad
                    ? result.solarLoad.error
                      ? ` Loading solar data failed: ${result.solarLoad.error}`
                      : ` Loaded ${result.solarLoad.dayCount} day(s) of solar generation.`
                    : '')}
            </p>
          )}
          <button type="button" className="auth-form__submit" onClick={() => onComplete()}>
            Continue
          </button>
        </div>
        {showIntegrityReport && (
          <Modal
            title="Data integrity check"
            onDismiss={() => setShowIntegrityReport(false)}
            actions={
              <button
                type="button"
                className="modal__button--primary"
                onClick={() => setShowIntegrityReport(false)}
              >
                Close
              </button>
            }
          >
            <p>Here&rsquo;s how the data just loaded from Octopus Energy looks:</p>
            <DataIntegrityReportView report={result.integrityReport} />
          </Modal>
        )}
      </div>
    )
  }

  if (step === 'growatt') {
    return (
      <div className="auth-screen">
        <div className="auth-screen__card">
          <h1 className="auth-screen__title">Connect solar (optional)</h1>
          <p className="auth-screen__subtitle">
            If you have a Growatt solar inverter, enter its API token to track generation
            alongside your usage. You can skip this and set it up later from Admin settings.
          </p>
          <form className="auth-form" onSubmit={handleGrowattStepSubmit}>
            <label className="auth-form__field">
              <span>Growatt API token</span>
              <PasswordInput
                value={growattApiToken}
                onChange={setGrowattApiToken}
                placeholder="Optional"
                autoComplete="off"
                autoFocus
              />
            </label>
            {error && <p className="auth-form__error">{error}</p>}
            <button type="submit" className="auth-form__submit" disabled={submitting}>
              {submitting ? 'Finishing…' : 'Finish setup'}
            </button>
            <button
              type="button"
              className="auth-form__secondary"
              onClick={handleSkip}
              disabled={submitting}
            >
              Skip for now
            </button>
            <button
              type="button"
              className="auth-form__secondary"
              onClick={() => setStep('account')}
              disabled={submitting}
            >
              Back
            </button>
          </form>
        </div>
      </div>
    )
  }

  return (
    <div className="auth-screen">
      <div className="auth-screen__card">
        <h1 className="auth-screen__title">Welcome to Energy Tracker</h1>
        <p className="auth-screen__subtitle">
          This is the first time the app has run. Connect your Octopus Energy account.
        </p>
        <form className="auth-form" onSubmit={handleAccountStepSubmit}>
          <label className="auth-form__field">
            <span>Octopus account number</span>
            <input
              value={octopusAccountNumber}
              onChange={(e) => setOctopusAccountNumber(e.target.value)}
              placeholder="A-XXXXXXXX"
              required
            />
          </label>
          <label className="auth-form__field">
            <span>Octopus API auth token</span>
            <PasswordInput
              value={octopusAuthToken}
              onChange={setOctopusAuthToken}
              placeholder="sk_live_..."
              autoComplete="off"
              required
            />
          </label>
          {error && <p className="auth-form__error">{error}</p>}
          <button type="submit" className="auth-form__submit">
            Next
          </button>
        </form>
      </div>
    </div>
  )
}
