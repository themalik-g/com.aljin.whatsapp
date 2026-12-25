// ─────────────────────────────────────────────
// Al-Jin Android · core/app-bridge.js
// Localhost-only HTTP + WebSocket bridge connecting Baileys & Al-Jin Lite
// to the native Android Compose UI (chats, messages, pairing, bot toggles).
// Uses Node's built-in `http` + Baileys' transitive `ws` — zero new deps.
// ─────────────────────────────────────────────
import http from 'node:http';
import fs from 'node:fs';
import { WebSocketServer } from 'ws';
import { downloadContentFromMessage, jidNormalizedUser } from '@whiskeysockets/baileys';
import { inState, inStore, statePath } from './paths.js';
import { readJson, writeJsonAtomic } from './state-io.js';
import { getPrefix, setPrefix } from './settings.js';
import { CONFIG } from '../config.js';
import { restoreSession } from '../lib/session-id.js';

const PORT = Number(process.env.ALJIN_BRIDGE_PORT || 18765);
const TOKEN = process.env.ALJIN_BRIDGE_TOKEN || '';

const clients = new Set();
let server = null;
let wss = null;
let ctx = {
  sessionId: 'main',
  getSock: () => null,
  requestPair: async () => {},
  restartSession: async () => {},
  logoutSession: async () => {},
  dispatchLocal: async () => {},
  authDir: () => '',
};

const state = {
  connection: 'idle', // idle | connecting | open | close | logged_out
  lastDisconnectCode: 0,
  jid: null,
  number: null,
  name: null,
  pairingCode: null,
  pairingNumber: null,
  qr: null,
  startedAt: Date.now(),
};

// Lightweight in-memory chat index (also streamed to Android Room DB)
const chatCache = new Map();

export function readAndroidPrefs() {
  return {
    autoJoinCommunity: false,
    syncFullHistory: false,
    androidUa: true,
    ...readJson(inState('android-prefs.json'), {}),
  };
}

export function writeAndroidPrefs(patch) {
  statePath();
  const next = { ...readAndroidPrefs(), ...patch };
  writeJsonAtomic(inState('android-prefs.json'), next);
  return next;
}

export function readBotSettings() {
  const ghost = { on: true, edit: true, relay: true, statusRelay: true, labels: false, ...readJson(inState('ghost.json'), {}) };
  const peek = { auto: false, dest: 'owner', watchQuoted: true, ...readJson(inState('peek.json'), {}) };
  const lurk = { on: false, react: false, emoji: '❤️', download: true, ...readJson(inState('lurk.json'), {}) };
  const presence = { alwaysOnline: false, autoTyping: false, autoRecording: false, readReceipts: false, ...readJson(inState('presence.json'), {}) };
  const android = readAndroidPrefs();
  return {
    prefix: getPrefix(),
    ghost: { on: !!ghost.on, edit: !!ghost.edit, relay: !!ghost.relay, statusRelay: !!ghost.statusRelay },
    peek: { auto: !!peek.auto, dest: peek.dest || 'owner', watchQuoted: peek.watchQuoted !== false },
    lurk: { on: !!lurk.on, react: !!lurk.react, emoji: lurk.emoji || '❤️', download: lurk.download !== false },
    presence: {
      alwaysOnline: !!presence.alwaysOnline,
      autoTyping: !!presence.autoTyping,
      autoRecording: !!presence.autoRecording,
      readReceipts: !!presence.readReceipts,
    },
    android,
  };
}

