import type { ExportedIdentityBundle } from '../types/session'
import { exportE2eeIdentity, restoreE2eeIdentity } from './tauriApi'

export const BACKUP_PREFIX = 'SOULLINK:E2EE:v1:'
const LOCAL_STORAGE_FALLBACK_KEY = 'soullink_e2ee_mock_identity'

export interface KeyFingerprint {
  full: string
  short: string
  safetyNumber: string
}

export interface EncryptedBackupContainer {
  version: 1
  app: 'SoulLink'
  created_at: string
  device_id: string
  public_key_x25519: string
  encrypted: true
  kdf: {
    algorithm: 'PBKDF2'
    salt_b64: string
    iterations: number
    hash: 'SHA-256'
  }
  cipher: {
    algorithm: 'AES-GCM'
    iv_b64: string
    ciphertext_b64: string
  }
}

export interface PlainBackupContainer {
  version: 1
  app: 'SoulLink'
  created_at: string
  device_id: string
  public_key_x25519: string
  encrypted: false
  private_key_x25519: string
}

export type BackupContainer = EncryptedBackupContainer | PlainBackupContainer

export type ParseBackupResult =
  | {
      success: true
      bundle: ExportedIdentityBundle
      isEncrypted: boolean
    }
  | {
      success: false
      error: string
      needsPassword?: boolean
    }

/**
 * Base64 encode an ArrayBuffer or Uint8Array.
 */
export function bytesToBase64(bytes: Uint8Array): string {
  let binary = ''
  const len = bytes.byteLength
  for (let i = 0; i < len; i++) {
    binary += String.fromCharCode(bytes[i])
  }
  return btoa(binary)
}

/**
 * Base64 decode a string to Uint8Array.
 */
export function base64ToBytes(base64: string): Uint8Array {
  const clean = base64.trim().replace(/\s+/g, '')
  const binary = atob(clean)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i)
  }
  return bytes
}

/**
 * Generates formatted key fingerprints and safety numbers from an X25519 public key.
 */
export async function formatKeyFingerprint(
  publicKeyB64: string,
): Promise<KeyFingerprint> {
  const cleanKey = publicKeyB64.trim()
  if (!cleanKey) {
    return {
      full: 'N/A',
      short: 'CHƯA CẬP NHẬT',
      safetyNumber: '00000 00000',
    }
  }

  let rawBytes: Uint8Array
  try {
    rawBytes = base64ToBytes(cleanKey)
  } catch {
    rawBytes = new TextEncoder().encode(cleanKey)
  }

  // SHA-256 hash of the public key
  const digest = await crypto.subtle.digest('SHA-256', rawBytes.buffer as ArrayBuffer)
  const hashBytes = new Uint8Array(digest)
  const hex = Array.from(hashBytes)
    .map((b) => b.toString(16).padStart(2, '0').toUpperCase())

  // Full fingerprint with colons (32 pairs)
  const full = hex.join(':')

  // Short fingerprint: first 16 hex chars grouped into 4 blocks of 4 chars
  const flatHex = hex.join('')
  const short = [
    flatHex.slice(0, 4),
    flatHex.slice(4, 8),
    flatHex.slice(8, 12),
    flatHex.slice(12, 16),
  ].join(' · ')

  // Safety Number (12 numeric digits in 4 chunks of 3 digits for easy verbal verification)
  const chunks: string[] = []
  for (let i = 0; i < 4; i++) {
    const val =
      ((hashBytes[i * 2] << 8) | hashBytes[i * 2 + 1]) % 1000
    chunks.push(val.toString().padStart(3, '0'))
  }
  const safetyNumber = chunks.join(' ')

  return { full, short, safetyNumber }
}

/**
 * Derives an AES-GCM 256-bit key from a user passphrase using PBKDF2.
 */
async function deriveEncryptionKey(
  password: string,
  salt: Uint8Array,
  iterations = 100000,
): Promise<CryptoKey> {
  const enc = new TextEncoder()
  const keyMaterial = await crypto.subtle.importKey(
    'raw',
    enc.encode(password),
    'PBKDF2',
    false,
    ['deriveKey'],
  )

  return crypto.subtle.deriveKey(
    {
      name: 'PBKDF2',
      salt: salt.buffer as ArrayBuffer,
      iterations,
      hash: 'SHA-256',
    },
    keyMaterial,
    { name: 'AES-GCM', length: 256 },
    false,
    ['encrypt', 'decrypt'],
  )
}

