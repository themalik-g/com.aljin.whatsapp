// ─────────────────────────────────────────────
//  Al-Jin · lib/session-id.js
//  Connect with a short Session ID (Aljin + 8-10 letters/digits, e.g. Aljink7x2mq4p9a) made by the
//  Al-Jin session site, instead of pairing again.
//
//  Two kinds of ID, both start with "Aljin":
//   • short (8-10 characters): the login lives in the session site's own SQLite file (needs SESSION_API).
//   • long  (25 characters):   the ID IS the address of an encrypted secret GitHub gist. This file reads it
//                              straight from GitHub, no token and no site needed (SESSION_API only as a fallback).
//  On start the login is downloaded ONCE and written to your local session file (instances/main/session/auth.db).
//
//  Settings (env / .env / panel variables / top of index.js):
//    SESSION_ID    Aljink7x2mq4p9a                   (empty = normal pairing)
//    SESSION_API   https://your-session-site.example (the address of the Al-Jin session site)
//    SESSION_SYNC  off   → never upload refreshed login data back to the site
//                  on    → (long IDs only) also upload it, when SESSION_API is set. Long IDs do not upload by default.
// ─────────────────────────────────────────────
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { importSnapshot } from './sqlite-auth.js';
import { ANY_ID_RE, isGistId, idToGist, decryptSnapshot } from './gist-id.js';

export const ID_RE = ANY_ID_RE;
const LEGACY_RE = /^JIN_/;
const DEFAULT_API = '';              // optional: put your site address here to skip SESSION_API
const MARKER = '.session-id';        // remembers WHICH session id the local files came from
const SYNC_DELAY_MS = 10 * 60 * 1000;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const readSafe = (f) => { try { return fs.readFileSync(f, 'utf8').trim(); } catch { return ''; } };
const sha = (t) => crypto.createHash('sha256').update(t).digest('hex');

/** 'aLJINK7X2MQ4P9A' → 'Aljink7x2mq4p9a'; null when it is not a valid ID. */
export function normalizeId(s) {
  const t = String(s || '').trim();
  return ID_RE.test(t) ? 'Aljin' + t.slice(5).toLowerCase() : null;
}

// Loose (non-anchored) version of ID_RE for picking a Session ID out of a
// longer command string, e.g. ".addsession 923001234567 Aljink7x2mq4p9a".
// The 25-char long-ID branch is tried first so it isn't cut short by the
// 8-10 char branch matching only its first few characters.
const FIND_RE = /aljin(?:[a-z0-9]{25}|[a-z0-9]{8,10})\b/i;

/** Pulls a Session ID out of free text (a command's args), or null. */
export function findSessionId(text) {
  const m = String(text || '').match(FIND_RE);
  return m ? normalizeId(m[0]) : null;
}

/** 'Aljink7x2mq4p9a' → 'Aljink7x2…p9a' — safe to print/log. */
export function maskSessionId(id) {
  const s = String(id || '');
  return s.length <= 10 ? s : `${s.slice(0, 9)}…${s.slice(-3)}`;
}

/** The session-site address to use for a short ID (gist IDs don't need one). */
export function sessionApiBase() {
  return sessionConfig()?.api || DEFAULT_API || '';
}

/** WhatsApp number (digits only) out of a creds.json's `me.id`, or null. */
export function numberFromCreds(creds) {
  const id = String(creds?.me?.id || '');
  const digits = id.split('@')[0].split(':')[0].replace(/\D/g, '');
  return digits || null;
}

