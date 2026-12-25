import test from 'node:test';
import assert from 'node:assert/strict';
import os from 'node:os';
import path from 'node:path';
import fs from 'node:fs';
import http from 'node:http';

const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'aljin-bridge-test-'));
process.env.WRAITH_DATA_DIR = tmpDir;
process.env.ALJIN_BRIDGE_PORT = '19876';
process.env.ALJIN_BRIDGE_TOKEN = 'test-secret-token';

const {
  startAppBridge,
  normalizeWaMessage,
  readBotSettings,
} = await import('./core/app-bridge.js');

test('normalizeWaMessage handles text, quoted reply, and view-once image', () => {
  const txtMsg = normalizeWaMessage({
    key: { id: 'M1', remoteJid: '923001234567@s.whatsapp.net', fromMe: false },
    pushName: 'Ali',
    messageTimestamp: 1700000000,
    message: {
      extendedTextMessage: {
        text: 'Hello Al-Jin',
        contextInfo: { stanzaId: 'Q0', quotedMessage: { conversation: 'Hi' } },
      },
    },
  });
  assert.equal(txtMsg.id, 'M1');
  assert.equal(txtMsg.text, 'Hello Al-Jin');
  assert.equal(txtMsg.quotedText, 'Hi');
  assert.equal(txtMsg.viewOnce, false);

  const voMsg = normalizeWaMessage({
    key: { id: 'M2', remoteJid: '923001234567@s.whatsapp.net', fromMe: false },
    pushName: 'Ali',
    messageTimestamp: 1700000010,
    message: {
      viewOnceMessageV2: {
        message: { imageMessage: { mimetype: 'image/jpeg', caption: 'secret' } },
      },
    },
  });
  assert.equal(voMsg.mediaType, 'image');
  assert.equal(voMsg.viewOnce, true);
  assert.equal(voMsg.text, 'secret');
});

test('app-bridge HTTP enforces token and updates bot settings', async () => {
  startAppBridge({
    sessionId: 'main',
    authDir: () => tmpDir,
    getSock: () => null,
  });

  const unauth = await fetch('http://127.0.0.1:19876/api/status');
  assert.equal(unauth.status, 401);

  const statusRes = await fetch('http://127.0.0.1:19876/api/status', {
    headers: { 'X-AlJin-Token': 'test-secret-token' },
  });
  assert.equal(statusRes.status, 200);
  const statusJson = await statusRes.json();
  assert.equal(statusJson.settings.ghost.on, true);
  assert.equal(statusJson.settings.android.autoJoinCommunity, false);

  const postRes = await fetch('http://127.0.0.1:19876/api/settings', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'X-AlJin-Token': 'test-secret-token',
    },
    body: JSON.stringify({ lurk: { on: true }, prefix: '!' }),
  });
  assert.equal(postRes.status, 200);
  const updated = readBotSettings();
  assert.equal(updated.lurk.on, true);
  assert.equal(updated.prefix, '!');
});

test('lib/img.js delegates to Android image bridge when sharp is absent', async () => {
  const srv = http.createServer(async (req, res) => {
    const chunks = [];
    for await (const c of req) chunks.push(c);
    const body = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    assert.equal(body.op, 'toSticker');
    const fakeWebp = Buffer.concat([Buffer.from('RIFF\x20\x00\x00\x00WEBPVP8 '), Buffer.alloc(32)]);
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ dataBase64: fakeWebp.toString('base64') }));
  });
  await new Promise((r) => srv.listen(0, '127.0.0.1', r));
  process.env.ALJIN_ANDROID_IMG_PORT = String(srv.address().port);

  const { toSticker } = await import('./lib/img.js');
  const out = await toSticker(Buffer.alloc(128, 1), { packName: 'Al-Jin', author: 'Test' });
  assert.ok(Buffer.isBuffer(out) && out.length > 20);
  srv.close();
  setTimeout(() => process.exit(0), 50);
});
