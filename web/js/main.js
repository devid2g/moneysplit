// Pagina per chi non ha l'app (docs/SPEC.md §5, §7). Due modalità con lo stesso codice:
// - a distanza (GitHub Pages, https): invito #j=, aggiornamento #s=, spesa da mandare con link #e=;
// - locale (servita dal telefono con l'app, http + ?t=token): legge e aggiunge spese via /api.
// Tutti i dati entrano nel DOM solo con textContent.
import {
  parseInvite, invitePayload, androidAppLink, datesLabel, syncPayload, androidSyncLink,
  expensePayload, androidExpenseLink,
} from './invite.js';
import { hasWebCrypto, eventTag, parseSealed, openSync, expenseLink } from './crypto.js';
import { summary } from './balances.js';
import {
  fmtMoney, todayIso, currencyOptions, buildExpense, loadStore, saveStore, rememberInvite, peopleOf, pendingSent,
} from './model.js';

const BASE_URL = 'https://devid2g.github.io/moneysplit/';
const $ = (id) => document.getElementById(id);
const show = (id, on = true) => $(id).classList.toggle('hidden', !on);
const isAndroid = /Android/i.test(navigator.userAgent);
const params = new URLSearchParams(location.search);
const TOKEN = params.get('t');
const LOCAL = location.protocol === 'http:' && !!TOKEN;

function el(tag, text, cls) {
  const e = document.createElement(tag);
  if (text != null) e.textContent = text;
  if (cls) e.className = cls;
  return e;
}

function initials(name) {
  const parts = name.trim().split(/\s+/);
  return (parts.length > 1 ? parts[0][0] + parts[1][0] : parts[0].slice(0, 2)).toUpperCase();
}

function flash(text) {
  $('flash').textContent = text;
  show('flash', !!text);
  if (text) window.scrollTo({ top: 0, behavior: 'smooth' });
}

function broken(text) {
  for (const id of ['home', 'event', 'update', 'expense-link']) show(id, false);
  if (text) $('broken-text').textContent = text;
  show('broken');
}

const dateIt = (s) => s.split('-').reverse().join('/');

// ---------- Vista evento (comune alle due modalità) ----------

/**
 * entry: { invite, me, state, sent, payload? }
 * ctx: { local, currencies, save(entry), submit(expense) → Promise<{ok, message?}> }
 */
function renderEvent(entry, ctx) {
  for (const id of ['home', 'update', 'expense-link', 'broken']) show(id, false);
  show('event');
  const inv = entry.invite;
  const base = inv.b;
  document.title = `${inv.n} · Moneysplit`;
  $('ev-name').textContent = inv.n;
  $('ev-dates').textContent = `${datesLabel(inv)} · valuta ${base}`;

  const people = peopleOf(entry);
  const nameOf = (id) => people.find((p) => p.id === id)?.n ?? '—';

  // Partecipanti
  const list = $('ev-people');
  list.replaceChildren();
  for (const p of people) {
    const li = el('li');
    const dot = el('span', initials(p.n), 'dot');
    dot.style.background = /^#[0-9A-Fa-f]{6}$/.test(p.c) ? p.c : '#0F766E';
    li.append(dot, document.createTextNode(p.n));
    list.append(li);
  }

  // Pulsante per chi ha l'app (solo dall'invito, su Android)
  show('android-app', !ctx.local && isAndroid && !!entry.payload);
  if (entry.payload) $('open-app').href = androidAppLink(entry.payload);

  // Chi sei?
  const me = entry.me;
  show('who', !me);
  show('me-bar', !!me);
  show('add', !!me);
  if (!me) {
    const choices = $('who-list');
    choices.replaceChildren();
    for (const p of people.filter((x) => !x.pending)) {
      const b = el('button', p.n);
      b.type = 'button';
      b.onclick = () => { entry.me = { id: p.id, name: p.n }; ctx.save(entry); renderEvent(entry, ctx); };
      choices.append(b);
    }
    $('who-form').onsubmit = (ev) => {
      ev.preventDefault();
      const name = $('who-name').value.trim();
      if (!name) return;
      const same = people.find((p) => p.n.toLowerCase() === name.toLowerCase());
      entry.me = same ? { id: same.id, name: same.n } : { id: newPersonId(), name, isNew: true };
      ctx.save(entry);
      renderEvent(entry, ctx);
    };
  } else {
    $('me-name').textContent = me.name;
    $('me-change').onclick = () => { entry.me = null; ctx.save(entry); renderEvent(entry, ctx); };
    renderForm(entry, ctx, people);
  }

  // Inviate in attesa (solo a distanza)
  const pending = ctx.local ? [] : pendingSent(entry);
  show('pending', pending.length > 0);
  const pl = $('pending-list');
  pl.replaceChildren();
  for (const s of pending) {
    const li = el('li');
    const left = el('span', s.expense.d || 'Spesa');
    left.append(el('span', `${dateIt(s.expense.dt)} · pagato da ${nameOf(s.expense.by)}`, 'sub'));
    const a = el('a', fmtMoney(s.expense.a, s.expense.c), 'amount');
    a.href = s.url;
    a.title = 'Link della spesa';
    li.append(left, a);
    pl.append(li);
  }

  // Saldi e spese
  const st = entry.state;
  show('state', !!st);
  show('no-state', !st && !ctx.local);
  show('file-box', !ctx.local && hasWebCrypto());
  if (st) renderState(entry, st, people, base);
}

