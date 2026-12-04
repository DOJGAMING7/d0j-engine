import React, { useEffect, useState } from 'react'
import Logo from '../components/Logo.jsx'
import { BUILD_LABEL, TARGET_BUILD } from '../lib/config.js'
import native from '../lib/native.js'
import { isValidBrainUrl, pingBrain } from '../lib/brain.js'

// Settings is intentionally tiny: VM logs, client logs, and the optional
// cheat-response URL. No session controls, no hosting controls, no app-usage
// toggles. Everything a failure needs is in these two log blocks.

function copyText(text) {
  const value = String(text || '')
  if (navigator.clipboard?.writeText) return navigator.clipboard.writeText(value)
  return new Promise((resolve, reject) => {
    try {
      const area = document.createElement('textarea')
      area.value = value
      area.style.position = 'fixed'
      area.style.opacity = '0'
      document.body.appendChild(area)
      area.select()
      const ok = document.execCommand('copy')
      document.body.removeChild(area)
      ok ? resolve() : reject(new Error('COPY_REJECTED'))
    } catch (e) {
      reject(e)
    }
  })
}

function formatStage(stage) {
  const raw = String(stage || '').trim()
  if (!raw) return 'No host stages recorded yet.'
  return raw.split('|').map(line => line.trim()).filter(Boolean).join('\n')
}

