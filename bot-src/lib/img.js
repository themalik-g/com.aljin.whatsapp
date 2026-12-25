// ─────────────────────────────────────────────
// Al-Jin Android · lib/img.js
// Tries `sharp` if available; on Android delegates image/WebP operations to
// the native Android Bitmap bridge (ALJIN_ANDROID_IMG_PORT) with zero C++ bloat.
// ─────────────────────────────────────────────
import { withStickerExif } from './webp-exif.js';

let _sharp = null;
let _sharpChecked = false;

async function S() {
  if (_sharpChecked) return _sharp;
  _sharpChecked = true;
  try {
    const m = await import('sharp');
    _sharp = m.default;
    _sharp.cache(false);
    _sharp.concurrency(1);
  } catch {
    _sharp = null;
  }
  return _sharp;
}

const open = async (buf, opts = {}) => {
  const s = await S();
  if (!s) throw new Error('sharp unavailable');
  return s(buf, { failOn: 'none', limitInputPixels: 50_000_000, ...opts });
};

const need = (buf) => {
  if (!Buffer.isBuffer(buf) || buf.length < 64) throw new Error('input image is empty');
};

async function callAndroidBridge(op, buf, params = {}) {
  const port = process.env.ALJIN_ANDROID_IMG_PORT;
  if (!port) {
    throw new Error('Image processor unavailable (no sharp and no Android image bridge)');
  }
  const token = process.env.ALJIN_BRIDGE_TOKEN || '';
  const res = await fetch(`http://127.0.0.1:${port}/internal/img`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'X-AlJin-Token': token,
    },
    body: JSON.stringify({
      op,
      dataBase64: buf ? buf.toString('base64') : '',
      params,
    }),
  });
  if (!res.ok) {
    const errText = await res.text().catch(() => res.statusText);
    throw new Error(`Android image bridge failed (${res.status}): ${errText}`);
  }
  const json = await res.json();
  if (!json?.dataBase64) throw new Error(json?.error || 'Empty image bridge response');
  return Buffer.from(json.dataBase64, 'base64');
}

export async function resizeSquare(buf, size = 640, quality = 90) {
  need(buf);
  if (await S()) {
    return (await open(buf)).rotate().resize(size, size, { fit: 'cover' }).jpeg({ quality }).toBuffer();
  }
  return callAndroidBridge('resizeSquare', buf, { size, quality });
}

export async function containSquare(buf, size, background = 'black', quality = 92) {
  need(buf);
  if (await S()) {
    const bg = background === 'white' ? { r: 255, g: 255, b: 255, alpha: 1 } : { r: 0, g: 0, b: 0, alpha: 1 };
    return (await open(buf)).rotate().resize(size, size, { fit: 'contain', background: bg }).jpeg({ quality }).toBuffer();
  }
  return callAndroidBridge('containSquare', buf, { size, background, quality });
}

export async function fitInside(buf, maxSide, quality = 92) {
  need(buf);
  if (await S()) {
    return (await open(buf)).rotate().resize(maxSide, maxSide, { fit: 'inside', withoutEnlargement: true }).jpeg({ quality }).toBuffer();
  }
  return callAndroidBridge('fitInside', buf, { maxSide, quality });
}

export async function toJpeg(buf, { maxSide = 1700, quality = 88, background = '#ffffff' } = {}) {
  need(buf);
  if (await S()) {
    return (await open(buf)).rotate().resize(maxSide, maxSide, { fit: 'inside', withoutEnlargement: true })
      .flatten({ background }).jpeg({ quality }).toBuffer();
  }
  return callAndroidBridge('toJpeg', buf, { maxSide, quality, background });
}

export async function toSticker(buf, { crop = false, packName = 'Al-Jin', author = '' } = {}) {
  need(buf);
  let out;
  if (await S()) {
    const base = (await open(buf)).rotate().resize(512, 512, crop
      ? { fit: 'cover' }
      : { fit: 'contain', background: { r: 0, g: 0, b: 0, alpha: 0 } }).ensureAlpha();
    const raw = await base.png().toBuffer();
    for (const q of [80, 60, 40, 25]) {
      out = await (await open(raw)).webp({ quality: q, effort: 2 }).toBuffer();
      if (out.length <= 95 * 1024) break;
    }
    if (out.length > 100 * 1024) throw new Error('the result is too large for a sticker');
  } else {
    out = await callAndroidBridge('toSticker', buf, { crop });
  }
  try { out = withStickerExif(out, { packName, author }); } catch { /* valid without EXIF */ }
  return out;
}

export async function blurImage(buf, sigma = 8) {
  need(buf);
  if (await S()) {
    return (await open(buf)).rotate().resize(1600, 1600, { fit: 'inside', withoutEnlargement: true })
      .blur(Math.min(50, Math.max(0.5, sigma))).jpeg({ quality: 85 }).toBuffer();
  }
  return callAndroidBridge('blurImage', buf, { sigma });
}

export async function greyscaleImage(buf) {
  need(buf);
  if (await S()) {
    return (await open(buf)).rotate().resize(1600, 1600, { fit: 'inside', withoutEnlargement: true })
      .greyscale().jpeg({ quality: 85 }).toBuffer();
  }
  return callAndroidBridge('greyscaleImage', buf, {});
}

export async function pixelateImage(buf, block = 12) {
  need(buf);
  if (await S()) {
    const img = (await open(buf)).rotate().resize(1200, 1200, { fit: 'inside', withoutEnlargement: true });
    const { data, info } = await img.toBuffer({ resolveWithObject: true });
    const w = Math.max(1, Math.round(info.width / block));
    const h = Math.max(1, Math.round(info.height / block));
    const small = await (await open(data)).resize(w, h, { kernel: 'nearest' }).toBuffer();
    return (await open(small)).resize(info.width, info.height, { kernel: 'nearest' }).jpeg({ quality: 85 }).toBuffer();
  }
  return callAndroidBridge('pixelateImage', buf, { block });
}

export async function sharpenImage(buf) {
  need(buf);
  if (await S()) {
    return (await open(buf)).rotate().resize(2000, 2000, { fit: 'inside', withoutEnlargement: true })
      .normalise().sharpen({ sigma: 1.2 }).jpeg({ quality: 92 }).toBuffer();
  }
  return callAndroidBridge('sharpenImage', buf, {});
}

export async function circleSticker(buf, { packName = 'Al-Jin', author = '' } = {}) {
  need(buf);
  let out;
  if (await S()) {
    const mask = Buffer.from('<svg width="512" height="512"><circle cx="256" cy="256" r="256" fill="#fff"/></svg>');
    const png = await (await open(buf)).rotate().resize(512, 512, { fit: 'cover' }).ensureAlpha()
      .composite([{ input: mask, blend: 'dest-in' }]).png().toBuffer();
    out = await (await open(png)).webp({ quality: 75, effort: 2 }).toBuffer();
  } else {
    out = await callAndroidBridge('circleSticker', buf, {});
  }
  try { out = withStickerExif(out, { packName, author }); } catch {}
  return out;
}

export async function solidColor(hex, size = 320) {
  const s = await S();
  if (s) {
    return s({ create: { width: size, height: size, channels: 3, background: hex } }).png().toBuffer();
  }
  return callAndroidBridge('solidColor', null, { hex, size });
}

export function isAnimatedWebp(buf) {
  return Buffer.isBuffer(buf) && buf.length > 30 && buf.toString('ascii', 0, 4) === 'RIFF' && buf.toString('ascii', 8, 12) === 'WEBP' && buf.includes('ANIM');
}
