// Draws the state. Reads it, never changes it; everything the player does goes out through `actions`.

import { cardBack, cardFace } from './cards.js';
import { cardName, colorName, conversationOf, opponents, ordinal, playerName, seating } from './state.js';

const $ = id => document.getElementById(id);
const COLORS = ['RED', 'YELLOW', 'GREEN', 'BLUE'];
const ORDER = ['ZERO', 'ONE', 'TWO', 'THREE', 'FOUR', 'FIVE', 'SIX', 'SEVEN', 'EIGHT', 'NINE', 'SKIP', 'REVERSE', 'DRAW_TWO', 'WILD', 'WILD_DRAW_FOUR'];

/** Builds an element. Text always goes in as text, so names and chat can never inject HTML. */
export function h(tag, props = {}, ...children) {
  const el = Object.assign(document.createElement(tag), props);
  el.append(...children.filter(c => c != null && c !== false));
  return el;
}

export const button = (text, onclick, className = 'small') => h('button', { type: 'button', textContent: text, onclick, className });

export function render(state, local, actions) {
  document.body.dataset.screen = state.lobby ? 'room' : 'home';
  if (!state.lobby) return;
  document.body.dataset.color = state.game?.phase && state.game.phase !== 'GAME_OVER' ? state.game.color ?? '' : '';
  renderPlayers(state, actions);
  renderDirection(state.game);
  renderTable(state, local, actions);
  renderPanel(state, local, actions);
  renderChat(state, local, actions);
  renderMe(state, local, actions);
  tick(state);
}

/** Runs several times a second for the countdowns, without rebuilding anything. Returns the seconds left. */
export function tick(state) {
  const seconds = state.game?.deadline ? Math.max(0, Math.ceil((state.game.deadline - Date.now()) / 1000)) : null;
  for (const el of document.querySelectorAll('[data-clock]')) {
    el.textContent = seconds == null ? '' : `${seconds}s`;
    el.classList.toggle('hurry', seconds != null && seconds <= 5 && Boolean(state.game.current));
  }
  return seconds;
}

function renderPlayers(state, actions) {
  const game = state.game;
  $('players').dataset.count = state.lobby.players.length - 1;
  $('players').replaceChildren(...opponents(state).map((p, seat) => {
    const id = p.playerId;
    const count = game?.counts[id];
    const active = game?.current === id;
    const fan = h('div', { className: 'fan' });
    const place = game?.places.indexOf(id) + 1; // NaN or 0 when there is none
    if (place) {
      fan.append(h('b', { className: 'place', textContent: ordinal(place) }));
    } else if (count != null) {
      for (let i = 0; i < Math.min(count, 7); i++) {
        const back = cardBack();
        fan.append(back);
        const lands = dealStart + dealDelay(state, i, seat + 1) + FLIGHT_MS - performance.now();
        if (lands > 0) back.animate([{ opacity: 0 }, { opacity: 0 }], lands); // still on its way from the deck
      }
      fan.append(h('b', { textContent: count, title: `${count} cards` }));
    }
    const status = p.away ? 'away' : !p.connected ? 'reconnecting' : place ? '' : game?.positions && game.phase ? '' : id === state.lobby.hostId && !game?.phase ? 'host'
      : p.computer && !game?.phase ? 'computer'
      : game?.scores[id] != null ? `${game.scores[id]} pts` : '';
    const tile = h('li', { className: `player${active ? ' active' : ''}${p.connected ? '' : ' away'}` },
      h('div', { className: 'player-name' }, h('strong', { textContent: p.name, title: p.name }), active && h('span', { className: 'clock' })),
      fan,
      h('div', { className: 'player-foot' }, h('span', { textContent: status }),
        game?.catchable === id
          ? button('Catch!', () => actions.catchUno(id), 'small catch')
          : p.computer ? game?.phase && h('span', { textContent: 'computer' })
          : button('Message', () => actions.openChat(id), 'link')));
    if (active) tile.querySelector('.clock').dataset.clock = '';
    tile.dataset.player = id;
    return tile;
  }));
}

