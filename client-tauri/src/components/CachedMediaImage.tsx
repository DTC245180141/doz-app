import { useState } from 'react'
import { getApiBaseUrl } from '../lib/appSettings'
import { resolveCachedMediaSrc } from '../lib/tauriApi'

interface CachedMediaImageProps {
  relativeUrl: string
  apiBaseUrl?: string
  alt: string
  className?: string
}

/**
 * Loads feed/memory images through Rust's native disk LRU cache protocol (`imgcache`),
 * falling back gracefully to direct HTTP if protocol loading fails.
 */
export function CachedMediaImage({
  relativeUrl,
  apiBaseUrl,
  alt,
  className,
}: CachedMediaImageProps) {
  const [failedUrl, setFailedUrl] = useState<string | null>(null)
  const normalized = relativeUrl.startsWith('/')
    ? relativeUrl
    : `/${relativeUrl}`
  const isFallback = failedUrl === normalized
  const effectiveBaseUrl = (apiBaseUrl || getApiBaseUrl()).replace(/\/+$/, '')
  const src = isFallback
    ? `${effectiveBaseUrl}${normalized}`
    : resolveCachedMediaSrc(normalized, effectiveBaseUrl)

  return (
    <img
      src={src}
      alt={alt}
      loading="lazy"
      decoding="async"
      onError={() => {
        if (!isFallback) setFailedUrl(normalized)
      }}
      className={className}
    />
  )
}
