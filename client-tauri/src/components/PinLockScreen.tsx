import { useState, useEffect, useCallback } from 'react'
import { Lock, Delete, Check, ShieldCheck } from 'lucide-react'
import { verifyAppPin } from '../lib/appSettings'

interface PinLockScreenProps {
  onUnlock: () => void
  title?: string
  subtitle?: string
}

export function PinLockScreen({
  onUnlock,
  title = 'Khóa ứng dụng',
  subtitle = 'Nhập mã PIN bảo mật để tiếp tục',
}: PinLockScreenProps) {
  const [pin, setPin] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [isShaking, setIsShaking] = useState(false)
  const [isVerifying, setIsVerifying] = useState(false)

  const triggerVibrate = useCallback(() => {
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      try {
        navigator.vibrate([40, 60, 40])
      } catch {
        // Ignore vibration errors
      }
    }
  }, [])

  const handleVerify = useCallback(
    async (candidatePin: string) => {
      if (isVerifying || candidatePin.length < 4) return
      setIsVerifying(true)
      setError(null)

      try {
        const ok = await verifyAppPin(candidatePin)
        if (ok) {
          onUnlock()
        } else {
          setIsShaking(true)
          setError('Mã PIN không chính xác')
          triggerVibrate()
          setTimeout(() => {
            setPin('')
            setIsShaking(false)
          }, 450)
        }
      } catch {
        setError('Lỗi xác thực mã PIN')
        setPin('')
      } finally {
        setIsVerifying(false)
      }
    },
    [isVerifying, onUnlock, triggerVibrate],
  )

  const handlePressDigit = useCallback(
    (digit: string) => {
      if (isVerifying) return
      setError(null)
      if (pin.length < 6) {
        const next = pin + digit
        setPin(next)
        // If reached max length (6 digits), auto verify immediately
        if (next.length === 6) {
          void handleVerify(next)
        }
      }
    },
    [handleVerify, isVerifying, pin],
  )

  const handleDelete = useCallback(() => {
    if (isVerifying) return
    setError(null)
    setPin((prev) => prev.slice(0, -1))
  }, [isVerifying])

  const handleClear = useCallback(() => {
    if (isVerifying) return
    setError(null)
    setPin('')
  }, [isVerifying])

  // Support physical keyboard
  useEffect(() => {
    function handleKeyDown(e: KeyboardEvent) {
      if (/^[0-9]$/.test(e.key)) {
        handlePressDigit(e.key)
      } else if (e.key === 'Backspace') {
        handleDelete()
      } else if (e.key === 'Escape') {
        handleClear()
      } else if (e.key === 'Enter' && pin.length >= 4) {
        void handleVerify(pin)
      }
    }

    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [handleClear, handleDelete, handlePressDigit, handleVerify, pin])

  const keypadRows = [
    ['1', '2', '3'],
    ['4', '5', '6'],
    ['7', '8', '9'],
  ]

  return (
    <div className="fixed inset-0 z-[9999] bg-slate-950 text-slate-100 flex flex-col items-center justify-between p-6 select-none overflow-hidden">
      {/* Top Header */}
      <div className="pt-8 sm:pt-12 flex flex-col items-center text-center space-y-3">
        <div className="w-16 h-16 rounded-3xl bg-indigo-500/15 border border-indigo-500/30 flex items-center justify-center text-indigo-400 shadow-lg">
          <Lock className="w-8 h-8" />
        </div>

        <div>
          <h1 className="text-xl font-bold tracking-tight text-white">{title}</h1>
          <p className="text-xs text-slate-400 mt-1">{subtitle}</p>
        </div>

        {/* PIN Dots (6 slots for 4-6 digits) */}
        <div
          className={`flex items-center gap-3.5 pt-4 pb-2 transition-transform ${
            isShaking ? 'animate-pin-shake' : ''
          }`}
        >
          {Array.from({ length: 6 }).map((_, index) => {
            const isFilled = index < pin.length
            return (
              <div
                key={index}
                className={`w-3.5 h-3.5 rounded-full transition-all duration-150 ${
                  error
                    ? 'bg-rose-500 border-rose-500 shadow-[0_0_12px_rgba(244,63,94,0.6)]'
                    : isFilled
                      ? 'bg-indigo-500 border-indigo-500 shadow-[0_0_10px_rgba(99,102,241,0.5)] scale-110'
                      : 'border-2 border-slate-700 bg-transparent'
                }`}
              />
            )
          })}
        </div>

        {/* Error / Status message */}
        <div className="h-5">
          {error ? (
            <p className="text-xs font-semibold text-rose-400 animate-fadeIn">{error}</p>
          ) : isVerifying ? (
            <p className="text-xs text-indigo-300">Đang kiểm tra...</p>
          ) : pin.length >= 4 ? (
            <p className="text-[11px] text-slate-400">Bấm Xác nhận hoặc nhập tiếp</p>
          ) : null}
        </div>
      </div>

      {/* Numeric Keypad Grid */}
      <div className="w-full max-w-xs space-y-3 pb-6">
        {keypadRows.map((row, rIdx) => (
          <div key={rIdx} className="grid grid-cols-3 gap-4 place-items-center">
            {row.map((digit) => (
              <button
                key={digit}
                type="button"
                disabled={isVerifying}
                onClick={() => handlePressDigit(digit)}
                className="w-16 h-16 sm:w-18 sm:h-18 rounded-full border border-slate-800 bg-slate-900/90 hover:bg-slate-800 active:scale-95 transition-all flex flex-col items-center justify-center text-2xl font-semibold text-white shadow-md active:bg-indigo-600 disabled:opacity-50"
              >
                <span>{digit}</span>
              </button>
            ))}
          </div>
        ))}

        {/* Bottom Keypad Row: Left Action (Clear or Submit) + '0' + Right Action (Delete) */}
        <div className="grid grid-cols-3 gap-4 place-items-center">
          {pin.length >= 4 ? (
            <button
              type="button"
              disabled={isVerifying}
              onClick={() => void handleVerify(pin)}
              className="w-16 h-16 sm:w-18 sm:h-18 rounded-full border border-emerald-500/40 bg-emerald-500/20 hover:bg-emerald-500/30 active:scale-95 transition-all flex items-center justify-center text-emerald-300 shadow-md"
              title="Xác nhận mở khóa"
            >
              <Check className="w-7 h-7" />
            </button>
          ) : pin.length > 0 ? (
            <button
              type="button"
              disabled={isVerifying}
              onClick={handleClear}
              className="w-16 h-16 sm:w-18 sm:h-18 rounded-full border border-slate-800 bg-slate-900/50 hover:bg-slate-800 active:scale-95 transition-all flex items-center justify-center text-xs font-semibold text-slate-400 hover:text-white"
            >
              Xóa hết
            </button>
          ) : (
            <div className="w-16 h-16" />
          )}

          <button
            type="button"
            disabled={isVerifying}
            onClick={() => handlePressDigit('0')}
            className="w-16 h-16 sm:w-18 sm:h-18 rounded-full border border-slate-800 bg-slate-900/90 hover:bg-slate-800 active:scale-95 transition-all flex flex-col items-center justify-center text-2xl font-semibold text-white shadow-md active:bg-indigo-600 disabled:opacity-50"
          >
            <span>0</span>
          </button>

          <button
            type="button"
            disabled={isVerifying || pin.length === 0}
            onClick={handleDelete}
            className="w-16 h-16 sm:w-18 sm:h-18 rounded-full border border-slate-800 bg-slate-900/50 hover:bg-slate-800 active:scale-95 transition-all flex items-center justify-center text-slate-300 hover:text-white disabled:opacity-30 disabled:pointer-events-none"
            title="Xóa ký tự"
          >
            <Delete className="w-6 h-6" />
          </button>
        </div>
      </div>

      {/* Footer Info */}
      <div className="pb-2 text-center flex items-center justify-center gap-1.5 text-[11px] text-slate-500">
        <ShieldCheck className="w-3.5 h-3.5 text-indigo-400" />
        <span>Mã PIN được bảo vệ bằng mã hóa SHA-256 trên thiết bị</span>
      </div>
    </div>
  )
}
