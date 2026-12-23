import { useEffect } from 'react'
import { loginUrl } from '../api/client'
import './AuthScreen.css'

interface LoginProps {
  failed?: boolean
  loggedOut?: boolean
}

/**
 * A logged-out visitor is sent straight to the shared carle7.com login. This page only stays on screen after logging
 * out or when logging in failed, so it never redirects on its own then (that would loop if login keeps failing).
 */
export default function Login({ failed, loggedOut }: LoginProps) {
  const stay = failed || loggedOut
  useEffect(() => {
    if (!stay) window.location.replace(loginUrl)
  }, [stay])

  if (!stay) {
    return (
      <div className="auth-screen">
        <div className="auth-screen__card">
          <p className="auth-screen__subtitle">Taking you to sign in…</p>
        </div>
      </div>
    )
  }

  return (
    <div className="auth-screen">
      <div className="auth-screen__card">
        <h1 className="auth-screen__title">{failed ? 'Sign-in failed' : 'You are logged out'}</h1>
        <p className="auth-screen__subtitle">
          {failed ? "Sorry, we couldn't sign you in. Please try again." : 'You have been logged out of Energy Tracker.'}
        </p>
        <a className="auth-form__submit" href={loginUrl} style={{ textAlign: 'center', textDecoration: 'none' }}>
          {failed ? 'Try again' : 'Log in'}
        </a>
        <p><a href="https://carle7.com/">Back to carle7.com</a></p>
      </div>
    </div>
  )
}