function renderDirection(game) {
  $('direction').textContent = !game?.current ? '' : game.direction === 1 ? 'Play moves this way \u2192' : '\u2190 Play moves this way';
}

function renderTable(state, local, actions) {
  const game = state.game;
  const playing = Boolean(game?.topCard);
  $('mat').hidden = !playing || Boolean(panelKind(state));
  $('feed').replaceChildren(...state.feed.map(text => h('li', { textContent: text })));
  if (!playing) return;
  const discard = $('discard');
  const key = `${game.round}:${game.topCard.id}:${game.color}`;
  if (discard.dataset.key !== key) {
    discard.dataset.key = key;
    // The previous card stays underneath, to be seen while the new one is still in flight.
    const under = discard.dataset.round === String(game.round) ? [...discard.children].slice(-1) : [];
    discard.dataset.round = game.round;
    discard.replaceChildren(...under, cardFace(game.topCard, game.topCard.color ?? game.color));
  }
  discard.setAttribute('aria-label', cardName(game.topCard));
  $('color-name').textContent = game.color ? `Match ${colorName(game.color)}` : 'Color not chosen';
  const canDraw = Boolean(game.turn?.canDraw) && !local.waiting;
  const mustDraw = canDraw && game.turn.playable.length === 0;
  const deck = $('deck');
  if (!deck.firstChild) deck.append(cardBack());
  deck.disabled = !canDraw;
  deck.classList.toggle('hint', mustDraw);
  deck.onclick = actions.draw;
  $('deck-label').textContent = canDraw ? 'Pick a card' : 'Deck';
}

const panelKind = ({ lobby, game }) =>
  game?.winner ? 'winner' : game?.result ? 'round' : game?.phase === 'ROUND_OVER' ? 'pause' : lobby.status === 'WAITING' ? 'waiting' : null;

/** What the host needs to start, or who everyone else is waiting for. */
export function startRow(state, local, actions, label) {
  const { lobby } = state;
  if (lobby.hostId !== state.me) return h('p', { textContent: `Waiting for ${playerName(state, lobby.hostId)} to start` });
  const { least, seats, computers, missing } = seating(lobby, local.seats);
  if (lobby.computersAllowed === false) {
    return missing ? h('p', { className: 'muted', textContent: `Waiting for ${missing} more to join` })
      : button(label, () => actions.start(), '');
  }
  const size = h('select', { id: 'seats', onchange: e => actions.setSeats(Number(e.target.value)) });
  for (let n = least; n <= lobby.maxPlayers; n++) size.append(h('option', { value: n, textContent: n - 1, selected: n === seats }));
  return h('div', { className: 'start' },
    h('label', {}, 'How many other players?', size),
    h('div', { className: 'row' },
      computers > 0 && button(`${label} with ${computers} computer player${computers > 1 ? 's' : ''}`, () => actions.start(seats), ''),
      !missing && button(computers > 0 ? `${label} without computers` : label, () => actions.start(), computers > 0 ? 'quiet' : '')),
    missing > 0 && h('p', { className: 'muted', textContent: `Or wait for ${missing} more to join and play without computers.` }));
}

/** The waiting room, the same for every game. */
export const lobbyPanel = (state, local, actions, note) => [
  h('h2', { textContent: 'Waiting to start' }),
  h('div', { className: 'row' }, button('Copy invite link', actions.copyInvite, 'quiet small'),
    h('span', { textContent: `${seating(state.lobby).people} of ${state.lobby.maxPlayers} seated` })),
  // Only people at this table, so say who has come.
  state.lobby.computersAllowed === false ? h('p', {}, h('strong', { textContent: state.lobby.players.map(p => p.name).join(', ') })) : '',
  note && h('p', { className: 'muted', textContent: note }) || '',
  startRow(state, local, actions, 'Start game')];