export default function Settings({
  settings = {},
  saveSettings = () => {},
  onBack = () => {},
  sessionStatus,
  scriptLog = [],
  onClearLog
}) {
  const [hosting, setHosting] = useState(null)
  const [crashLog, setCrashLog] = useState('')
  const [vmCopied, setVmCopied] = useState(false)
  const [crashCopied, setCrashCopied] = useState(false)
  const [clientCopied, setClientCopied] = useState(false)
  const [allCopied, setAllCopied] = useState(false)
  const [brainUrl, setBrainUrl] = useState(settings.brainUrl || '')
  const [brainSecret, setBrainSecret] = useState(settings.brainSecret || '')
  const [brainTimeout, setBrainTimeout] = useState(String(settings.brainTimeoutMs || 8000))
  const [brainEnabled, setBrainEnabled] = useState(settings.brainEnabled === true)
  const [brainBusy, setBrainBusy] = useState(false)
  const [brainMsg, setBrainMsg] = useState('idle')

  const refreshLogs = async () => {
    const [stage, crash] = await Promise.all([
      native.vmHostingStage().catch(() => null),
      native.getLastCrash().catch(() => null)
    ])
    setHosting(stage || null)
    setCrashLog(crash?.text || '')
  }

  useEffect(() => {
    refreshLogs()
  }, [])

  const flash = (setter) => {
    setter(true)
    setTimeout(() => setter(false), 1600)
  }

  const copyVm = async () => {
    const text = formatStage(hosting?.stage)
    try {
      await copyText(text)
      flash(setVmCopied)
    } catch (e) {
      setBrainMsg(`Copy failed: ${e?.message || e}`)
    }
  }

  const copyCrash = async () => {
    try {
      await copyText(crashLog || 'No client crash recorded.')
      flash(setCrashCopied)
    } catch (e) {
      setBrainMsg(`Copy failed: ${e?.message || e}`)
    }
  }

  const copyClient = async () => {
    const body = [
      'D0J client log',
      `build=${BUILD_LABEL} target=${TARGET_BUILD}`,
      `at=${new Date().toISOString()}`,
      '',
      '--- last crash ---',
      crashLog || 'none',
      '',
      '--- in-app log ---',
      scriptLog.length ? scriptLog.map(l => `[${new Date(l.at).toLocaleTimeString()}] ${l.msg}`).join('\n') : 'none'
    ].join('\n')
    try {
      await copyText(body)
      flash(setClientCopied)
    } catch (e) {
      setBrainMsg(`Copy failed: ${e?.message || e}`)
    }
  }

  const copyAll = async () => {
    const body = [
      `D0J logs · ${BUILD_LABEL} · 8BP ${TARGET_BUILD}`,
      `at=${new Date().toISOString()}`,
      '',
      '--- VM HOST STAGES ---',
      formatStage(hosting?.stage),
      `hosting.reason=${hosting?.reason || 'none'}`,
      `hosting.error=${hosting?.error || 'none'}`,
      `hosting.disabled=${hosting?.disabled === true}`,
      '',
      '--- CLIENT CRASH ---',
      crashLog || 'none',
      '',
      '--- IN-APP LOG ---',
      scriptLog.length ? scriptLog.map(l => `[${new Date(l.at).toLocaleTimeString()}] ${l.msg}`).join('\n') : 'none'
    ].join('\n')
    try {
      await copyText(body)
      flash(setAllCopied)
    } catch (e) {
      setBrainMsg(`Copy failed: ${e?.message || e}`)
    }
  }

  const saveBrain = () => {
    const timeout = Math.max(1000, Math.min(30000, Number(brainTimeout) || 8000))
    saveSettings({
      brainUrl: brainUrl.trim(),
      brainSecret,
      brainTimeoutMs: timeout,
      brainEnabled
    })
    setBrainTimeout(String(timeout))
    setBrainMsg(isValidBrainUrl(brainUrl) || !brainUrl.trim() ? 'saved' : 'saved · URL is not a valid https endpoint')
  }

  const testBrain = async () => {
    setBrainBusy(true)
    setBrainMsg('testing…')
    const res = await pingBrain({ brainUrl, brainSecret, brainTimeoutMs: Number(brainTimeout) || 8000 })
    setBrainBusy(false)
    if (res.ok) setBrainMsg(`ok · HTTP ${res.status}`)
    else if (res.skipped) setBrainMsg('disabled')
    else setBrainMsg(`${res.reason || 'failed'}${res.status ? ` · HTTP ${res.status}` : ''}`)
  }

  const stageText = formatStage(hosting?.stage)

  return (
    <main className="app-shell settings bw-home">
      <header className="topbar">
        <Logo compact />
        <button className="text-btn" onClick={onBack}>← Home</button>
      </header>

      <div className="settings-body">
        <section className="panel">
          <h2>VM LOGS</h2>
          <p>Host / game stage log from the in-process 8BP host. Tap copy and send the whole block if a launch stops.</p>
          <div className="btn-row">
            <button className="btn ghost" onClick={refreshLogs}>Refresh</button>
            <button className="btn ghost" onClick={copyVm}>{vmCopied ? 'COPIED ✓' : 'COPY VM LOG'}</button>
          </div>
          <div className="meta-line">
            disabled: {hosting?.disabled === true ? `yes · ${hosting?.reason || 'unknown'}` : 'no'}
            {hosting?.reason ? ` · reason: ${hosting.reason}` : ''}
          </div>
          <div className="log-box">
            {stageText.split('\n').filter(Boolean).map((line, i) => <div key={i}>{line}</div>)}
            {stageText === 'No host stages recorded yet.' ? <div className="muted">No host stages yet.</div> : null}
          </div>
          {hosting?.error ? <textarea className="probe-export" readOnly value={hosting.error} /> : null}
        </section>

        <section className="panel">
          <h2>CLIENT LOGS</h2>
          <p>In-app log and the stack trace saved from the last unexpected exit. Nothing is uploaded automatically.</p>
          <div className="btn-row">
            <button className="btn ghost" onClick={copyCrash}>{crashCopied ? 'COPIED ✓' : 'COPY CRASH'}</button>
            <button className="btn ghost" disabled={!crashLog} onClick={async () => {
              await native.clearLastCrash().catch(() => {})
              setCrashLog('')
              setCrashCopied(false)
            }}>Clear crash</button>
            <button className="btn ghost" onClick={copyClient}>{clientCopied ? 'COPIED ✓' : 'COPY CLIENT LOG'}</button>
          </div>
          <div className="log-box">
            {scriptLog.length
              ? scriptLog.slice(-40).map((l, i) => <div key={i}>[{new Date(l.at).toLocaleTimeString()}] {l.msg}</div>)
              : <div className="muted">No in-app log yet.</div>}
          </div>
          {onClearLog ? <button className="text-btn" onClick={onClearLog}>Clear in-app log</button> : null}
          <div className="meta-line">last crash: {crashLog ? 'saved' : 'none'}</div>
          <textarea className="probe-export" readOnly value={crashLog || 'No crash recorded.'} />
        </section>

        <section className="panel">
          <h2>CHEAT RESPONSE URL</h2>
          <p>Optional. The client posts a state snapshot here and reads the reply. No endpoint is baked into the app; leave the URL blank to keep it off.</p>
          <label className="field-label">Endpoint (https)</label>
          <div className="input-row">
            <input value={brainUrl} placeholder="https://your-endpoint.example/advice" onChange={e => setBrainUrl(e.target.value)} />
          </div>
          <label className="field-label">HMAC secret (optional)</label>
          <div className="input-row">
            <input type="password" value={brainSecret} placeholder="shared secret for x-d0j-signature" onChange={e => setBrainSecret(e.target.value)} />
          </div>
          <label className="field-label">Timeout (ms)</label>
          <div className="input-row">
            <input value={brainTimeout} inputMode="numeric" onChange={e => setBrainTimeout(e.target.value)} />
          </div>
          <div className="btn-row">
            <button className="btn primary" onClick={saveBrain}>Save</button>
            <button className="btn ghost" disabled={brainBusy} onClick={testBrain}>{brainBusy ? 'Testing…' : 'Test'}</button>
            <label className="meta-line" style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
              <input type="checkbox" checked={brainEnabled} onChange={e => setBrainEnabled(e.target.checked)} />
              enabled
            </label>
          </div>
          <div className="meta-line">status: {brainMsg}</div>
        </section>

        <section className="panel">
          <h2>COPY ALL</h2>
          <p>VM stages, client crash and in-app log in one block. This is the block to send back after a failed launch.</p>
          <div className="btn-row">
            <button className="btn primary wide" onClick={copyAll}>{allCopied ? 'COPIED ✓' : 'COPY ALL LOGS'}</button>
          </div>
          <div className="meta-line">{BUILD_LABEL} · target {TARGET_BUILD} · session {sessionStatus?.state || 'idle'}</div>
        </section>
      </div>
    </main>
  )
}
