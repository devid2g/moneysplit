// Saldi e conguaglio: porting esatto di core/Settlement.kt e Balances.kt (stessi risultati dell'app).
// Importi in centesimi (Number: interi esatti fino a 2^53).

/** String.hashCode di Java (UTF-16, int a 32 bit). */
export function javaHash(s) {
  let h = 0;
  for (let i = 0; i < s.length; i++) h = (Math.imul(31, h) + s.charCodeAt(i)) | 0;
  return h;
}

const floorMod = (a, n) => ((a % n) + n) % n;

/** Divisione in parti uguali; il resto ruota a partire da hash(seed). Ordine delle chiavi = ids. */
export function splitEqualCents(amount, ids, seed = '') {
  const out = {};
  if (ids.length === 0) return out;
  const base = Math.trunc(amount / ids.length);
  const remainder = amount - base * ids.length;
  const start = seed === '' ? 0 : floorMod(javaHash(seed), ids.length);
  ids.forEach((id, index) => {
    out[id] = base + (floorMod(index - start, ids.length) < remainder ? 1 : 0);
  });
  return out;
}

const byRemainingThenId = (a, b) => b.remaining - a.remaining || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0);

/** Trasferimenti greedy (debitore maggiore → creditore maggiore), parità per id. */
export function minimalTransfers(net) {
  const debtors = Object.entries(net).filter(([, v]) => v < 0).map(([id, v]) => ({ id, remaining: -v })).sort(byRemainingThenId);
  const creditors = Object.entries(net).filter(([, v]) => v > 0).map(([id, v]) => ({ id, remaining: v })).sort(byRemainingThenId);
  const out = [];
  let di = 0;
  let ci = 0;
  while (di < debtors.length && ci < creditors.length) {
    const d = debtors[di];
    const c = creditors[ci];
    const amount = Math.min(d.remaining, c.remaining);
    if (amount > 0) out.push({ from: d.id, to: c.id, amount });
    d.remaining -= amount;
    c.remaining -= amount;
    if (d.remaining === 0) di++;
    if (c.remaining === 0) ci++;
  }
  return out;
}

/** Ordinamento come String.compareTo di Kotlin (unità UTF-16). */
const codeUnitSort = (a, b) => (a < b ? -1 : a > b ? 1 : 0);

export function shares(e) {
  if (e.kind === 'transfer') return e.beneficiaries.length ? { [e.beneficiaries[0]]: e.amount_cents } : {};
  const ids = [...new Set(e.beneficiaries)].sort(codeUnitSort);
  return splitEqualCents(e.amount_cents, ids, e.id);
}

/** { total, balances: [{id, paid, share, net}], transfers } dallo stato di un evento (SyncPayload). */
export function summary(participants, expenses) {
  const paid = new Map();
  const share = new Map();
  participants.forEach((p) => { paid.set(p.id, 0); share.set(p.id, 0); });
  let total = 0;
  for (const e of expenses) {
    paid.set(e.paid_by, (paid.get(e.paid_by) ?? 0) + e.amount_cents);
    for (const [id, cents] of Object.entries(shares(e))) share.set(id, (share.get(id) ?? 0) + cents);
    if (e.kind !== 'transfer') total += e.amount_cents;
  }
  const known = participants.map((p) => p.id);
  const extra = [...new Set([...paid.keys(), ...share.keys()])].filter((id) => !known.includes(id));
  const balances = [...known, ...extra].map((id) => {
    const p = paid.get(id) ?? 0;
    const s = share.get(id) ?? 0;
    return { id, paid: p, share: s, net: p - s };
  });
  const net = {};
  balances.forEach((b) => { net[b.id] = b.net; });
  return { total, balances, transfers: minimalTransfers(net) };
}