function renderPanel(state, local, actions) {
  const kind = panelKind(state);
  const panel = $('panel');
  panel.hidden = !kind;
  if (!kind) return panel.replaceChildren();
  const { game } = state;

  if (kind === 'waiting') {
    panel.replaceChildren(...lobbyPanel(state, local, actions));
  } else if (kind === 'pause') {
    panel.replaceChildren(h('h2', { textContent: 'Next round soon' }), clock());
  } else if (kind === 'winner' && game.positions) {
    const mine = game.places.indexOf(state.me) + 1;
    panel.replaceChildren(
      h('h2', { textContent: mine > 1 ? `You finished ${ordinal(mine)}` : `${playerName(state, game.winner)} ${mine ? 'win' : 'wins'} the game` }),
      startRow(state, local, actions, 'Play again'),
      h('ol', { className: 'podium' }, ...game.places.map((id, i) => h('li', { className: id === state.me ? 'mine' : '' },
        h('b', { textContent: ordinal(i + 1) }), h('span', { textContent: playerName(state, id) })))));
  } else {
    const winner = kind === 'winner' ? game.winner : game.result.winnerId;
    const verb = winner === state.me ? 'win' : 'wins';
    const ids = Object.keys(game.scores).sort((a, b) => game.scores[b] - game.scores[a]);
    panel.replaceChildren(
      h('h2', { textContent: `${playerName(state, winner)} ${verb} the ${kind === 'winner' ? 'game' : 'round'}` }),
      game.result && h('p', { textContent: `${game.result.points} points from the cards left over` }) || '',
      // Above the scores, so a long table never pushes it out of sight.
      kind === 'winner' ? startRow(state, local, actions, 'Play again') : h('p', {}, 'Next round in ', clock()),
      h('table', {}, h('tbody', {}, ...ids.map(id => {
        const left = h('td', { className: 'leftover' });
        for (const c of game.result?.hands[id] ?? []) left.append(cardFace(c));
        return h('tr', {}, h('th', { textContent: playerName(state, id) }), left, h('td', { textContent: game.scores[id] }));
      }))));
  }
}

function clock() {
  const el = h('span', { className: 'clock' });
  el.dataset.clock = '';
  return el;
}

export function renderChat(state, local, actions) {
  const total = Object.values(state.unread).reduce((a, b) => a + b, 0);
  $('chat-badge').hidden = !total;
  $('chat-badge').textContent = total;
  $('chat').classList.toggle('open', local.chatOpen);
  $('chat-toggle').setAttribute('aria-expanded', local.chatOpen);

  const tab = (id, label) => {
    const unread = state.unread[id ?? 'all'];
    const el = h('button', { type: 'button', onclick: () => actions.openChat(id) }, label,
      unread > 0 && h('span', { className: 'badge', textContent: unread }));
    el.setAttribute('role', 'tab');
    el.setAttribute('aria-selected', state.chatWith === id);
    return el;
  };
  $('chat-tabs').replaceChildren(tab(null, 'Everyone'), ...opponents(state).filter(p => !p.computer).map(p => tab(p.playerId, p.name)));

  const log = $('chat-log');
  const messages = state.chat.filter(m => conversationOf(state, m) === state.chatWith);
  const key = `${state.chatWith}:${messages.length}:${messages.at(-1)?.sentAt}`;
  const withName = state.chatWith && playerName(state, state.chatWith);
  if (log.dataset.key !== key) {
    log.dataset.key = key;
    log.replaceChildren(...messages.map(m => h('li', { className: m.playerId === state.me ? 'mine' : '' },
      h('b', { textContent: m.playerId === state.me ? 'You' : m.name }), h('span', { textContent: m.text }))));
    if (!messages.length) {
      log.append(h('li', { className: 'empty', textContent: withName ? `Only you and ${withName} can read this.` : 'Say hello to the table.' }));
    }
    log.scrollTop = log.scrollHeight;
  }
  $('chat-text').placeholder = withName ? `Private to ${withName}` : 'Message everyone';
}

