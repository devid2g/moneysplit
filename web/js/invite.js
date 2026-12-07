// Lettura del link d'invito di Moneysplit (stesso formato di core/InviteLink.kt).
// Modulo ES senza dipendenze: usato dalla pagina e dai test Node (web/test).

export const APP_PACKAGE = 'com.moneysplit.app';
const BASE32 = /^[A-Z2-7]{26}$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;

/** base64url senza padding -> Uint8Array */
export function base64UrlToBytes(text) {
  const std = text.replace(/-/g, '+').replace(/_/g, '/');
  const padded = std + '='.repeat((4 - (std.length % 4)) % 4);
  const bin = atob(padded);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

/** Valore del parametro j= (dopo #, ? o &), oppure null. */
export function invitePayload(text) {
  const m = /[#?&]j=([A-Za-z0-9_-]+)/.exec(text || '');
  return m ? m[1] : null;
}

function validDate(s) {
  if (typeof s !== 'string' || !DATE.test(s)) return false;
  const d = new Date(s + 'T00:00:00Z');
  return !Number.isNaN(d.getTime()) && d.toISOString().slice(0, 10) === s;
}

/** Invito valido con i valori predefiniti applicati, oppure null. */
export function parseInvite(text) {
  const payload = invitePayload(text);
  if (!payload) return null;
  let raw;
  try {
    raw = JSON.parse(new TextDecoder().decode(base64UrlToBytes(payload)));
  } catch {
    return null;
  }
  const inv = {
    v: raw.v ?? 1,
    id: raw.id,
    k: raw.k,
    n: raw.n,
    s: raw.s,
    e: raw.e ?? null,
    b: raw.b ?? 'EUR',
    p: (raw.p ?? []).map((x) => ({ id: x.id, n: x.n, c: x.c ?? '#0F766E' })),
  };
  const ids = new Set(inv.p.map((x) => x.id));
  const ok =
    inv.v === 1 &&
    typeof inv.id === 'string' && inv.id.length > 0 && inv.id.length <= 64 &&
    typeof inv.k === 'string' && BASE32.test(inv.k) &&
    typeof inv.n === 'string' && inv.n.trim().length > 0 &&
    validDate(inv.s) &&
    (inv.e === null || (validDate(inv.e) && inv.e >= inv.s)) &&
    /^[A-Z]{3}$/.test(inv.b) &&
    inv.p.every((x) => typeof x.id === 'string' && x.id && typeof x.n === 'string' && x.n.trim()) &&
    ids.size === inv.p.length;
  return ok ? inv : null;
}

/** Link che apre l'app su Android (Chrome): moneysplit://join?j=… */
export function androidAppLink(payload) {
  return `intent://join?j=${payload}#Intent;scheme=moneysplit;package=${APP_PACKAGE};end`;
}

/** "05/12/2026" oppure "05/12 – 07/12/2026" */
export function datesLabel(inv) {
  const it = (s) => s.split('-').reverse().join('/');
  if (!inv.e || inv.e === inv.s) return it(inv.s);
  const a = it(inv.s);
  const b = it(inv.e);
  return a.slice(-4) === b.slice(-4) ? `${a.slice(0, 5)} – ${b}` : `${a} – ${b}`;
}

/** Valore `<tag>.<dati>` di un aggiornamento (`#s=`), o null. I dati restano cifrati: li legge solo l'app. */
export function syncPayload(text) {
  const m = /[#?&]s=([0-9a-f]{16}\.[A-Za-z0-9_-]{20,})/.exec(text || '');
  return m ? m[1] : null;
}

export function androidSyncLink(value) {
  return `intent://sync?s=${value}#Intent;scheme=moneysplit;package=${APP_PACKAGE};end`;
}

/** Link di una spesa inserita dal web (`#e=`): la apre solo l'app di un partecipante. */
export function expensePayload(text) {
  const m = /[#?&]e=([0-9a-f]{16}\.[A-Za-z0-9_-]{20,})/.exec(text || '');
  return m ? m[1] : null;
}

export function androidExpenseLink(value) {
  return `intent://expense?e=${value}#Intent;scheme=moneysplit;package=${APP_PACKAGE};end`;
}
