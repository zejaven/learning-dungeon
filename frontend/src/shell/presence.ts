/**
 * Tells the backend what this tab is doing, for the owner's voice assistant
 * (Jarvis; backend `presence/StudyPresence`): which screen is open, whether the
 * tab is in front, and whether the voice input is recording. Jarvis hears the
 * room; words spoken to this app's voice input are not for it.
 *
 * Reports on every change and every HEARTBEAT_MS. Best-effort: offline, a
 * failed report is simply dropped (the backend forgets a silent tab), and it
 * never enters the offline write queue.
 */

const HEARTBEAT_MS = 2_000;

const id = Math.random().toString(36).slice(2) + Date.now().toString(36);
let recorders = 0;
let started = false;

function state(closed = false) {
  return JSON.stringify({
    id,
    view: window.location.hash || '#/',
    visible: document.visibilityState === 'visible',
    recording: recorders > 0,
    closed,
  });
}

/** A report still on its way; aborted by the next one. */
let inFlight: AbortController | null = null;

function send() {
  // An unreachable host (the phone with the PC asleep) swallows requests rather than
  // refusing them: without this a heartbeat would pile up a stalled request every 2 s.
  // Only the newest state matters, so the next report replaces the one still pending.
  inFlight?.abort();
  const ctl = new AbortController();
  inFlight = ctl;
  const timeout = window.setTimeout(() => ctl.abort(), HEARTBEAT_MS);
  void fetch('/api/presence', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: state(),
    signal: ctl.signal,
  })
    .catch(() => {})
    .finally(() => {
      window.clearTimeout(timeout);
      if (inFlight === ctl) inFlight = null;
    });
}

/** Starts reporting this tab. Idempotent. */
export function startPresence(): void {
  if (started) return;
  started = true;
  send();
  window.setInterval(send, HEARTBEAT_MS);
  document.addEventListener('visibilitychange', send);
  window.addEventListener('hashchange', send);
  // The page is going away: say so, rather than linger for the backend's timeout.
  window.addEventListener('pagehide', () => {
    navigator.sendBeacon?.('/api/presence', new Blob([state(true)], { type: 'application/json' }));
  });
  // Back from the bfcache: alive again.
  window.addEventListener('pageshow', (e) => {
    if (e.persisted) send();
  });
}

/** The voice input started (`true`) or stopped (`false`) recording the microphone. */
export function reportRecording(on: boolean): void {
  recorders = Math.max(0, recorders + (on ? 1 : -1));
  if (started) send();
}
