// Logica della pagina senza DOM. Esecuzione: node --test web/test/*.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseAmount, fmtMoney, buildExpense, currencyOptions, peopleOf, pendingSent, rememberInvite, newId } from '../js/model.js';
import { expensePayload, syncPayload, invitePayload } from '../js/invite.js';

test('importi', () => {
  assert.equal(parseAmount('12,50'), 1250);
  assert.equal(parseAmount('12.5'), 1250);
  assert.equal(parseAmount('1.234,56'), 123456);
  assert.equal(parseAmount('1.234.567'), 123456700);
  assert.equal(parseAmount(' 7 '), 700);
  for (const bad of ['', '0', '-3', '1,234', 'abc', '1e3']) assert.equal(parseAmount(bad), null, bad);
  assert.equal(fmtMoney(123456, 'EUR'), '1.234,56 €');
  assert.equal(fmtMoney(-350, 'CHF'), '-3,50 CHF');
  assert.equal(fmtMoney(100, 'EUR', true), '+1,00 €');
});

test('spesa: validazione e nuovo partecipante', () => {
  const base = { knownIds: ['a', 'b'], payer: 'a', beneficiaries: ['a', 'b', 'a'], amountText: '10', currency: 'EUR', description: ' Pizza ', date: '2026-12-06' };
  const { expense } = buildExpense({ ...base, me: { id: 'a', name: 'Anna' } });
  assert.deepEqual(expense.bn, ['a', 'b']);
  assert.equal(expense.a, 1000);
  assert.equal(expense.d, 'Pizza');
  assert.equal(expense.np, undefined);
  assert.match(expense.id, /^[A-Za-z0-9_-]{8,64}$/);
  const withNew = buildExpense({ ...base, me: { id: 'wpx', name: 'Luca', isNew: true }, payer: 'wpx', beneficiaries: ['wpx', 'a'] }).expense;
  assert.deepEqual(withNew.np, { id: 'wpx', n: 'Luca', c: '#0F766E' });
  assert.ok(buildExpense({ ...base, amountText: '0' }).error);
  assert.ok(buildExpense({ ...base, beneficiaries: [] }).error);
  assert.notEqual(newId(), newId());
});

test('valute, persone e spese in attesa', () => {
  assert.deepEqual(currencyOptions('CHF', ['CHF', 'EUR']), ['CHF', 'EUR']);
  assert.equal(currencyOptions('CHF', null)[0], 'CHF');
  const store = { events: {}, last: null };
  const entry = rememberInvite(store, { id: 'ev', n: 'Gita', s: '2026-12-05', e: null, b: 'EUR', p: [{ id: 'a', n: 'Anna', c: '#000000' }] }, 'payload');
  entry.me = { id: 'wpx', name: 'Luca', isNew: true };
  assert.deepEqual(peopleOf(entry).map((p) => p.n), ['Anna', 'Luca']);
  entry.sent = [{ expense: { id: 'e1' } }, { expense: { id: 'e2' } }, { expense: { id: 'e3' } }];
  entry.state = { participants: [{ id: 'a', name: 'Anna', color: '#000000' }], expenses: [{ id: 'e1' }], tombstones: [{ id: 'e3' }] };
  assert.deepEqual(pendingSent(entry).map((s) => s.expense.id), ['e2']);
  // Riaprire l'invito non perde "io" né le spese inviate.
  const again = rememberInvite(store, entry.invite, 'payload');
  assert.equal(again.me.name, 'Luca');
  assert.equal(again.sent.length, 3);
});

test('tipi di link distinti', () => {
  const e = '0123456789abcdef.' + 'A'.repeat(30);
  assert.equal(expensePayload('https://x/#e=' + e), e);
  assert.equal(syncPayload('https://x/#e=' + e), null);
  assert.equal(invitePayload('https://x/#e=' + e), null);
});
