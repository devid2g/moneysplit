// Test della lettura dell'invito con il vettore condiviso con Kotlin (core/InviteCryptoTests).
// Esecuzione: node --test web/test/invite.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { parseInvite, invitePayload, androidAppLink, datesLabel, syncPayload, androidSyncLink } from '../js/invite.js';

const vec = JSON.parse(readFileSync(new URL('./vectors.json', import.meta.url), 'utf8'));

test('vettore condiviso: URL, link app e payload danno lo stesso invito', () => {
  for (const text of [vec.url, vec.appUrl, '#j=' + vec.payload]) {
    assert.deepEqual(parseInvite(text), vec.invite);
  }
  assert.equal(parseInvite(vec.url).n, 'Gita à Zermatt');
});

test('inviti non validi', () => {
  assert.equal(parseInvite(''), null);
  assert.equal(parseInvite('https://example.com/'), null);
  assert.equal(parseInvite('#j=%%%'), null);
  const bad = (patch) => {
    const obj = { ...vec.invite, ...patch };
    const b64 = Buffer.from(JSON.stringify(obj)).toString('base64url');
    return parseInvite('#j=' + b64);
  };
  assert.equal(bad({ k: 'CORTO' }), null);
  assert.equal(bad({ e: '2026-12-01' }), null);
  assert.equal(bad({ s: '2026-02-30' }), null);
  assert.equal(bad({ v: 2 }), null);
  assert.equal(bad({ b: 'eur' }), null);
  assert.notEqual(bad({}), null);
});

test('link per aprire l\'app e date', () => {
  assert.equal(invitePayload(vec.url), vec.payload);
  assert.equal(
    androidAppLink(vec.payload),
    `intent://join?j=${vec.payload}#Intent;scheme=moneysplit;package=com.moneysplit.app;end`,
  );
  assert.equal(datesLabel(vec.invite), '05/12 – 07/12/2026');
  assert.equal(datesLabel({ s: '2026-12-31', e: '2027-01-02' }), '31/12/2026 – 02/01/2027');
  assert.equal(datesLabel({ s: '2026-12-05', e: null }), '05/12/2026');
});

test('aggiornamento #s=: riconosciuto, non scambiato per invito', () => {
  const value = '0123456789abcdef.' + 'A'.repeat(40);
  assert.equal(syncPayload('https://devid2g.github.io/moneysplit/#s=' + value), value);
  assert.equal(syncPayload('#j=' + vec.payload), null);
  assert.equal(syncPayload('#s=XYZ.abc'), null);
  assert.equal(invitePayload('#s=' + value), null);
  assert.ok(androidSyncLink(value).startsWith('intent://sync?s=' + value + '#Intent;scheme=moneysplit;'));
});
