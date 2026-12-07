// Logica della pagina senza DOM (testata con Node): importi, valute, spesa da inviare, memoria locale.

export const CURRENCIES = [
  'EUR', 'USD', 'GBP', 'CHF', 'JPY', 'CZK', 'DKK', 'HUF', 'PLN', 'RON', 'SEK', 'NOK', 'ISK', 'TRY', 'AUD',
  'BRL', 'CAD', 'CNY', 'HKD', 'IDR', 'ILS', 'INR', 'KRW', 'MXN', 'MYR', 'NZD', 'PHP', 'SGD', 'THB', 'ZAR',
];
const SYMBOLS = { EUR: '€', USD: '$', GBP: '£', JPY: '¥', CNY: '¥', CHF: 'CHF', PLN: 'zł', CZK: 'Kč', HUF: 'Ft', TRY: '₺', INR: '₹', KRW: '₩', ILS: '₪', THB: '฿' };
/** "1.234,56 €" (stesso aspetto dell'app; Intl it-IT non raggruppa le migliaia a 4 cifre). */
export function fmtMoney(cents, code, sign = false) {
  const abs = Math.abs(cents);
  const int = String(Math.floor(abs / 100)).replace(/\B(?=(\d{3})+(?!\d))/g, '.');
  const s = `${int},${String(abs % 100).padStart(2, '0')}`;
  const prefix = cents < 0 ? '-' : sign && cents > 0 ? '+' : '';
  return `${prefix}${s} ${SYMBOLS[code] ?? code}`;
}

/** "12,50" / "12.50" / "1.234,5" → centesimi; null se non valido o ≤ 0. */
export function parseAmount(raw) {
  let t = String(raw ?? '').trim().replace(/\s/g, '');
  if (!t) return null;
  if (t.includes(',')) t = t.replace(/\./g, '').replace(',', '.');
  else if ((t.match(/\./g) || []).length > 1) t = t.replace(/\./g, '');
  if (!/^\d+(\.\d{1,2})?$/.test(t)) return null;
  const [i, d = ''] = t.split('.');
  const cents = Number(i) * 100 + Number(d.padEnd(2, '0'));
  return cents > 0 && cents < 1e11 ? cents : null;
}

/** id casuale (128 bit, base64url): non richiede contesto sicuro. */
export function newId(prefix = 'w') {
  const b = crypto.getRandomValues(new Uint8Array(16));
  let bin = '';
  for (const x of b) bin += String.fromCharCode(x);
  return prefix + btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function todayIso(d = new Date()) {
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

/** Valute da proporre: base, poi le altre (o solo quelle che il telefono sa convertire). */
export function currencyOptions(base, allowed) {
  const list = allowed && allowed.length ? allowed : CURRENCIES;
  return [base, ...list.filter((c) => c !== base)];
}

/**
 * Spesa nel formato di core/WebExpense.kt. Se "io" non è ancora tra i partecipanti dell'evento
 * (aggiunto con "Non sono in elenco"), lo si manda insieme (np).
 * Restituisce { expense } oppure { error }.
 */
export function buildExpense({ me, knownIds, payer, beneficiaries, amountText, currency, description, date }) {
  const a = parseAmount(amountText);
  if (a === null) return { error: "Inserisci un importo maggiore di zero." };
  if (!payer) return { error: 'Scegli chi ha pagato.' };
  if (!beneficiaries.length) return { error: 'Scegli tra chi dividere la spesa.' };
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date || '')) return { error: 'Data non valida.' };
  const expense = {
    v: 1, id: newId(), by: payer, bn: [...new Set(beneficiaries)], a, c: currency,
    d: (description || '').trim().slice(0, 120), dt: date,
  };
  const all = [payer, ...expense.bn];
  if (me && me.id && !knownIds.includes(me.id) && all.includes(me.id)) {
    expense.np = { id: me.id, n: me.name, c: '#0F766E' };
  }
  return { expense };
}

// ---------- Memoria nel browser ----------

const KEY = 'moneysplit.v1';

export function loadStore(storage = globalThis.localStorage) {
  try {
    const raw = JSON.parse(storage.getItem(KEY) || '{}');
    return { events: raw.events || {}, last: raw.last || null };
  } catch {
    return { events: {}, last: null };
  }
}

export function saveStore(store, storage = globalThis.localStorage) {
  try {
    storage.setItem(KEY, JSON.stringify(store));
    return true;
  } catch {
    return false;
  }
}

/** Salva (o aggiorna) un evento da invito senza perdere "io", stato e spese inviate. */
export function rememberInvite(store, invite, payload) {
  const old = store.events[invite.id] || {};
  store.events[invite.id] = { ...old, invite, payload, me: old.me || null, state: old.state || null, sent: old.sent || [] };
  store.last = invite.id;
  return store.events[invite.id];
}

/** Partecipanti da mostrare: dallo stato se c'è, altrimenti dall'invito; più "io" se nuovo. */
export function peopleOf(entry) {
  const list = entry.state
    ? entry.state.participants.map((p) => ({ id: p.id, n: p.name, c: p.color }))
    : entry.invite.p.map((p) => ({ ...p }));
  if (entry.me && !list.some((p) => p.id === entry.me.id)) list.push({ id: entry.me.id, n: entry.me.name, c: '#0F766E', pending: true });
  return list;
}

/** Spese inviate non ancora presenti nell'ultimo aggiornamento ricevuto. */
export function pendingSent(entry) {
  const have = new Set((entry.state?.expenses || []).map((e) => e.id));
  const gone = new Set((entry.state?.tombstones || []).map((t) => t.id));
  return (entry.sent || []).filter((s) => !have.has(s.expense.id) && !gone.has(s.expense.id));
}
