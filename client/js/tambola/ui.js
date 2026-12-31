// Draws Tambola inside the shared room: players, chat and panel are the same as UNO's.

import { opponents, playerName } from '../state.js';
import { button, h, lobbyPanel, renderChat, startRow, tick } from '../ui.js';
import { PRIZE_NAMES } from './state.js';

const $ = id => document.getElementById(id);

export function render(state, local, actions) {
  document.body.dataset.screen = 'room';
  document.body.dataset.color = '';
  $('direction').textContent = '';
  $('mat').hidden = true;
  $('feed').replaceChildren(...state.feed.map(text => h('li', { textContent: text })));
  renderPlayers(state, actions);
  renderPanel(state, local, actions);
  renderCaller(state, actions, !$('panel').hidden);
  renderTicket(state, actions);
  renderPrizes(state, actions);
  renderChat(state, local, actions);
  tick(state);
}

function renderPlayers(state, actions) {
  $('players').replaceChildren(...opponents(state).map(p => {
    const score = state.game && (state.game.scores[p.playerId] ?? 0);
    const status = p.away ? 'away' : !p.connected ? 'reconnecting' : score != null ? `${score} pts` : p.computer ? 'computer' : p.playerId === state.lobby.hostId ? 'host' : '';
    const tile = p.computer ? h('div', { className: 'seat', title: `${p.name} is a computer player` })
      : button('', () => actions.openChat(p.playerId), 'seat');
    if (!p.computer) tile.title = `Message ${p.name}`;
    tile.append(h('strong', { textContent: p.name }), h('span', { textContent: status }));
    return h('li', { className: p.connected ? '' : 'away' }, tile);
  }));
}

function renderPanel(state, local, actions) {
  const panel = $('panel');
  const over = state.game?.over;
  const waiting = state.lobby.status === 'WAITING';
  panel.hidden = !over && !waiting;
  if (over) {
    const names = over.winnerIds.map(id => playerName(state, id));
    const top = over.scores[over.winnerIds[0]];
    const title = !names.length ? 'Nobody claimed a prize'
      : names.length > 1 ? `${names.join(' and ')} tie on ${top} points`
      : `${names[0]} ${names[0] === 'You' ? 'win' : 'wins'} with ${top} points`;
    panel.replaceChildren(
      h('h2', { textContent: title }),
      startRow(state, local, actions, 'Play again'),
      h('table', {}, h('tbody', {}, ...over.prizes.map(p => h('tr', {},
        h('th', { textContent: PRIZE_NAMES[p.prize] }),
        h('td', { textContent: p.winnerId ? playerName(state, p.winnerId) : 'Not claimed', className: p.winnerId ? '' : 'muted' }),
        h('td', { textContent: p.points }))))));
  } else if (waiting) {
    panel.replaceChildren(...lobbyPanel(state, local, actions));
  } else {
    panel.replaceChildren();
  }
}

/** After each call the button rests a moment, so a double click cannot call two numbers. */
const REST_MS = 1000;
let restUntil = 0;

function renderNext(state, actions) {
  const { game } = state;
  const next = $('next-number');
  next.hidden = state.lobby.hostId !== state.me || game.called.length === 90;
  next.textContent = game.called.length ? 'Call next number' : 'Call first number';
  next.disabled = performance.now() < restUntil;
  next.onclick = () => {
    restUntil = performance.now() + REST_MS;
    next.disabled = true;
    setTimeout(() => { next.disabled = false; }, REST_MS);
    actions.callNumber();
  };
}

function renderCaller(state, actions, covered) {
  const { game } = state;
  const caller = $('caller');
  caller.hidden = covered || !game?.prizes.length;
  if (caller.hidden) return;
  const latest = game.called.at(-1);
  const ball = $('ball');
  if (ball.dataset.number !== String(latest)) {
    ball.dataset.number = latest;
    ball.replaceChildren(h('span', { className: `ball${latest ? '' : ' waiting'}`, textContent: latest ?? '' })); // a new element, so it pops in
  }
  renderNext(state, actions);
  const clock = h('b', { className: 'clock' });
  clock.dataset.clock = '';
  $('ball-label').replaceChildren(...game.lastClaims ? ['Claims close in ', clock]
    : state.lobby.hostId === state.me ? [] : [`${playerName(state, state.lobby.hostId)} calls the numbers`]);
  $('recent').replaceChildren(...game.called.slice(-6, -1).reverse().map(n => h('li', { textContent: n })));
  $('recent').setAttribute('aria-label', 'Previous numbers');

  const board = $('board');
  if (!board.children.length) for (let n = 1; n <= 90; n++) board.append(h('span', { textContent: n }));
  const called = new Set(game.called);
  [...board.children].forEach((cell, i) => {
    cell.className = i + 1 === latest ? 'called latest' : called.has(i + 1) ? 'called' : '';
  });
  $('board-label').textContent = `${game.called.length} of 90 called`;
}

/** Cells are built once per ticket and then only change class, so taps and focus are never lost. */
function renderTicket(state, actions) {
  const ticket = $('ticket');
  const game = state.game;
  const rows = game?.ticket;
  $('ticket-info').replaceChildren(h('strong', { textContent: state.names[state.me] }),
    game?.scores[state.me] != null ? h('span', { textContent: `${game.scores[state.me]} pts` }) : '');
  ticket.hidden = !rows?.length;
  if (ticket.hidden) { ticket.dataset.key = ''; return; }
  const key = rows.flat().join();
  if (ticket.dataset.key !== key) {
    ticket.dataset.key = key;
    ticket.replaceChildren(...rows.flat().map(n => {
      if (!n) return h('span', { className: 'blank' });
      const cell = button(n, () => actions.mark(n, cell), 'cell');
      cell.dataset.number = n;
      return cell;
    }));
  }
  const marked = new Set(game.marked);
  for (const cell of ticket.querySelectorAll('.cell')) {
    const on = marked.has(Number(cell.dataset.number));
    cell.classList.toggle('marked', on);
    cell.setAttribute('aria-pressed', on);
  }
}

function renderPrizes(state, actions) {
  const game = state.game;
  $('prizes').replaceChildren(...(game?.prizes ?? []).map(p => {
    const ready = game.claimable.includes(p.prize);
    const el = button('', () => actions.claim(p.prize), `prize${ready ? ' ready' : ''}${p.winnerId ? ' won' : ''}`);
    el.disabled = !ready;
    el.append(h('strong', { textContent: PRIZE_NAMES[p.prize] }),
      h('span', { textContent: p.winnerId ? playerName(state, p.winnerId) : ready ? `Claim ${p.points} pts` : `${p.points} pts` }));
    return el;
  }));
}

export function shake(cell) {
  cell.animate([{ translate: '0' }, { translate: '-5px' }, { translate: '5px' }, { translate: '-3px' }, { translate: '0' }], 260);
}

/** Which of the shared sounds a message makes; null for the ones it leaves alone. */
export function soundFor(type, data, me) {
  switch (type) {
    case 'CallingStarted': return 'deal';
    case 'Marked': return data.claimable.length ? 'turn' : 'card';
    case 'PrizeWon': return data.playerId === me ? 'uno' : 'reverse';
    case 'TambolaOver': return data.winnerIds.includes(me) ? 'win' : 'lose';
    case 'ChatMessage': return data.playerId === me ? null : 'chat';
    default: return null;
  }
}
