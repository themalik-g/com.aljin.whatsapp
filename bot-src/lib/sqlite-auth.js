// ─────────────────────────────────────────────
//  Al-Jin · lib/sqlite-auth.js
//  Converts a downloaded Session ID "login snapshot" (one JSON blob holding
//  { creds, keys: { [type]: { [id]: value } } } — or, for an older/creds-only
//  snapshot, just the bare creds object) into the on-disk file layout that
//  Baileys' useMultiFileAuthState() reads: creds.json + one "<type>-<id>.json"
//  file per signal key. The snapshot's nested values are already plain JSON
//  (parsed with JSON.parse, no reviver) in exactly the shape BufferJSON
//  produces, so they can be re-stringified as-is — no re-encoding needed.
// ─────────────────────────────────────────────
import fs from 'node:fs';
import path from 'node:path';

/** Same filename-sanitizing rule useMultiFileAuthState uses for ids. */
function fixFileName(id) {
  return String(id).replace(/\//g, '__').replace(/\\/g, '__').replace(/:/g, '-');
}

/**
 * Writes `snapshot` into `dir` as a Baileys multi-file auth folder.
 * Returns the number of signal keys written (creds.json itself doesn't count).
 */
export function importSnapshot(dir, snapshot) {
  fs.mkdirSync(dir, { recursive: true });

  const creds = snapshot?.creds || snapshot;
  fs.writeFileSync(path.join(dir, 'creds.json'), JSON.stringify(creds, null, 2));

  let n = 0;
  const keys = snapshot?.keys;
  if (keys && typeof keys === 'object') {
    for (const type of Object.keys(keys)) {
      const bucket = keys[type];
      if (!bucket || typeof bucket !== 'object') continue;
      for (const id of Object.keys(bucket)) {
        const value = bucket[id];
        if (value === null || value === undefined) continue;
        const file = `${fixFileName(type)}-${fixFileName(id)}.json`;
        fs.writeFileSync(path.join(dir, file), JSON.stringify(value));
        n++;
      }
    }
  }
  return n;
}
