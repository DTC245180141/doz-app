export type ClientSessionStage = 'GATE' | 'AUTH' | 'MAIN'

export type PerformanceTier = 'LOW_END' | 'MID_RANGE' | 'HIGH_END'

export interface HardwareTelemetry {
  device_model: string
  manufacturer: string
  android_sdk: number
  total_ram_mb: number
  available_ram_mb: number
  cpu_cores: number
  cpu_arch: string
  app_version: string
}

export interface DeviceOptimizationConfig {
  tier: PerformanceTier
  max_image_cache_mb: number
  enable_animations: boolean
}

export interface DeviceTelemetrySnapshot {
  hardware: HardwareTelemetry
  tier: PerformanceTier
  optimization: DeviceOptimizationConfig
  process_ram_mb: number
}

export interface LiveMemorySnapshot {
  process_ram_mb: number
  available_ram_mb: number
  total_ram_mb: number
}

export interface ImageCacheStats {
  used_bytes: number
  used_mb: number
  max_bytes: number
  max_mb: number
  entry_count: number
}

export interface TelemetryPingResponse {
  recorded_at: string
  optimization: DeviceOptimizationConfig
}

export interface UserProfile {
  id: string
  username: string
  display_name: string
  public_key_x25519: string
  avatar_url?: string | null
  cover_url?: string | null
  bio?: string
  mood_status?: string
  nickname_for_partner?: string
  birthday?: string | null
  gender?: string
  profile_theme?: string
  is_online?: boolean
  last_seen_at: string
  created_at: string
}

export interface UpdateProfileRequest {
  display_name?: string
  bio?: string
  mood_status?: string
  avatar_url?: string
  cover_url?: string
  nickname_for_partner?: string
  birthday?: string | null
  gender?: string
  profile_theme?: string
  public_key_x25519?: string
}

export interface ExportedIdentityBundle {
  device_id: string
  public_key_x25519: string
  private_key_x25519: string
}

export interface ChangePasswordRequest {
  current_password: string
  new_password: string
}

export interface UserSessionDto {
  id: string
  jti: string
  device_id: string
  device_model: string
  is_current: boolean
  created_at: string
  expires_at: string
}

export interface BlockedUserDto {
  id: string
  username: string
  display_name: string
  avatar_url?: string
  blocked_at: string
}

export interface DeleteAccountRequest {
  password: string
}

export interface ClientSessionSnapshot {
  stage: ClientSessionStage
  device_id: string
  public_key_x25519: string
  user?: UserProfile
  optimization: DeviceOptimizationConfig
  api_base_url: string
}

export interface ApiResponse<T> {
  success: boolean
  data?: T
  error_code?: string
  message?: string
}