function renderMe(state, local, actions) {
  const game = state.game;
  const turn = local.waiting ? null : game?.turn;
  const mine = game?.current === state.me;
  document.querySelector('.me').classList.toggle('active', mine);

  const place = game?.places.indexOf(state.me) + 1;
  const score = game?.positions ? null : game?.scores[state.me];
  $('me-info').replaceChildren(
    h('strong', { textContent: state.names[state.me] }),
    place ? h('span', { textContent: `finished ${ordinal(place)}` }) : score != null && h('span', { textContent: `${score} pts` }) || '',
    mine ? clock() : '');

  renderPrompt(state, local, turn, actions);
  renderHand(state, local, turn, actions);

  const forgot = game?.catchable === state.me;
  const canArm = Boolean(turn) && game.hand.length === 2 && turn.playable.length > 0;
  const uno = $('uno');
  uno.disabled = !(forgot || canArm);
  uno.classList.toggle('armed', canArm && local.unoArmed);
  uno.setAttribute('aria-pressed', canArm && local.unoArmed);
  uno.onclick = forgot ? actions.callUno : actions.armUno;
}

function renderPrompt(state, local, turn, actions) {
  const prompt = $('prompt');
  const swatches = pick => h('div', { className: 'swatches' }, ...COLORS.map(c => {
    const el = button(colorName(c), () => pick(c), `swatch c-${c}`);
    return el;
  }));
  if (!state.game?.phase || panelKind(state)) prompt.replaceChildren();
  else if (local.wildCard != null && turn) {
    prompt.replaceChildren(h('span', { textContent: 'Pick a color' }), swatches(actions.playWild), button('Cancel', actions.cancelWild, 'quiet small'));
  } else if (state.game.places.includes(state.me)) {
    prompt.replaceChildren(h('span', { className: 'muted', textContent: 'You are out of cards. The others play on for the next places' }));
  } else if (!turn) {
    prompt.replaceChildren(h('span', { className: 'muted', textContent: state.game.current && state.game.current !== state.me ? `${playerName(state, state.game.current)} to play` : '' }));
  } else if (turn.phase === 'CHOOSE_COLOR') {
    prompt.replaceChildren(h('span', { textContent: 'You start. Pick a color' }), swatches(actions.chooseColor));
  } else if (turn.phase === 'RESPOND_DRAW_FOUR') {
    prompt.replaceChildren(h('span', { textContent: 'Wild Draw Four! Think it was a bluff?' }),
      button('Take 4', () => actions.respond(false)), button('Challenge (6 if wrong)', () => actions.respond(true), 'quiet small'));
  } else if (turn.phase === 'PLAY_DRAWN') {
    prompt.replaceChildren(h('span', { textContent: 'You drew a match. Play it, or' }), button('Keep it', actions.pass));
  } else {
    prompt.replaceChildren(h('strong', { textContent: turn.playable.length ? 'Your turn' : 'No matching card. Pick one from the deck' }));
  }
}

/** Cards keep their elements between renders, so focus and hover survive. */
function renderHand(state, local, turn, actions) {
  const hand = $('hand');
  const cards = [...(state.game?.hand ?? [])].sort((a, b) =>
    (a.color ? COLORS.indexOf(a.color) : 9) - (b.color ? COLORS.indexOf(b.color) : 9) || ORDER.indexOf(a.value) - ORDER.indexOf(b.value) || a.id - b.id);
  const existing = new Map([...hand.children].map(el => [Number(el.dataset.card), el]));
  const wanted = cards.map(card => {
    const el = existing.get(card.id) ?? h('button', { type: 'button', className: 'hand-card' }, cardFace(card));
    el.dataset.card = card.id;
    const playable = Boolean(turn?.playable.includes(card.id));
    el.className = `hand-card${playable ? ' playable' : ''}${local.wildCard === card.id ? ' chosen' : ''}`;
    el.setAttribute('aria-label', cardName(card));
    el.setAttribute('aria-disabled', !playable);
    el.onclick = () => playable && actions.play(card);
    return el;
  });
  if (wanted.length !== hand.children.length || wanted.some((el, i) => hand.children[i] !== el)) {
    const focused = document.activeElement;
    const before = new Map([...hand.children].map(el => [el, el.offsetLeft - hand.scrollLeft]));
    hand.replaceChildren(...wanted);
    if (hand.contains(focused)) focused.focus();
    fitHand();
    if (moving()) settleHand(hand, before, state.game?.drawn ?? []);
  }
}