/**
 * Creates an exported backup payload string.
 * If password is provided, encrypts the private key with PBKDF2 + AES-GCM.
 */
export async function createE2eeBackupPayload(
  bundle: ExportedIdentityBundle,
  password?: string,
): Promise<string> {
  const cleanPassword = password?.trim()

  let container: BackupContainer

  if (cleanPassword && cleanPassword.length > 0) {
    const salt = crypto.getRandomValues(new Uint8Array(16))
    const iv = crypto.getRandomValues(new Uint8Array(12))
    const cryptoKey = await deriveEncryptionKey(cleanPassword, salt)

    const enc = new TextEncoder()
    const plaintextBytes = enc.encode(
      JSON.stringify({
        private_key_x25519: bundle.private_key_x25519,
        device_id: bundle.device_id,
      }),
    )

    const ciphertextBuffer = await crypto.subtle.encrypt(
      {
        name: 'AES-GCM',
        iv: iv.buffer as ArrayBuffer,
      },
      cryptoKey,
      plaintextBytes,
    )

    container = {
      version: 1,
      app: 'SoulLink',
      created_at: new Date().toISOString(),
      device_id: bundle.device_id,
      public_key_x25519: bundle.public_key_x25519,
      encrypted: true,
      kdf: {
        algorithm: 'PBKDF2',
        salt_b64: bytesToBase64(salt),
        iterations: 100000,
        hash: 'SHA-256',
      },
      cipher: {
        algorithm: 'AES-GCM',
        iv_b64: bytesToBase64(iv),
        ciphertext_b64: bytesToBase64(new Uint8Array(ciphertextBuffer)),
      },
    }
  } else {
    container = {
      version: 1,
      app: 'SoulLink',
      created_at: new Date().toISOString(),
      device_id: bundle.device_id,
      public_key_x25519: bundle.public_key_x25519,
      encrypted: false,
      private_key_x25519: bundle.private_key_x25519,
    }
  }

  const json = JSON.stringify(container)
  const b64 = bytesToBase64(new TextEncoder().encode(json))
  return `${BACKUP_PREFIX}${b64}`
}

/**
 * Parses and optionally decrypts an E2EE backup string.
 */