export function sessionConfig(env = process.env) {
  const raw = String(env.SESSION_ID || env.JIN_SESSION_ID || '').trim();
  if (!raw) return null;
  if (LEGACY_RE.test(raw)) return { id: raw, error: 'this is an old JIN_ Session ID — link again on the new Al-Jin session site to get an "Aljin…" ID' };
  const id = normalizeId(raw);
  if (!id) return { id: raw, error: 'SESSION_ID is not valid — it must be the whole Session ID, starting with Aljin (8 to 10 letters/digits after it, or 25 for a long ID) — check it was copied completely' };
  const api = String(env.SESSION_API || env.JIN_SESSION_API || DEFAULT_API).trim().replace(/\/+$/, '');
  if (isGistId(id)) return { id, api: /^https?:\/\//i.test(api) ? api : '', gist: idToGist(id) };   // site address optional
  if (!/^https?:\/\//i.test(api)) return { id, error: 'SESSION_API is missing — set it to the address of your Al-Jin session site' };
  return { id, api };
}

async function fetchGist(cfg) {
  let err = null;
  for (let i = 0; i < 3; i++) {
    try {
      const r = await fetch(`https://api.github.com/gists/${cfg.gist}`, { signal: AbortSignal.timeout(20000), headers: { accept: 'application/vnd.github+json', 'user-agent': 'aljin-bot' } });
      if (r.status === 404) return { err: new Error('Session ID not found on GitHub — check it was copied completely, or the gist was deleted') };
      if (r.status === 403 || r.status === 429) return { err: new Error('GitHub is limiting lookups from this address (60 per hour) — wait a while and start again') };
      if (!r.ok) { err = new Error(`GitHub answered HTTP ${r.status}`); }
      else {
        const j = await r.json();
        const f = Object.values(j?.files || {})[0];
        let content = f?.content;
        if (f && (f.truncated || typeof content !== 'string') && f.raw_url) content = await (await fetch(f.raw_url, { signal: AbortSignal.timeout(30000) })).text();
        if (typeof content !== 'string') return { err: new Error('the gist has no session file') };
        try { return { text: decryptSnapshot(content, cfg.id) }; } catch (e) { return { err: e }; }
      }
    } catch (e) { err = new Error(`could not reach GitHub (${e?.message || e})`); }
    if (i < 2) await sleep(1500 * (i + 1));
  }
  return { err };
}

async function fetchLogin(cfg) {
  if (cfg.gist) {
    const g = await fetchGist(cfg);
    if (g.text || !cfg.api) return g;
    // GitHub did not work and a site address is known → ask the site
  }
  let err = null;
  for (let i = 0; i < 3; i++) {
    try {
      const r = await fetch(`${cfg.api}/s/${cfg.id}`, { signal: AbortSignal.timeout(15000), headers: { accept: 'application/json' } });
      if (r.ok) return { text: await r.text() };
      if (r.status === 404) return { err: new Error('Session ID not found — check it was copied completely') };
      if (r.status === 429) return { err: new Error('too many tries from this address — wait a few minutes and start again') };
      err = new Error(`session site answered HTTP ${r.status}`);
    } catch (e) { err = new Error(`could not reach the session site (${e?.message || e})`); }
    if (i < 2) await sleep(1500 * (i + 1));
  }
  return { err };
}

/**
 * Fetches and validates the login saved under a Session ID, without writing
 * anything to disk. Used by `.addsession`/`.setsession`/`.kbstart` to pull a
 * *different* session's login (not this process's own SESSION_ID), so it
 * takes the id as an argument and optionally a session-site address override
 * (katabump.js reads one out of the fetched index.js before deploying).
 * Returns { ok:true, text, creds } or { error }.
 */
export async function downloadSessionCreds(rawId, apiOverride) {
  const id = normalizeId(rawId);
  if (!id) return { error: 'Not a valid Session ID — it must start with Aljin, copied in full' };

  const cfg = isGistId(id)
    ? { id, gist: idToGist(id), api: /^https?:\/\//i.test(apiOverride || '') ? apiOverride : '' }
    : { id, api: apiOverride || sessionApiBase() };

  if (!cfg.gist && !/^https?:\/\//i.test(cfg.api || '')) {
    return { error: 'SESSION_API is missing — set it to the address of your Al-Jin session site' };
  }

  const { text, err } = await fetchLogin(cfg);
  if (err) return { error: err.message };

  let j = null;
  try { j = JSON.parse(text); } catch { return { error: 'the stored login is not valid' }; }
  const creds = j?.creds || j;
  if (!creds?.noiseKey) return { error: 'the stored login is not valid' };

  return { ok: true, text, creds };
}

/**
 * Makes sure `dir` (…/instances/main/session) holds the login of SESSION_ID (as auth.db).
 * Never throws. Returns { skipped } | { ok, already } | { ok, restored } | { ok:false, error }.
 */
export async function restoreSession(dir, log = console.log) {
  const cfg = sessionConfig();
  if (!cfg) return { skipped: true };
  if (cfg.error) { log(`[session-id] ${cfg.error}`); return { ok: false, error: cfg.error }; }
  try {
    const creds = path.join(dir, 'creds.json');
    const have = fs.existsSync(creds);
    if (have && readSafe(path.join(dir, MARKER)) === cfg.id) return { ok: true, already: true };

    const { text, err } = await fetchLogin(cfg);
    if (err) { log(`[session-id] ${err.message}`); return { ok: false, error: err.message }; }
    let j = null; try { j = JSON.parse(text); } catch {}
    if (!(j?.creds || j)?.noiseKey) { const m = 'the stored login is not valid'; log(`[session-id] ${m}`); return { ok: false, error: m }; }

    if (have || fs.existsSync(path.join(dir, 'auth.db'))) {   // a different login is already here → keep it as a backup, never mix two logins
      try { fs.renameSync(dir, `${dir}.old-${Date.now()}`); } catch { fs.rmSync(dir, { recursive: true, force: true }); }
    }
    fs.mkdirSync(dir, { recursive: true });
    const n = importSnapshot(dir, j);
    fs.writeFileSync(path.join(dir, MARKER), cfg.id);
    log(`[session-id] login restored from your Session ID (${n} keys)`);
    return { ok: true, restored: true };
  } catch (e) {
    log(`[session-id] restore failed: ${e?.message || e}`);
    return { ok: false, error: e?.message || String(e) };
  }
}

/**
 * Wraps Baileys' saveCreds: refreshed login data is uploaded back to the site (at most once per
 * 10 minutes) so a host that wipes its disk on restart still comes back with fresh data.
 */
export function wrapSaveCreds(saveCreds, dir, log = () => {}) {
  const cfg = sessionConfig();
  if (!cfg || cfg.error || !cfg.api || /^(off|0|false|no)$/i.test(process.env.SESSION_SYNC || '')) return saveCreds;
  if (cfg.gist && !/^(on|1|true|yes)$/i.test(process.env.SESSION_SYNC || '')) return saveCreds;   // long IDs keep bots independent of the site
  let timer = null, last = null;
  const push = async () => {
    timer = null;
    try {
      if (readSafe(path.join(dir, MARKER)) !== cfg.id) return;
      const text = fs.readFileSync(path.join(dir, 'creds.json'), 'utf8');
      if (!JSON.parse(text)?.me?.id) return;
      const h = sha(text);
      if (h === last) return;
      const r = await fetch(`${cfg.api}/s/${cfg.id}`, {
        method: 'PUT', body: text, headers: { 'content-type': 'application/json' }, signal: AbortSignal.timeout(15000),
      });
      if (r.ok) last = h; else log(`[session-id] sync skipped (HTTP ${r.status})`);
    } catch {}
  };
  return async (...a) => {
    const out = await saveCreds(...a);
    if (!timer) { timer = setTimeout(push, SYNC_DELAY_MS); timer.unref?.(); }
    return out;
  };
}