/** Overlaps the cards just enough to fit; past a readable minimum the hand scrolls instead. */
export function fitHand() {
  const hand = $('hand');
  const n = hand.children.length;
  if (n < 2) return;
  const width = hand.firstChild.offsetWidth;
  const room = hand.clientWidth - 24;
  const step = Math.max(26, Math.min(width + 6, (room - width) / (n - 1)));
  hand.style.setProperty('--overlap', `${step - width}px`);
}

// ---- motion ----

const FLIGHT_MS = 280;
const calm = matchMedia('(prefers-reduced-motion: reduce)');
export const moving = () => !calm.matches && !document.hidden;
const EASE = 'cubic-bezier(.2,.8,.3,1)';
let dealStart = -Infinity;
const DEAL_MS = 1100; // the whole deal, however many players; the first turn is already running

/** Slides a hand card in from the deck. Uses translate, because transform already lifts playable cards. */
function fromDeck(el, delay = 0) {
  const deck = $('deck').getBoundingClientRect();
  const to = el.getBoundingClientRect();
  if (!deck.width) return;
  el.animate([{ translate: `${deck.left - to.left}px ${deck.top - to.top}px`, rotate: '-12deg', opacity: 0 }, { opacity: 1, offset: 0.15 }, { translate: '0 0', rotate: '0deg' }],
    { duration: FLIGHT_MS + 80, delay, easing: EASE, fill: 'backwards' });
}

/** Cards that stay glide to close or open gaps; cards just drawn come from the deck. */
function settleHand(hand, before, drawn) {
  let arrivals = 0;
  for (const el of hand.children) {
    if (before.has(el)) {
      const shift = before.get(el) - (el.offsetLeft - hand.scrollLeft);
      if (shift) el.animate([{ translate: `${shift}px 0` }, { translate: '0 0' }], { duration: 220, easing: EASE });
    } else if (drawn.includes(Number(el.dataset.card))) {
      fromDeck(el, 90 * arrivals++);
    }
  }
}

/** One card at a time round the table. seat 0 is me, then everyone in playing order. */
const dealDelay = (state, card, seat) => {
  const seats = state.lobby.players.length;
  return (card * seats + seat) * DEAL_MS / (7 * seats);
};

function dealToOthers(state) {
  opponents(state).forEach((p, i) => {
    const fan = placeOf(state, p.playerId);
    const deck = $('deck').getBoundingClientRect();
    if (!fan || !deck.width) return;
    [...fan.querySelectorAll('.card')].forEach((card, n) => {
      const to = card.getBoundingClientRect();
      if (!to.width) return; // small screens show one card and the count
      const ghost = h('div', { className: 'ghost' }, cardBack());
      ghost.style.width = `${to.width}px`;
      document.body.append(ghost);
      const delay = dealDelay(state, n, i + 1);
      const at = (r, scale) => `translate(${r.left + (r.width - to.width) / 2}px, ${r.top + (r.height - to.height) / 2}px) scale(${scale})`;
      ghost.animate([{ transform: at(deck, deck.width / to.width) }, { transform: at(to, 1) }], { duration: FLIGHT_MS, delay, easing: EASE, fill: 'forwards' });
      ghost.style.opacity = 0; // waits out of sight; the deck is what you see until it leaves
      setTimeout(() => { ghost.style.opacity = 1; }, delay);
      setTimeout(() => ghost.remove(), delay + FLIGHT_MS);
    });
  });
  $('discard').lastElementChild?.animate([{ transform: 'rotateY(90deg)', opacity: 0 }, { transform: 'rotateY(90deg)', opacity: 1, offset: 0.01 }, { transform: 'none' }],
    { duration: 260, delay: DEAL_MS, easing: 'ease-out', fill: 'backwards' });
}