function newPersonId() {
  const b = crypto.getRandomValues(new Uint8Array(12));
  return 'wp' + Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('');
}

function renderState(entry, st, people, base) {
  const nameOf = (id) => people.find((p) => p.id === id)?.n ?? '—';
  const s = summary(st.participants, st.expenses);
  const bl = $('balances');
  bl.replaceChildren();
  for (const b of s.balances) {
    const li = el('li');
    const who = el('span', nameOf(b.id) + (entry.me?.id === b.id ? ' (tu)' : ''));
    const amt = el('span', fmtMoney(b.net, base, true), 'amount ' + (b.net > 0 ? 'pos' : b.net < 0 ? 'neg' : ''));
    li.append(who, amt);
    bl.append(li);
  }
  const tr = $('transfers');
  tr.replaceChildren();
  if (s.transfers.length === 0) tr.append(el('p', 'Conti in pari.', 'transfer muted'));
  for (const t of s.transfers) tr.append(el('p', `${nameOf(t.from)} → ${nameOf(t.to)}: ${fmtMoney(t.amount, base)}`, 'transfer'));

  $('state-info').textContent = `· totale ${fmtMoney(s.total, base)}`;
  const ul = $('expenses');
  ul.replaceChildren();
  const sorted = [...st.expenses].sort((a, b) => (b.date + b.created_at).localeCompare(a.date + a.created_at));
  if (sorted.length === 0) ul.append(el('li', 'Nessuna spesa.', 'muted'));
  for (const e of sorted) {
    const li = el('li');
    const isTransfer = e.kind === 'transfer';
    const title = isTransfer ? `${nameOf(e.paid_by)} → ${nameOf(e.beneficiaries[0])}` : e.description || 'Spesa';
    const left = el('span', title);
    const orig = e.original_currency !== base ? ` · ${fmtMoney(e.original_amount_cents, e.original_currency)}` : '';
    left.append(el('span', `${dateIt(e.date)} · ${isTransfer ? 'rimborso' : 'pagato da ' + nameOf(e.paid_by)}${orig}`, 'sub'));
    li.append(left, el('span', fmtMoney(e.amount_cents, base), 'amount'));
    ul.append(li);
  }
}

function renderForm(entry, ctx, people) {
  const inv = entry.invite;
  const cur = $('exp-currency');
  const options = currencyOptions(inv.b, ctx.currencies);
  if (cur.dataset.key !== options.join()) {
    cur.replaceChildren(...options.map((c) => { const o = el('option', c); o.value = c; return o; }));
    cur.dataset.key = options.join();
  }
  if (!$('exp-date').value) $('exp-date').value = clampDate(todayIso(), inv);
  const payer = $('exp-payer');
  payer.replaceChildren(...people.map((p) => { const o = el('option', p.n); o.value = p.id; return o; }));
  payer.value = entry.me.id;
  const split = $('exp-split');
  split.replaceChildren();
  for (const p of people) {
    const label = el('label');
    const box = el('input');
    box.type = 'checkbox';
    box.value = p.id;
    box.checked = true;
    label.append(box, document.createTextNode(p.n));
    split.append(label);
  }
  $('exp-hint').textContent = ctx.local
    ? 'La spesa entra subito nel telefono con l\'app.'
    : options.length > 1
      ? `In valuta diversa da ${inv.b} la converte l'app di chi la riceve, con il cambio del giorno.`
      : '';
  $('exp-form').onsubmit = async (ev) => {
    ev.preventDefault();
    show('exp-error', false);
    const knownIds = (entry.state?.participants ?? inv.p).map((p) => p.id);
    const r = buildExpense({
      me: entry.me, knownIds,
      payer: payer.value,
      beneficiaries: [...split.querySelectorAll('input:checked')].map((b) => b.value),
      amountText: $('exp-amount').value, currency: cur.value,
      description: $('exp-desc').value, date: $('exp-date').value,
    });
    if (r.error) { $('exp-error').textContent = r.error; show('exp-error'); return; }
    $('exp-submit').disabled = true;
    try {
      const res = await ctx.submit(r.expense);
      if (!res.ok) { $('exp-error').textContent = res.message; show('exp-error'); return; }
      $('exp-amount').value = '';
      $('exp-desc').value = '';
    } finally {
      $('exp-submit').disabled = false;
    }
  };
}