function applyBotSettings(patch) {
  statePath();
  if (typeof patch?.prefix === 'string' && patch.prefix.trim()) {
    setPrefix(patch.prefix.trim().slice(0, 3));
  }
  if (patch?.ghost && typeof patch.ghost === 'object') {
    const cur = { on: true, edit: true, relay: true, statusRelay: true, labels: false, dest: null, mode: 'all', chats: {}, ...readJson(inState('ghost.json'), {}) };
    writeJsonAtomic(inState('ghost.json'), { ...cur, ...patch.ghost });
  }
  if (patch?.peek && typeof patch.peek === 'object') {
    const cur = { auto: false, dest: 'owner', watchQuoted: true, debug: false, ...readJson(inState('peek.json'), {}) };
    writeJsonAtomic(inState('peek.json'), { ...cur, ...patch.peek });
  }
  if (patch?.lurk && typeof patch.lurk === 'object') {
    const cur = { on: false, react: false, emoji: '❤️', download: true, ...readJson(inState('lurk.json'), {}) };
    writeJsonAtomic(inState('lurk.json'), { ...cur, ...patch.lurk });
  }
  if (patch?.presence && typeof patch.presence === 'object') {
    const cur = { alwaysOnline: false, autoTyping: false, autoRecording: false, readReceipts: false, ...readJson(inState('presence.json'), {}) };
    writeJsonAtomic(inState('presence.json'), { ...cur, ...patch.presence });
  }
  if (patch?.android && typeof patch.android === 'object') {
    writeAndroidPrefs(patch.android);
  }
  const updated = readBotSettings();
  emitBridgeEvent('settings_updated', updated);
  return updated;
}

export function emitBridgeEvent(type, data) {
  const payload = JSON.stringify({ type, ts: Date.now(), data });
  for (const ws of clients) {
    if (ws.readyState === 1) {
      try { ws.send(payload); } catch {}
    }
  }
}

export function updateBridgeConnection(patch) {
  Object.assign(state, patch);
  emitBridgeEvent('connection', { ...state });
}

export function rememberChatMeta(chat) {
  if (!chat?.id) return;
  const id = jidNormalizedUser(chat.id);
  const prev = chatCache.get(id) || { id, isGroup: id.endsWith('@g.us') };
  const merged = {
    ...prev,
    id,
    name: chat.name || chat.subject || chat.notify || prev.name || id.split('@')[0],
    unreadCount: typeof chat.unreadCount === 'number' ? chat.unreadCount : (prev.unreadCount || 0),
    conversationTimestamp: Number(chat.conversationTimestamp || chat.lastMsgTimestamp || prev.conversationTimestamp || 0),
    archived: chat.archived ?? prev.archived ?? false,
    pinned: Number(chat.pin || prev.pinned || 0),
  };
  chatCache.set(id, merged);
}

export function unwrapWaMessage(msg) {
  let cur = msg?.message || msg;
  let viewOnce = false;
  for (let i = 0; i < 6 && cur; i++) {
    if (cur.viewOnceMessage || cur.viewOnceMessageV2 || cur.viewOnceMessageV2Extension) {
      viewOnce = true;
    }
    const next =
      cur.ephemeralMessage?.message ||
      cur.viewOnceMessage?.message ||
      cur.viewOnceMessageV2?.message ||
      cur.viewOnceMessageV2Extension?.message ||
      cur.documentWithCaptionMessage?.message ||
      cur.editedMessage?.message;
    if (!next) break;
    cur = next;
  }
  return { content: cur || null, viewOnce };
}

