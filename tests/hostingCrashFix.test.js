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
  const build = host.indexOf('buildApplication(host')
  assert.ok(start > 0 && build > start, 'start marker must precede buildApplication')
})

test('packer identity is adopted before any guest class is initialized', () => {
  const host = read(vmDir + 'VMGameHost.java')
  // The packer reflects ActivityThread.mBoundApplication.info.mApplicationInfo
  // instead of using the Context we hand it.
  assert.ok(host.includes('installProcessIdentity'))
  assert.ok(host.includes('mBoundApplication'))
  assert.ok(host.includes('mApplicationInfo'))
  assert.ok(host.includes('mResDir'))
  const identity = host.indexOf('installProcessIdentity(host, info, stages)')
  const build = host.indexOf('buildApplication(host')
  assert.ok(identity > 0 && build > identity, 'identity must be installed first')

  const context = host.slice(host.indexOf('private static final class GameContext'))
  assert.match(context, /getPackageName\(\)[\s\S]*gamePackageName/)
  assert.match(context, /getPackageCodePath\(\)[\s\S]*info\.sourceDir/)
  assert.match(context, /getPackageResourcePath\(\)[\s\S]*info\.(publicSourceDir|sourceDir)/)
})

test('application build leaves a marker at every native-risk step', () => {
  const host = read(vmDir + 'VMGameHost.java')
  const order = [
    'APPLICATION_CLASS_LOAD_START',
    'APPLICATION_CLASS_LOADED',
    'APPLICATION_CONSTRUCTOR_START',
    'APPLICATION_CONSTRUCTOR_DONE',
    'APPLICATION_ATTACH_START',
    'APPLICATION_ATTACHED',
    'APPLICATION_ONCREATE_START',
    'APPLICATION_ONCREATE_OK'
  ]
  let cursor = -1
  for (const marker of order) {
    const at = host.indexOf(marker)
    assert.ok(at > cursor, `missing or out of order: ${marker}`)
    cursor = at
  }
})

test('a packer abort cannot restart the same process forever', () => {
  const core = read(vmDir + 'VMCore.java')
  assert.ok(core.includes('isPackerAbort'))
  assert.ok(core.includes('PACKER_ABORT_AT_APPLICATION_BUILD'))
  assert.ok(core.includes('PREPARE_SKIPPED_PACKER_ABORT'))
  const check = core.indexOf('isPackerAbort(previousStage)')
  const start = core.indexOf('PREPARE_START', check)
  assert.ok(check > 0 && start > check, 'abort check must run before a new prepare attempt')
})