/** Oggi se dentro le date dell'evento, altrimenti l'ultimo giorno (o il primo se non è iniziato). */
function clampDate(today, inv) {
  const last = inv.e || inv.s;
  if (today < inv.s) return inv.s;
  if (today > last) return last;
  return today;
}

// ---------- Modalità a distanza ----------

function remoteContext(store, entry) {
  const ctx = {
    local: false,
    currencies: null,
    save: (e) => { store.events[e.invite.id] = e; store.last = e.invite.id; saveStore(store); },
    submit: async (expense) => {
      if (!hasWebCrypto()) return { ok: false, message: 'Il browser non supporta la cifratura: aggiornalo.' };
      const url = await expenseLink(BASE_URL, entry.invite.k, entry.invite.id, expense);
      entry.sent = [...(entry.sent || []), { expense, url, at: new Date().toISOString() }];
      ctx.save(entry);
      showSend(url, expense, entry);
      renderEvent(entry, ctx);
      return { ok: true };
    },
  };
  return ctx;
}

function showSend(url, expense, entry) {
  const text = `Spesa per «${entry.invite.n}» (Moneysplit): ${expense.d || 'spesa'} ${fmtMoney(expense.a, expense.c)}\n${url}`;
  $('send-wa').href = 'https://wa.me/?text=' + encodeURIComponent(text);
  show('send-share', !!navigator.share);
  $('send-share').onclick = () => navigator.share({ text }).catch(() => {});
  $('send-copy').onclick = async () => {
    try { await navigator.clipboard.writeText(url); $('send-copy').textContent = 'Copiato'; } catch { prompt('Copia il link', url); }
  };
  $('send-close').onclick = () => show('send', false);
  $('send-copy').textContent = 'Copia link';
  show('send');
  $('send').scrollIntoView({ behavior: 'smooth' });
}

async function findByTag(store, tag) {
  for (const e of Object.values(store.events)) {
    if ((await eventTag(e.invite.k, e.invite.id)) === tag) return e;
  }
  return null;
}

async function loadSealed(store, sealed) {
  const entry = await findByTag(store, sealed.tag);
  if (!entry) return null;
  const state = await openSync(entry.invite.k, entry.invite.id, sealed);
  entry.state = state;
  entry.stateAt = new Date().toISOString();
  store.events[entry.invite.id] = entry;
  store.last = entry.invite.id;
  saveStore(store);
  return entry;
}

function renderHome(store) {
  for (const id of ['event', 'update', 'expense-link', 'broken']) show(id, false);
  show('home');
  const events = Object.values(store.events);
  show('home-events', events.length > 0);
  const ul = $('home-list');
  ul.replaceChildren();
  for (const e of events) {
    const li = el('li');
    const a = el('a', e.invite.n);
    a.href = '#ev=' + encodeURIComponent(e.invite.id);
    a.append(el('span', datesLabel(e.invite), 'sub'));
    li.append(a);
    ul.append(li);
  }
}