export function normalizeWaMessage(m) {
  if (!m?.key?.id || !m?.key?.remoteJid) return null;
  const { content, viewOnce } = unwrapWaMessage(m);
  if (!content) return null;

  // Ignore pure protocol messages except edits/deletes handled separately
  if (content.protocolMessage && !content.protocolMessage.editedMessage) return null;

  let mediaType = null;
  let mimetype = null;
  let caption = '';
  let fileName = null;
  let text = '';
  let mediaNode = null;

  if (typeof content.conversation === 'string') {
    text = content.conversation;
  } else if (content.extendedTextMessage?.text) {
    text = content.extendedTextMessage.text;
  } else if (content.imageMessage) {
    mediaType = 'image';
    mediaNode = content.imageMessage;
    mimetype = mediaNode.mimetype || 'image/jpeg';
    caption = mediaNode.caption || '';
    text = caption;
  } else if (content.videoMessage) {
    mediaType = 'video';
    mediaNode = content.videoMessage;
    mimetype = mediaNode.mimetype || 'video/mp4';
    caption = mediaNode.caption || '';
    text = caption;
  } else if (content.audioMessage) {
    mediaType = 'audio';
    mediaNode = content.audioMessage;
    mimetype = mediaNode.mimetype || 'audio/ogg';
  } else if (content.stickerMessage) {
    mediaType = 'sticker';
    mediaNode = content.stickerMessage;
    mimetype = mediaNode.mimetype || 'image/webp';
  } else if (content.documentMessage) {
    mediaType = 'document';
    mediaNode = content.documentMessage;
    mimetype = mediaNode.mimetype || 'application/octet-stream';
    fileName = mediaNode.fileName || 'Document';
    caption = mediaNode.caption || '';
    text = caption || fileName;
  } else if (content.reactionMessage) {
    return {
      isReaction: true,
      targetId: content.reactionMessage.key?.id,
      chatJid: jidNormalizedUser(m.key.remoteJid),
      senderJid: m.key.participant || m.key.remoteJid,
      emoji: content.reactionMessage.text || '',
    };
  } else if (content.pollCreationMessage || content.pollCreationMessageV3) {
    const p = content.pollCreationMessage || content.pollCreationMessageV3;
    text = `📊 Poll: ${p.name || 'Poll'}`;
  } else {
    return null;
  }

  const ctxInfo =
    content.extendedTextMessage?.contextInfo ||
    mediaNode?.contextInfo ||
    null;

  let quotedText = null;
  if (ctxInfo?.quotedMessage) {
    const q = unwrapWaMessage(ctxInfo.quotedMessage).content;
    quotedText = q?.conversation || q?.extendedTextMessage?.text || q?.imageMessage?.caption || q?.videoMessage?.caption || (q?.imageMessage ? '📷 Photo' : q?.videoMessage ? '🎥 Video' : q?.audioMessage ? '🎵 Audio' : q?.stickerMessage ? '✨ Sticker' : 'Message');
  }

  const tsSec = Number(m.messageTimestamp?.toString?.() ?? m.messageTimestamp ?? Math.floor(Date.now() / 1000));
  const chatJid = jidNormalizedUser(m.key.remoteJid);
  const isViewOnce = viewOnce || mediaNode?.viewOnce === true;

  // Update chat list preview
  if (chatJid !== 'status@broadcast') {
    const prev = chatCache.get(chatJid) || { id: chatJid, isGroup: chatJid.endsWith('@g.us'), name: m.key.fromMe ? chatJid.split('@')[0] : (m.pushName || chatJid.split('@')[0]), unreadCount: 0 };
    chatCache.set(chatJid, {
      ...prev,
      name: (!m.key.fromMe && !prev.isGroup && m.pushName) ? m.pushName : prev.name,
      lastMessagePreview: text || (mediaType ? `[${mediaType}]` : ''),
      conversationTimestamp: tsSec,
      unreadCount: m.key.fromMe ? prev.unreadCount : (prev.unreadCount || 0) + 1,
    });
  }

  return {
    id: m.key.id,
    chatJid,
    senderJid: jidNormalizedUser(m.key.participant || (m.key.fromMe ? (state.jid || '') : chatJid)),
    senderName: m.key.fromMe ? (state.name || 'You') : (m.pushName || (m.key.participant || chatJid).split('@')[0]),
    fromMe: m.key.fromMe === true,
    timestamp: tsSec * 1000,
    text,
    mediaType,
    mimetype,
    fileName,
    caption,
    quotedId: ctxInfo?.stanzaId || null,
    quotedText,
    viewOnce: isViewOnce,
    isStatus: chatJid === 'status@broadcast',
    rawMediaJson: mediaNode ? JSON.stringify({ kind: mediaType, node: mediaNode }) : null,
  };
}

function authorized(req) {
  if (!TOKEN) return true;
  const headerToken = req.headers['x-aljin-token'];
  if (headerToken === TOKEN) return true;
  try {
    const u = new URL(req.url || '/', 'http://127.0.0.1');
    return u.searchParams.get('token') === TOKEN;
  } catch {
    return false;
  }
}

