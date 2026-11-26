import { useState, type FormEvent } from 'react'
import { loginAccount, registerAccount } from '../lib/tauriApi'
import type { ClientSessionSnapshot } from '../types/session'

interface AuthScreenProps {
  publicKeyX25519: string
  onAuthenticated: (snapshot: ClientSessionSnapshot) => void
  onGateExpired: () => void
}

type AuthMode = 'login' | 'register'

const USERNAME_PATTERN = /^[a-z0-9_]{3,20}$/

export function AuthScreen({
  publicKeyX25519,
  onAuthenticated,
  onGateExpired,
}: AuthScreenProps) {
  const [mode, setMode] = useState<AuthMode>('login')
  const [username, setUsername] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)

  function switchMode(nextMode: AuthMode) {
    setMode(nextMode)
    setErrorMessage(null)
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const cleanUsername = username.trim().toLowerCase()
    const cleanDisplayName = displayName.trim()

    if (mode === 'register') {
      if (!USERNAME_PATTERN.test(cleanUsername)) {
        setErrorMessage(
          'Username phải dài 3-20 ký tự, chỉ gồm chữ thường (a-z), số (0-9) và dấu gạch dưới (_).',
        )
        return
      }
      if (!cleanDisplayName || cleanDisplayName.length > 64) {
        setErrorMessage('Tên hiển thị phải từ 1 đến 64 ký tự.')
        return
      }
      if (password.length < 8) {
        setErrorMessage('Mật khẩu phải có ít nhất 8 ký tự.')
        return
      }
    } else if (!cleanUsername || !password) {
      setErrorMessage('Vui lòng nhập đầy đủ username và mật khẩu.')
      return
    }

    setSubmitting(true)
    setErrorMessage(null)

    try {
      const response =
        mode === 'register'
          ? await registerAccount({
              username: cleanUsername,
              displayName: cleanDisplayName,
              password,
            })
          : await loginAccount({
              username: cleanUsername,
              password,
            })

      if (response.success && response.data) {
        onAuthenticated(response.data)
        return
      }

      if (
        response.error_code === 'ERR_GATE_EXPIRED' ||
        response.error_code === 'ERR_DEVICE_MISMATCH'
      ) {
        onGateExpired()
        return
      }

      setErrorMessage(response.message || 'Xác thực tài khoản thất bại.')
    } catch {
      setErrorMessage('Lỗi giao tiếp lõi Rust cục bộ. Vui lòng thử lại.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <main className="min-h-screen bg-slate-950 text-slate-100 flex items-center justify-center p-5">
      <section className="w-full max-w-sm rounded-2xl border border-slate-800 bg-slate-900 p-6 shadow-xl">
        <header className="mb-5">
          <span className="inline-block rounded-full border border-emerald-500/30 bg-emerald-500/10 px-2.5 py-0.5 text-[11px] font-semibold uppercase tracking-wider text-emerald-300">
            E2EE Identity Ready
          </span>
          <h1 className="mt-3 text-xl font-bold tracking-tight text-white">
            {mode === 'login' ? 'Đăng nhập tài khoản' : 'Tạo tài khoản mới'}
          </h1>
          <p className="mt-1 text-sm text-slate-400">
            Khóa công khai X25519 của thiết bị sẽ được tự động đính kèm.
          </p>
        </header>

        <div className="mb-5 grid grid-cols-2 rounded-lg border border-slate-800 bg-slate-950 p-1">
          <button
            type="button"
            disabled={submitting}
            onClick={() => switchMode('login')}
            className={`rounded-md py-1.5 text-xs font-semibold transition-colors ${
              mode === 'login'
                ? 'bg-slate-800 text-white'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            Đăng nhập
          </button>
          <button
            type="button"
            disabled={submitting}
            onClick={() => switchMode('register')}
            className={`rounded-md py-1.5 text-xs font-semibold transition-colors ${
              mode === 'register'
                ? 'bg-slate-800 text-white'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            Đăng ký
          </button>
        </div>

        <form onSubmit={handleSubmit} className="space-y-3.5">
          <div>
            <label
              htmlFor="auth-username"
              className="mb-1 block text-xs font-medium uppercase tracking-wider text-slate-400"
            >
              Username
            </label>
            <input
              id="auth-username"
              type="text"
              autoComplete="username"
              autoCapitalize="none"
              spellCheck={false}
              disabled={submitting}
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              placeholder="soul_user_01"
              className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3.5 py-2.5 text-sm text-white placeholder-slate-600 focus:border-emerald-500 focus:outline-none transition-colors disabled:opacity-60"
            />
          </div>

          {mode === 'register' && (
            <div>
              <label
                htmlFor="auth-display-name"
                className="mb-1 block text-xs font-medium uppercase tracking-wider text-slate-400"
              >
                Tên hiển thị
              </label>
              <input
                id="auth-display-name"
                type="text"
                autoComplete="name"
                disabled={submitting}
                value={displayName}
                onChange={(e) => setDisplayName(e.target.value)}
                placeholder="Nguyễn Minh"
                className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3.5 py-2.5 text-sm text-white placeholder-slate-600 focus:border-emerald-500 focus:outline-none transition-colors disabled:opacity-60"
              />
            </div>
          )}

          <div>
            <label
              htmlFor="auth-password"
              className="mb-1 block text-xs font-medium uppercase tracking-wider text-slate-400"
            >
              Mật khẩu
            </label>
            <input
              id="auth-password"
              type="password"
              autoComplete={mode === 'register' ? 'new-password' : 'current-password'}
              disabled={submitting}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="••••••••"
              className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3.5 py-2.5 text-sm text-white placeholder-slate-600 focus:border-emerald-500 focus:outline-none transition-colors disabled:opacity-60"
            />
          </div>

          <div className="rounded-lg border border-slate-800 bg-slate-950 px-3 py-2">
            <p className="text-[11px] uppercase tracking-wider text-slate-500">
              X25519 Public Key (Auto-Attached)
            </p>
            <p className="mt-0.5 truncate font-mono text-[11px] text-emerald-400">
              {publicKeyX25519}
            </p>
          </div>

          {errorMessage && (
            <div
              role="alert"
              className="rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2.5 text-xs text-rose-200"
            >
              {errorMessage}
            </div>
          )}

          <button
            type="submit"
            disabled={submitting}
            className="w-full rounded-lg bg-emerald-600 py-2.5 text-sm font-semibold text-white hover:bg-emerald-500 active:bg-emerald-700 transition-colors disabled:cursor-not-allowed disabled:opacity-60"
          >
            {submitting
              ? mode === 'login'
                ? 'Đang đăng nhập...'
                : 'Đang khởi tạo danh tính E2EE...'
              : mode === 'login'
                ? 'Đăng nhập'
                : 'Đăng ký tài khoản'}
          </button>
        </form>
      </section>
    </main>
  )
}
