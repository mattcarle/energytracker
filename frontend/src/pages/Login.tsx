import { loginUrl } from '../api/client'
import './AuthScreen.css'

export default function Login({ failed }: { failed?: boolean }) {
  return (
    <div className="auth-screen">
      <div className="auth-screen__card">
        <h1 className="auth-screen__title">Energy Tracker</h1>
        <p className="auth-screen__subtitle">Sign in with your carle7.com account to continue.</p>
        {failed && <p className="auth-form__error">Sign-in failed. Please try again.</p>}
        <a className="auth-form__submit" href={loginUrl} style={{ textAlign: 'center', textDecoration: 'none' }}>
          Sign in
        </a>
      </div>
    </div>
  )
}