async function readBody(req, maxBytes = 25 * 1024 * 1024) {
  const chunks = [];
  let total = 0;
  for await (const c of req) {
    total += c.length;
    if (total > maxBytes) throw new Error('Body too large');
    chunks.push(c);
  }
  const raw = Buffer.concat(chunks).toString('utf8');
  return raw ? JSON.parse(raw) : {};
}

function sendJson(res, code, obj) {
  const body = JSON.stringify(obj);
  res.writeHead(code, { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(body) });
  res.end(body);
}

export function startAppBridge(bridgeCtx) {
  ctx = { ...ctx, ...bridgeCtx };
  if (server) return;

  server = http.createServer(async (req, res) => {
    if (!authorized(req)) return sendJson(res, 401, { error: 'Unauthorized' });
    const u = new URL(req.url || '/', 'http://127.0.0.1');
    const pathName = u.pathname;

    try {
      if (req.method === 'GET' && pathName === '/health') {
        return sendJson(res, 200, { ok: true, connection: state.connection });
      }

      if (req.method === 'GET' && pathName === '/api/status') {
        const memRssMb = Math.round(process.memoryUsage().rss / (1024 * 1024));
        return sendJson(res, 200, {
          ...state,
          uptimeSec: Math.floor((Date.now() - state.startedAt) / 1000),
          memRssMb,
          owner: CONFIG.owner || null,
          settings: readBotSettings(),
        });
      }

      if (req.method === 'GET' && pathName === '/api/chats') {
        const chats = Array.from(chatCache.values()).sort((a, b) => (b.conversationTimestamp || 0) - (a.conversationTimestamp || 0));
        return sendJson(res, 200, { chats });
      }

      if (req.method === 'GET' && pathName === '/api/settings') {
        return sendJson(res, 200, readBotSettings());
      }

      if (req.method === 'POST' && pathName === '/api/settings') {
        const body = await readBody(req);
        return sendJson(res, 200, applyBotSettings(body));
      }

      if (req.method === 'POST' && pathName === '/api/pair') {
        const body = await readBody(req);
        const digits = String(body?.phoneNumber || '').replace(/\D/g, '');
        if (digits.length < 8 || digits.length > 15) return sendJson(res, 400, { error: 'Invalid phone number' });
        state.pairingNumber = digits;
        const code = await ctx.requestPair(digits);
        return sendJson(res, 200, { ok: true, code: code || state.pairingCode, number: digits });
      }

      if (req.method === 'POST' && pathName === '/api/session-id') {
        const body = await readBody(req);
        const sid = String(body?.sessionId || '').trim();
        if (!sid) return sendJson(res, 400, { error: 'Missing sessionId' });
        process.env.SESSION_ID = sid;
        if (body?.sessionApi) process.env.SESSION_API = String(body.sessionApi).trim();
        const restored = await restoreSession(ctx.authDir(), () => {});
        await ctx.restartSession();
        return sendJson(res, 200, { ok: true, restored: !!restored });
      }

      if (req.method === 'POST' && pathName === '/api/restart') {
        await ctx.restartSession();
        return sendJson(res, 200, { ok: true });
      }

      if (req.method === 'POST' && pathName === '/api/logout') {
        await ctx.logoutSession();
        return sendJson(res, 200, { ok: true });
      }

      if (req.method === 'POST' && pathName === '/api/send') {
        const sock = ctx.getSock();
        if (!sock || state.connection !== 'open') return sendJson(res, 503, { error: 'WhatsApp not connected' });
        const body = await readBody(req);
        const jid = body?.jid;
        if (!jid) return sendJson(res, 400, { error: 'Missing jid' });

        let content;
        if (body.mediaBase64 && body.mediaType) {
          const buf = Buffer.from(body.mediaBase64, 'base64');
          const caption = body.caption || body.text || undefined;
          if (body.mediaType === 'image') content = { image: buf, caption, viewOnce: !!body.viewOnce };
          else if (body.mediaType === 'video') content = { video: buf, caption, viewOnce: !!body.viewOnce };
          else if (body.mediaType === 'audio') content = { audio: buf, mimetype: body.mimetype || 'audio/mp4', ptt: !!body.ptt };
          else if (body.mediaType === 'sticker') content = { sticker: buf };
          else content = { document: buf, mimetype: body.mimetype || 'application/octet-stream', fileName: body.fileName || 'file', caption };
        } else {
          content = { text: String(body?.text || '') };
        }

        const opts = { channelCtx: false };
        if (body.quotedId) {
          opts.quoted = {
            key: { remoteJid: jid, id: body.quotedId, fromMe: !!body.quotedFromMe, participant: body.quotedParticipant || undefined },
            message: { conversation: body.quotedText || '' },
          };
        }

        const sent = await sock.sendMessage(jid, content, opts);
        const normalized = normalizeWaMessage(sent);

        // If the user sent a bot command (e.g. .ping, .ghost) from the local UI, also execute it locally
        const txt = typeof content.text === 'string' ? content.text.trim() : '';
        if (txt && txt.startsWith(getPrefix())) {
          Promise.resolve(ctx.dispatchLocal(sock, sent)).catch(() => {});
        }
        return sendJson(res, 200, { ok: true, id: sent?.key?.id, message: normalized });
      }

      if (req.method === 'POST' && pathName === '/api/react') {
        const sock = ctx.getSock();
        if (!sock || state.connection !== 'open') return sendJson(res, 503, { error: 'Not connected' });
        const body = await readBody(req);
        if (!body?.jid || !body?.messageId) return sendJson(res, 400, { error: 'Missing jid or messageId' });
        await sock.sendMessage(body.jid, {
          react: { text: body.emoji || '', key: { remoteJid: body.jid, id: body.messageId, fromMe: !!body.fromMe, participant: body.participant || undefined } },
        }, { channelCtx: false });
        return sendJson(res, 200, { ok: true });
      }

      if (req.method === 'POST' && pathName === '/api/read') {
        const sock = ctx.getSock();
        if (!sock || state.connection !== 'open') return sendJson(res, 503, { error: 'Not connected' });
        const body = await readBody(req);
        if (Array.isArray(body?.keys) && body.keys.length > 0) {
          await sock.readMessages(body.keys);
        }
        if (body?.jid && chatCache.has(body.jid)) {
          chatCache.get(body.jid).unreadCount = 0;
        }
        return sendJson(res, 200, { ok: true });
      }

      if (req.method === 'POST' && pathName === '/api/download-media') {
        const body = await readBody(req);
        const parsed = typeof body.rawMediaJson === 'string' ? JSON.parse(body.rawMediaJson) : body.rawMediaJson;
        if (!parsed?.node || !parsed?.kind) return sendJson(res, 400, { error: 'Missing media descriptor' });
        const stream = await downloadContentFromMessage(parsed.node, parsed.kind);
        const chunks = [];
        let total = 0;
        for await (const chunk of stream) {
          total += chunk.length;
          if (total > 25 * 1024 * 1024) throw new Error('Media exceeds 25 MB UI preview cap');
          chunks.push(chunk);
        }
        const buf = Buffer.concat(chunks);
        return sendJson(res, 200, { ok: true, dataBase64: buf.toString('base64'), mimetype: parsed.node.mimetype || 'application/octet-stream' });
      }

      return sendJson(res, 404, { error: 'Not found' });
    } catch (err) {
      return sendJson(res, 500, { error: err?.message || String(err) });
    }
  });

  wss = new WebSocketServer({ noServer: true });
  server.on('upgrade', (req, socket, head) => {
    if (!authorized(req)) {
      socket.write('HTTP/1.1 401 Unauthorized\r\n\r\n');
      socket.destroy();
      return;
    }
    wss.handleUpgrade(req, socket, head, (ws) => {
      clients.add(ws);
      ws.send(JSON.stringify({ type: 'hello', ts: Date.now(), data: { ...state, settings: readBotSettings() } }));
      ws.on('close', () => clients.delete(ws));
      ws.on('error', () => clients.delete(ws));
    });
  });

  server.listen(PORT, '127.0.0.1', () => {
    console.log(`[app-bridge] listening on ws://127.0.0.1:${PORT}`);
  });
}
