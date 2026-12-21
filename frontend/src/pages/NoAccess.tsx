import './AuthScreen.css'

export default function NoAccess({ email, onLogout }: { email: string | null; onLogout: () => void }) {
  return (
    <div className="auth-screen">
      <div className="auth-screen__card">
        <h1 className="auth-screen__title">No access</h1>
        <p className="auth-screen__subtitle">
          {email ? `${email} is` : 'This account is'} signed in, but does not have access to Energy Tracker. Ask the
          administrator to grant it.
        </p>
        <button type="button" className="auth-form__submit" onClick={onLogout}>
          Log out
        </button>
      </div>
    </div>
  )
}
