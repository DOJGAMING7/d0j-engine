// Build 3: the host must never System.load() the guest's packer itself, and
// every step between the proxy request and the game onCreate must leave a
// stage marker so a native abort is visible in the surviving log.

import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

const root = resolve(import.meta.dirname, '..')
const read = relative => readFileSync(resolve(root, relative), 'utf8')
const vmDir = 'android/app/src/main/java/com/d0j/engine/vm/'

test('host does not preload guest libraries before the guest owns them', () => {
  const core = read(vmDir + 'VMCore.java')
  assert.ok(!core.includes('VMNativeLibs.preload'),
    'VMCore.prepare must not load libloader.so from the host')
  assert.ok(core.includes('PREPARE_PRELOAD_SKIPPED_GUEST_OWNS_LIBS'))
  assert.ok(core.includes('PREPARE_EXTRACT_DONE'))
  assert.ok(core.includes('PREPARE_EXTRACT_FAIL'))
  // Throwable, not Exception: an OOM while unpacking must be recorded.
  assert.match(core, /catch \(Throwable e\)[\s\S]*PREPARE_EXTRACT_FAIL/)
})

test('proxy records attach and prepare as separate stages', () => {
  const proxy = read(vmDir + 'VMProxyActivity.java')
  const order = [
    'PROXY_SUBSTITUTION_REQUESTED',
    'PROXY_ATTACH_START',
    'PROXY_ATTACH_DONE',
    'PROXY_PREPARE_START',
    'PROXY_PREPARE_DONE'
  ]
  let cursor = -1
  for (const marker of order) {
    const at = proxy.indexOf(marker)
    assert.ok(at > cursor, `missing or out of order: ${marker}`)
    cursor = at
  }
})

test('instrumentation marks class load and onCreate start', () => {
  const instrumentation = read(vmDir + 'HookInstrumentation.java')
  assert.ok(instrumentation.includes('SUBSTITUTE_CLASS_LOAD_START'))
  assert.ok(instrumentation.includes('SUBSTITUTE_CLASS_LOADED'))
  const start = instrumentation.indexOf('SUBSTITUTE_CLASS_LOAD_START')
  const loaded = instrumentation.indexOf('SUBSTITUTE_CLASS_LOADED')
  assert.ok(loaded > start, 'LOADED must follow LOAD_START')
  assert.ok(instrumentation.includes('GAME_ONCREATE_START'))
  assert.ok(instrumentation.includes('GAME_ONCREATE_OK'))
})

test('game host flushes a marker before guest static initializers', () => {
  const host = read(vmDir + 'VMGameHost.java')
  assert.ok(host.includes('HOST_APPLICATION_BUILD_START'))
  assert.ok(host.includes('HOST_APPLICATION_BUILD_DONE'))
  const start = host.indexOf('HOST_APPLICATION_BUILD_START')
  const build = host.indexOf('Application application = buildApplication')
  assert.ok(start > 0 && build > start, 'start marker must precede buildApplication')
})
