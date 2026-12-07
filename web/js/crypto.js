// Cifratura per evento, identica a core/EventCrypto.kt e SyncCodec.kt (WebCrypto, senza dipendenze).
// - chiavi: HKDF-SHA256, ikm = segreto base32, salt = id evento, info = uso;
// - messaggio: [1][IV 12 byte][AES-256-GCM + tag], AAD = id evento;
// - tag pubblico dell'evento: HMAC(chiave TAG, "tag"), primi 8 byte in esadecimale.
// Richiede un contesto sicuro (https): sulla pagina GitHub Pages c'è; nel modulo locale (http) non serve.
import { base64UrlToBytes } from './invite.js';

const enc = new TextEncoder();
const ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';

export const PURPOSE = { SYNC: 'ms-sync-v1', LINK: 'ms-link-v1', TAG: 'ms-tag-v1' };

export function hasWebCrypto() {
  return typeof crypto !== 'undefined' && !!crypto.subtle;
}

export function base32ToBytes(text) {
  const clean = text.toUpperCase().replace(/[\s=-]/g, '');
  const out = [];
  let buffer = 0;
  let bits = 0;
  for (const c of clean) {
    const v = ALPHABET.indexOf(c);
    if (v < 0) throw new Error('base32');
    buffer = ((buffer << 5) | v) & 0xffff;
    bits += 5;
    if (bits >= 8) {
      out.push((buffer >> (bits - 8)) & 0xff);
      bits -= 8;
    }
  }
  return new Uint8Array(out);
}

export function bytesToBase64Url(bytes) {
  let bin = '';
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function toHex(bytes) {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
}

/** Chiave derivata (32 byte) per l'uso indicato. */
export async function deriveKey(secret, eventId, purpose) {
  const ikm = await crypto.subtle.importKey('raw', base32ToBytes(secret), 'HKDF', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits(
    { name: 'HKDF', hash: 'SHA-256', salt: enc.encode(eventId), info: enc.encode(purpose) },
    ikm,
    256,
  );
  return new Uint8Array(bits);
}

export async function eventTag(secret, eventId) {
  const raw = await deriveKey(secret, eventId, PURPOSE.TAG);
  const key = await crypto.subtle.importKey('raw', raw, { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  const mac = new Uint8Array(await crypto.subtle.sign('HMAC', key, enc.encode('tag')));
  return toHex(mac.slice(0, 8));
}

async function aesKey(raw, usage) {
  return crypto.subtle.importKey('raw', raw, 'AES-GCM', false, [usage]);
}

export async function encrypt(rawKey, eventId, plain) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const key = await aesKey(rawKey, 'encrypt');
  const ct = new Uint8Array(
    await crypto.subtle.encrypt({ name: 'AES-GCM', iv, additionalData: enc.encode(eventId), tagLength: 128 }, key, plain),
  );
  const out = new Uint8Array(1 + 12 + ct.length);
  out[0] = 1;
  out.set(iv, 1);
  out.set(ct, 13);
  return out;
}

export async function decrypt(rawKey, eventId, message) {
  if (message.length < 1 + 12 + 16) throw new Error('Dati incompleti.');
  if (message[0] !== 1) throw new Error('Formato non compatibile: aggiorna la pagina.');
  const key = await aesKey(rawKey, 'decrypt');
  try {
    const plain = await crypto.subtle.decrypt(
      { name: 'AES-GCM', iv: message.slice(1, 13), additionalData: enc.encode(eventId), tagLength: 128 },
      key,
      message.slice(13),
    );
    return new Uint8Array(plain);
  } catch {
    throw new Error('Dati non leggibili: evento diverso o link rovinato.');
  }
}

async function gunzip(bytes) {
  const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

/** `<tag>.<base64url>` da un link #s= o dal contenuto di un file .msync; null se non riconosciuto. */
export function parseSealed(text) {
  const t = (text || '').trim();
  const m = /[#?&]s=([0-9a-f]{16})\.([A-Za-z0-9_-]{20,})/.exec(t) || /^([0-9a-f]{16})\.([A-Za-z0-9_-]{20,})$/.exec(t);
  return m ? { tag: m[1], data: m[2] } : null;
}

/** Apre un aggiornamento (#s=) con la chiave dell'evento: restituisce lo stato (SyncPayload). */
export async function openSync(secret, eventId, sealed) {
  const key = await deriveKey(secret, eventId, PURPOSE.SYNC);
  const plain = await gunzip(await decrypt(key, eventId, base64UrlToBytes(sealed.data)));
  const payload = JSON.parse(new TextDecoder().decode(plain));
  if (payload.v !== 1 || payload.event_id !== eventId) throw new Error('Aggiornamento di un altro evento.');
  return payload;
}

/** Link #e= con la spesa cifrata (chiave LINK), da aprire con l'app di un partecipante. */
export async function expenseLink(baseUrl, secret, eventId, expense) {
  const key = await deriveKey(secret, eventId, PURPOSE.LINK);
  const data = await encrypt(key, eventId, enc.encode(JSON.stringify(expense)));
  return `${baseUrl}#e=${await eventTag(secret, eventId)}.${bytesToBase64Url(data)}`;
}

/** Inverso di expenseLink (usato dai test). */
export async function openExpenseLink(secret, eventId, url) {
  const m = /[#?&]e=([0-9a-f]{16})\.([A-Za-z0-9_-]{20,})/.exec(url);
  if (!m) throw new Error('Link incompleto.');
  const key = await deriveKey(secret, eventId, PURPOSE.LINK);
  return JSON.parse(new TextDecoder().decode(await decrypt(key, eventId, base64UrlToBytes(m[2]))));
}