/** A short callout over the table. */
export function splash(text) {
  const el = h('div', { className: 'splash', textContent: text });
  $('table').append(el);
  setTimeout(() => el.remove(), 1300);
}

/** The four card shapes burst from the table when you win a round. */
export function celebrate() {
  if (!moving()) return;
  const box = $('table').getBoundingClientRect();
  for (let i = 0; i < 28; i++) {
    const bit = h('i', { className: `bit bit-${COLORS[i % 4]}` });
    document.body.append(bit);
    const x = box.left + box.width / 2;
    const y = box.top + box.height / 2;
    const angle = i / 28 * Math.PI * 2;
    const reach = 150 + Math.random() * 190;
    const dx = Math.cos(angle) * reach;
    const dy = Math.sin(angle) * reach * 0.7;
    bit.animate([
      { transform: `translate(${x}px, ${y}px) scale(.3)`, opacity: 1 },
      { transform: `translate(${x + dx}px, ${y + dy - 40}px) rotate(200deg)`, opacity: 1, offset: 0.55, easing: 'ease-in' },
      { transform: `translate(${x + dx * 1.15}px, ${y + dy + 130}px) rotate(420deg)`, opacity: 0 },
    ], { duration: 1500, easing: 'ease-out', fill: 'forwards' });
    setTimeout(() => bit.remove(), 1500);
  }
}

const placeOf = (state, id) => id === state.me ? $('hand') : document.querySelector(`[data-player="${CSS.escape(id)}"] .fan`);

/** Remembers where a card starts before the screen changes; call the result afterwards to fly it. */
export function motionFor(state, type, data) {
  if (!moving()) return null;
  if (type === 'RoundStarted') {
    dealStart = performance.now();
    return () => dealToOthers(state);
  }
  if (type === 'Hand' && state.game?.hand.length === 0 && !data.drawn.length) {
    return () => [...$('hand').children].forEach((el, i) => fromDeck(el, dealDelay(state, i, 0)));
  }
  if (type !== 'CardPlayed' && type !== 'CardsDrawn') return null;
  if (type === 'CardsDrawn' && data.playerId === state.me) return null; // the real cards fly, see settleHand
  const played = type === 'CardPlayed';
  const from = played
    ? (data.playerId === state.me && document.querySelector(`[data-card="${data.card.id}"]`) || placeOf(state, data.playerId))
    : $('deck');
  const start = from?.getBoundingClientRect();
  if (!start?.width) return null;
  return () => {
    const target = played ? $('discard') : placeOf(state, data.playerId);
    const end = target?.getBoundingClientRect();
    if (!end?.width) return;
    const face = played ? cardFace(data.card, data.color) : cardBack();
    const ghost = h('div', { className: 'ghost' }, face);
    document.body.append(ghost);
    const size = $('discard').offsetWidth || 90;
    ghost.style.width = `${size}px`;
    const at = (r, scale, turn) => `translate(${r.left + r.width / 2 - size / 2}px, ${r.top + r.height / 2 - size * 0.75}px) scale(${scale}) rotate(${turn}deg)`;
    ghost.animate([{ transform: at(start, played ? 0.7 : 1, played ? -14 : 0) }, { transform: at(end, played ? 1 : 0.5, 0) }],
      { duration: FLIGHT_MS, easing: EASE, fill: 'forwards' });
    const landing = played ? target.lastElementChild : null;
    if (landing) landing.style.visibility = 'hidden';
    setTimeout(() => { // not the animation's own end, which never comes while the tab is in the background
      if (landing) landing.style.visibility = '';
      ghost.remove();
    }, FLIGHT_MS);
  };
}

let toastTimer;
export function toast(text, sticky = false) {
  const el = $('toast');
  clearTimeout(toastTimer);
  el.textContent = text ?? '';
  el.hidden = !text;
  if (text && !sticky) toastTimer = setTimeout(() => { el.hidden = true; }, 3500);
}
