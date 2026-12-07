import { parseInvite, invitePayload, androidAppLink, datesLabel, syncPayload, androidSyncLink } from './invite.js';

const $ = (id) => document.getElementById(id);
const show = (id) => $(id).classList.remove('hidden');

function initials(name) {
  const parts = name.trim().split(/\s+/);
  return (parts.length > 1 ? parts[0][0] + parts[1][0] : parts[0].slice(0, 2)).toUpperCase();
}

function renderSync(value) {
  $('home').classList.add('hidden');
  show('update');
  if (/Android/i.test(navigator.userAgent)) {
    $('open-update').href = androidSyncLink(value);
    show('update-android');
  } else {
    show('update-other');
  }
}

function render() {
  const hash = location.hash;
  const sync = syncPayload(hash);
  if (sync) {
    renderSync(sync);
    return;
  }
  if (!invitePayload(hash)) {
    show('home');
    return;
  }
  $('home').classList.add('hidden');
  const inv = parseInvite(hash);
  if (!inv) {
    show('broken');
    return;
  }
  // Solo textContent: i dati dell'invito non diventano mai HTML.
  $('ev-name').textContent = inv.n;
  document.title = `${inv.n} · Moneysplit`;
  $('ev-dates').textContent = `${datesLabel(inv)} · valuta ${inv.b}`;
  const list = $('ev-people');
  for (const p of inv.p) {
    const li = document.createElement('li');
    const dot = document.createElement('span');
    dot.className = 'dot';
    dot.style.background = /^#[0-9A-Fa-f]{6}$/.test(p.c) ? p.c : '#0F766E';
    dot.textContent = initials(p.n);
    li.append(dot, document.createTextNode(p.n));
    list.append(li);
  }
  show('invite');
  if (/Android/i.test(navigator.userAgent)) {
    $('open-app').href = androidAppLink(invitePayload(hash));
    show('android');
  } else {
    show('other');
  }
}

window.addEventListener('hashchange', () => location.reload());
render();
