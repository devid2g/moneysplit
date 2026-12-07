// Cifratura e saldi della pagina web contro i vettori generati da Kotlin (core/WebTests).
// Esecuzione: node --test web/test/*.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { deriveKey, eventTag, toHex, PURPOSE, parseSealed, openSync, expenseLink, openExpenseLink } from '../js/crypto.js';
import { splitEqualCents, summary, javaHash } from '../js/balances.js';

const vec = JSON.parse(readFileSync(new URL('./crypto-vectors.json', import.meta.url), 'utf8'));

test('chiavi e tag uguali a Kotlin', async () => {
  assert.equal(toHex(await deriveKey(vec.secret, vec.event_id, PURPOSE.SYNC)), vec.key_sync);
  assert.equal(toHex(await deriveKey(vec.secret, vec.event_id, PURPOSE.LINK)), vec.key_link);
  assert.equal(await eventTag(vec.secret, vec.event_id), vec.tag);
});

test('aggiornamento cifrato da Kotlin: aperto e saldi identici', async () => {
  const link = 'https://devid2g.github.io/moneysplit/#s=' + vec.sync_text;
  const sealed = parseSealed(link);
  assert.equal(sealed.tag, vec.tag);
  assert.deepEqual(parseSealed(vec.sync_text + '\n'), sealed);
  const state = await openSync(vec.secret, vec.event_id, sealed);
  assert.equal(state.event.name, 'Gita à Zermatt');
  assert.equal(state.expenses.length, 4);
  const s = summary(state.participants, state.expenses);
  assert.equal(s.total, vec.summary.total);
  const byId = (list) => Object.fromEntries(list.map((b) => [b.id, [b.paid, b.share]]));
  assert.deepEqual(byId(s.balances), byId(vec.summary.balances));
  assert.deepEqual(s.transfers, vec.summary.transfers);
  // Chiave sbagliata: errore, non dati a caso.
  await assert.rejects(openSync('AAAAAAAAAAAAAAAAAAAAAAAAAA', vec.event_id, sealed));
});

test('divisione con resto uguale a Kotlin', () => {
  assert.equal(javaHash('hello'), 99162322);
  for (const sp of vec.splits) assert.deepEqual(splitEqualCents(sp.amount, sp.ids, sp.seed), sp.shares);
});

test('link della spesa: andata e ritorno, e quello del vettore si apre', async () => {
  assert.deepEqual(await openExpenseLink(vec.secret, vec.event_id, vec.js_expense_url), vec.js_expense);
  const url = await expenseLink('https://x/', vec.secret, vec.event_id, { v: 1, id: 'abc12345', a: 1 });
  assert.ok(url.startsWith('https://x/#e=' + vec.tag + '.'));
  assert.deepEqual(await openExpenseLink(vec.secret, vec.event_id, url), { v: 1, id: 'abc12345', a: 1 });
});