export async function parseE2eeBackupPayload(
  rawInput: string,
  password?: string,
): Promise<ParseBackupResult> {
  const clean = rawInput.trim()
  if (!clean) {
    return { success: false, error: 'Vui lòng dán chuỗi sao lưu mã khóa E2EE.' }
  }

  let jsonStr = ''

  // 1. Try stripping prefix
  let candidate = clean
  if (candidate.startsWith(BACKUP_PREFIX)) {
    candidate = candidate.slice(BACKUP_PREFIX.length).trim()
  }

  // 2. Try decoding as base64 JSON
  try {
    const decodedBytes = base64ToBytes(candidate)
    jsonStr = new TextDecoder().decode(decodedBytes)
  } catch {
    // If not base64, maybe direct JSON or direct private key string
    jsonStr = candidate
  }

  // 3. Try parsing JSON container
  let container: BackupContainer | null = null
  try {
    container = JSON.parse(jsonStr) as BackupContainer
  } catch {
    // Check if user directly pasted a 32-byte Base64 private key
    try {
      const rawKeyBytes = base64ToBytes(clean)
      if (rawKeyBytes.length === 32) {
        return {
          success: true,
          isEncrypted: false,
          bundle: {
            device_id: '',
            public_key_x25519: '',
            private_key_x25519: clean,
          },
        }
      }
    } catch {
      // Not raw key
    }

    return {
      success: false,
      error: 'Định dạng chuỗi sao lưu không hợp lệ. Vui lòng kiểm tra lại.',
    }
  }

  if (!container || (container.app !== 'SoulLink' && !('encrypted' in container))) {
    return {
      success: false,
      error: 'Mã sao lưu không thuộc về ứng dụng SoulLink.',
    }
  }

  // 4. Handle unencrypted container
  if (!container.encrypted) {
    const privKey = container.private_key_x25519?.trim()
    if (!privKey) {
      return { success: false, error: 'Mã sao lưu không chứa khóa riêng tư.' }
    }
    return {
      success: true,
      isEncrypted: false,
      bundle: {
        device_id: container.device_id,
        public_key_x25519: container.public_key_x25519,
        private_key_x25519: privKey,
      },
    }
  }

  // 5. Handle encrypted container
  if (!password || password.trim().length === 0) {
    return {
      success: false,
      needsPassword: true,
      error:
        'Mã sao lưu này được bảo vệ bằng mật khẩu. Vui lòng nhập mật khẩu sao lưu để giải mã.',
    }
  }

  try {
    const salt = base64ToBytes(container.kdf.salt_b64)
    const iv = base64ToBytes(container.cipher.iv_b64)
    const ciphertext = base64ToBytes(container.cipher.ciphertext_b64)

    const cryptoKey = await deriveEncryptionKey(
      password.trim(),
      salt,
      container.kdf.iterations || 100000,
    )

    const decryptedBuffer = await crypto.subtle.decrypt(
      {
        name: 'AES-GCM',
        iv: iv.buffer as ArrayBuffer,
      },
      cryptoKey,
      ciphertext.buffer as ArrayBuffer,
    )

    const decryptedJson = new TextDecoder().decode(decryptedBuffer)
    const decryptedPayload = JSON.parse(decryptedJson) as {
      private_key_x25519?: string
      device_id?: string
    }

    const privKey = decryptedPayload.private_key_x25519?.trim()
    if (!privKey) {
      return { success: false, error: 'Dữ liệu giải mã không chứa khóa riêng tư.' }
    }

    return {
      success: true,
      isEncrypted: true,
      bundle: {
        device_id: decryptedPayload.device_id || container.device_id,
        public_key_x25519: container.public_key_x25519,
        private_key_x25519: privKey,
      },
    }
  } catch {
    return {
      success: false,
      needsPassword: true,
      error: 'Mật khẩu sao lưu không đúng hoặc dữ liệu mã hóa bị hư hại.',
    }
  }
}

/**
 * Exports the active E2EE key bundle via Tauri native bridge with web localStorage fallback.
 */
export async function getActiveE2eeBundle(): Promise<ExportedIdentityBundle> {
  try {
    const res = await exportE2eeIdentity()
    if (res.success && res.data) {
      return res.data
    }
    throw new Error(res.message || 'Không thể xuất khóa từ Tauri core')
  } catch {
    // Browser fallback
    const saved = localStorage.getItem(LOCAL_STORAGE_FALLBACK_KEY)
    if (saved) {
      try {
        return JSON.parse(saved) as ExportedIdentityBundle
      } catch {
        // Ignore fallback parse error
      }
    }
    // Generate mock fallback for browser testing
    const mockPriv = bytesToBase64(crypto.getRandomValues(new Uint8Array(32)))
    const mockPub = bytesToBase64(crypto.getRandomValues(new Uint8Array(32)))
    const mockBundle: ExportedIdentityBundle = {
      device_id: 'browser-mock-device',
      public_key_x25519: mockPub,
      private_key_x25519: mockPriv,
    }
    localStorage.setItem(LOCAL_STORAGE_FALLBACK_KEY, JSON.stringify(mockBundle))
    return mockBundle
  }
}

/**
 * Restores an E2EE private key via Tauri native bridge with web localStorage fallback.
 */
export async function applyRestoredE2eeKey(
  privateKeyB64: string,
): Promise<{ success: boolean; error?: string }> {
  try {
    const res = await restoreE2eeIdentity(privateKeyB64)
    if (res.success) {
      return { success: true }
    }
    return { success: false, error: res.message || 'Lỗi khôi phục khóa trong Tauri' }
  } catch (err: unknown) {
    // Browser fallback
    const errText = err instanceof Error ? err.message : String(err)
    if (typeof window !== 'undefined' && !('__TAURI_INTERNALS__' in window)) {
      const mockBundle: ExportedIdentityBundle = {
        device_id: 'browser-mock-device',
        public_key_x25519: bytesToBase64(crypto.getRandomValues(new Uint8Array(32))),
        private_key_x25519: privateKeyB64,
      }
      localStorage.setItem(LOCAL_STORAGE_FALLBACK_KEY, JSON.stringify(mockBundle))
      return { success: true }
    }
    return { success: false, error: errText }
  }
}
