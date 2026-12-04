import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { getBrainConfig, isValidBrainUrl, pingBrain, requestBrainAdvice } from '../src/lib/brain.js'

const root = resolve(import.meta.dirname, '..')
const source = readFileSync(resolve(root, 'src/lib/brain.js'), 'utf8')

test('brain client has no baked endpoint', () => {
  const urls = source.match(/https?:\/\/[^\s'"`]+/g) || []
  assert.deepEqual(urls, [], `unexpected baked endpoint(s): ${urls.join(', ')}`)
})

test('brain config is opt-in and bounded', () => {
  assert.deepEqual(getBrainConfig({}), { url: '', enabled: false, secret: '', timeoutMs: 8000 })
  const cfg = getBrainConfig({ brainUrl: 'https://x.example/a', brainEnabled: true, brainSecret: 's', brainTimeoutMs: 999999 })
  assert.equal(cfg.enabled, true)
  assert.equal(cfg.timeoutMs, 30000)
  assert.equal(getBrainConfig({ brainTimeoutMs: 10 }).timeoutMs, 8000)
})

test('brain URL must be https', () => {
  assert.equal(isValidBrainUrl('https://example.com/advice'), true)
  assert.equal(isValidBrainUrl('http://example.com/advice'), false)
  assert.equal(isValidBrainUrl('not a url'), false)
  assert.equal(isValidBrainUrl(''), false)
})

test('disabled brain never calls fetch', async () => {
  let called = false
  const res = await requestBrainAdvice({ a: 1 }, {}, async () => { called = true })
  assert.equal(res.skipped, true)
  assert.equal(res.reason, 'BRAIN_DISABLED')
  assert.equal(called, false)
})

test('invalid URL is rejected before fetch', async () => {
  let called = false
  const res = await requestBrainAdvice({}, { brainEnabled: true, brainUrl: 'http://x' }, async () => { called = true })
  assert.equal(res.reason, 'BRAIN_URL_INVALID')
  assert.equal(called, false)
})

test('enabled brain posts JSON and signs the body', async () => {
  let seen = null
  const res = await requestBrainAdvice(
    { phase: 'YOUR_TURN' },
    { brainEnabled: true, brainUrl: 'https://brain.example/advice', brainSecret: 'shh' },
    async (url, init) => {
      seen = { url, init }
      return { ok: true, status: 200, text: async () => '{"aim":0.5}' }
    }
  )
  assert.equal(res.ok, true)
  assert.equal(res.status, 200)
  assert.equal(seen.url, 'https://brain.example/advice')
  assert.equal(seen.init.method, 'POST')
  assert.match(seen.init.headers['x-d0j-signature'], /^sha256=[0-9a-f]{64}$/)
  const body = JSON.parse(seen.init.body)
  assert.equal(body.kind, 'd0j.advice')
  assert.deepEqual(body.payload, { phase: 'YOUR_TURN' })
})

test('ping works even when the enable toggle is off', async () => {
  let seen = null
  const res = await pingBrain(
    { brainEnabled: false, brainUrl: 'https://brain.example/advice' },
    async (url, init) => { seen = init; return { ok: true, status: 204, text: async () => '' } }
  )
  assert.equal(res.ok, true)
  assert.ok(seen)
})
