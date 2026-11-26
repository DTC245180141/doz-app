import type { ModerationResult, UserContactDto } from './chat'

export type CoupleStateKind = 'NONE' | 'PENDING' | 'ACTIVE'
export type CoupleStatus = 'PENDING' | 'ACTIVE' | 'BROKEN'

export interface CoupleInfoDto {
  id: string
  invite_code: string
  user_1_id: string
  user_2_id?: string
  couple_title: string
  anniversary_date: string
  love_start_date?: string
  status: CoupleStatus
  created_at: string
}

export interface ClientCoupleStatus {
  state: CoupleStateKind
  couple?: CoupleInfoDto
  partner?: UserContactDto
  api_base_url: string
}

export interface DecryptedCoupleMemory {
  id: string
  couple_id: string
  author_id: string
  title: string
  note: string
  image_url?: string
  memory_date: string
  created_at: string
  is_sensitive: boolean
  warning_reason?: string
}

export interface DecryptedCoupleMemoriesPage {
  memories: DecryptedCoupleMemory[]
  next_before_date?: string
  next_before?: string
  has_more: boolean
}

export interface CreateMemoryOutcome {
  created: boolean
  requires_confirmation: boolean
  moderation?: ModerationResult
  memory?: DecryptedCoupleMemory
}

export interface AnniversaryDto {
  id: string
  couple_id: string
  title: string
  event_date: string
  is_recurring: boolean
  icon: string
  created_at: string
}

export interface CreateAnniversaryRequest {
  title: string
  event_date: string
  is_recurring?: boolean
  icon?: string
}

export interface UpdateAnniveDateRequest {
  love_start_date: string
}