async function remote() {
  const store = loadStore();
  const hash = location.hash;
  show('send', false);
  const go = (entry) => {
    history.replaceState(null, '', location.pathname + '#ev=' + encodeURIComponent(entry.invite.id));
    renderEvent(entry, remoteContext(store, entry));
    wireFile(store);
  };

  // Invito
  const payload = invitePayload(hash);
  if (payload) {
    const inv = parseInvite(hash);
    if (!inv) return broken('Il link d\'invito non è valido o è incompleto. Chiedi di rimandartelo.');
    const entry = rememberInvite(store, inv, payload);
    saveStore(store);
    return go(entry);
  }

  // Aggiornamento (#s=)
  const sync = syncPayload(hash);
  if (sync) {
    if (hasWebCrypto()) {
      try {
        const entry = await loadSealed(store, parseSealed(hash));
        if (entry) { go(entry); flash('Spese e saldi aggiornati.'); return; }
      } catch (e) {
        return broken(e.message);
      }
    }
    for (const id of ['home', 'event', 'broken', 'expense-link']) show(id, false);
    show('update');
    show(isAndroid ? 'update-android' : 'update-other');
    $('open-update').href = androidSyncLink(sync);
    return;
  }

  // Spesa di un ospite (#e=): per chi ha l'app
  const exp = expensePayload(hash);
  if (exp) {
    for (const id of ['home', 'event', 'broken', 'update']) show(id, false);
    show('expense-link');
    show(isAndroid ? 'expense-android' : 'expense-other');
    $('open-expense').href = androidExpenseLink(exp);
    return;
  }

  // Evento già salvato
  const m = /#ev=([^&]+)/.exec(hash);
  const entry = m ? store.events[decodeURIComponent(m[1])] : null;
  if (entry) return go(entry);
  renderHome(store);
}

function wireFile(store) {
  $('file-input').onchange = async (ev) => {
    const file = ev.target.files?.[0];
    ev.target.value = '';
    if (!file) return;
    try {
      const sealed = parseSealed(await file.text());
      if (!sealed) return flash('Questo file non è un aggiornamento di Moneysplit.');
      const entry = await loadSealed(store, sealed);
      if (!entry) return flash('L\'aggiornamento è di un evento che non hai aperto in questo browser.');
      renderEvent(entry, remoteContext(store, entry));
      flash('Spese e saldi aggiornati.');
    } catch (e) {
      flash(e.message);
    }
  };
}

// ---------- Modalità locale (pagina servita dal telefono) ----------

async function local() {
  $('footer').textContent = 'Pagina servita dal telefono di un partecipante, valida finché tiene aperta la schermata.';
  const api = (path) => `api/${path}?t=${encodeURIComponent(TOKEN)}`;
  const meKey = (id) => `moneysplit.local.me.${id}`;

  async function fetchState() {
    const r = await fetch(api('state'), { cache: 'no-store' });
    if (r.status === 403) throw new Error('Accesso scaduto: chiedi di mostrarti di nuovo il QR.');
    if (!r.ok) throw new Error('Evento non disponibile.');
    return r.json();
  }

  let data;
  try {
    data = await fetchState();
  } catch (e) {
    return broken(e.message || 'Telefono non raggiungibile: siete sulla stessa rete?');
  }
  const st = data.state;
  const ev = st.event;
  const entry = {
    invite: { id: ev.id, n: ev.name, s: ev.start_date, e: ev.end_date ?? null, b: ev.base_currency, p: [] },
    me: JSON.parse(localStorage.getItem(meKey(ev.id)) || 'null'),
    state: st,
    sent: [],
  };
  const ctx = {
    local: true,
    currencies: data.currencies,
    save: (e) => localStorage.setItem(meKey(ev.id), JSON.stringify(e.me)),
    submit: async (expense) => {
      let r;
      try {
        r = await fetch(api('expense'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(expense) });
      } catch {
        return { ok: false, message: 'Telefono non raggiungibile: siete ancora sulla stessa rete?' };
      }
      const body = await r.json().catch(() => ({}));
      if (!r.ok) return { ok: false, message: body.error || 'Spesa non accettata.' };
      try { entry.state = (await fetchState()).state; } catch { /* resta lo stato precedente */ }
      renderEvent(entry, ctx);
      flash('Spesa aggiunta.');
      return { ok: true };
    },
  };
  renderEvent(entry, ctx);
}

// ---------- Avvio ----------

if (LOCAL) {
  local();
} else {
  remote();
  window.addEventListener('hashchange', () => { flash(''); remote(); });
  // Funziona anche offline dopo la prima apertura (solo https).
  if ('serviceWorker' in navigator && location.protocol === 'https:') {
    navigator.serviceWorker.register('sw.js').catch(() => {});
  }
}
