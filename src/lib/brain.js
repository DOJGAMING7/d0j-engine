// D0J Engine — brain / cheat-response client.
// No endpoint is baked in here on purpose: the URL comes from user settings
// (Settings → CHEAT RESPONSE). Requests are opt-in, bounded by a timeout, and
// never carry credentials other than the optional HMAC signature the user set.

import { BUILD_LABEL, TARGET_BUILD } from './config.js'

const DEFAULT_TIMEOUT_MS = 8000

export function getBrainConfig(settings = {}) {
  const timeout = Number(settings.brainTimeoutMs)
  return {
    url: String(settings.brainUrl || '').trim(),
    enabled: settings.brainEnabled === true,
    secret: String(settings.brainSecret || ''),
    timeoutMs: Number.isFinite(timeout) && timeout >= 1000 ? Math.min(30000, timeout) : DEFAULT_TIMEOUT_MS
  }
}

export function isValidBrainUrl(url) {
  const value = String(url || '').trim()
  if (!/^https:\/\/[^\s]+$/i.test(value)) return false
  try {
    const parsed = new URL(value)
    return parsed.protocol === 'https:' && !!parsed.hostname
  } catch {
    return false
  }
}

function toHex(buffer) {
  return Array.from(new Uint8Array(buffer)).map(b => b.toString(16).padStart(2, '0')).join('')
}

async function signBody(secret, body) {
  if (!secret) return ''
  const subtle = globalThis.crypto?.subtle
  if (!subtle) throw new Error('HMAC_UNAVAILABLE')
  const enc = new TextEncoder()
  const key = await subtle.importKey('raw', enc.encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign'])
  const mac = await subtle.sign('HMAC', key, enc.encode(body))
  return toHex(mac)
}

/**
 * POST a state snapshot to the user-supplied brain endpoint.
 * Returns a plain result object; never throws for network/protocol failures.
 */
export async function requestBrainAdvice(payload, settings = {}, fetchImpl = globalThis.fetch) {
  const cfg = getBrainConfig(settings)
  if (!cfg.enabled) return { ok: false, skipped: true, reason: 'BRAIN_DISABLED' }
  if (!isValidBrainUrl(cfg.url)) return { ok: false, reason: 'BRAIN_URL_INVALID' }
  if (typeof fetchImpl !== 'function') return { ok: false, reason: 'FETCH_UNAVAILABLE' }

  const body = JSON.stringify({
    kind: 'd0j.advice',
    build: BUILD_LABEL,
    target: TARGET_BUILD,
    at: Date.now(),
    payload: payload ?? null
  })

  const headers = { 'content-type': 'application/json' }
  try {
    const signature = await signBody(cfg.secret, body)
    if (signature) headers['x-d0j-signature'] = `sha256=${signature}`
  } catch (e) {
    return { ok: false, reason: String(e?.message || e) }
  }

  const controller = typeof AbortController === 'function' ? new AbortController() : null
  const timer = controller ? setTimeout(() => controller.abort(), cfg.timeoutMs) : null
  try {
    const res = await fetchImpl(cfg.url, {
      method: 'POST',
      headers,
      body,
      signal: controller?.signal
    })
    if (timer) clearTimeout(timer)
    const text = await res.text()
    let data = null
    try { data = JSON.parse(text) } catch { data = null }
    return {
      ok: res.ok === true,
      status: res.status,
      data,
      text: data ? '' : text.slice(0, 2000)
    }
  } catch (e) {
    if (timer) clearTimeout(timer)
    return { ok: false, reason: String(e?.message || e) }
  }
}

/** Test the endpoint even when the enable toggle is off. */
export async function pingBrain(settings = {}, fetchImpl = globalThis.fetch) {
  return requestBrainAdvice({ ping: true }, { ...settings, brainEnabled: true }, fetchImpl)
}
