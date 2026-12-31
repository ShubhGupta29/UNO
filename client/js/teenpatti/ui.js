// Draws Teen Patti: everyone around one table, the pot in the middle, my cards and choices below.

import { opponents, playerName } from '../state.js';
import { button, h, lobbyPanel, moving, renderChat, startRow, tick } from '../ui.js';
import { cardBack, cardFace } from './cards.js';
import { HAND_NAMES } from './state.js';

const $ = id => document.getElementById(id);
const STATUS = { BLIND: 'Blind', SEEN: 'Seen', PACKED: 'Packed', OUT: 'Out of chips' };
const CASH_NOTE = 'Bet your own money by hand and keep the pot in the middle of your real table. The app deals the cards and keeps the turns.';
const REASONS = {
  ALL_PACKED: 'Everyone else packed', SHOW: 'Won the show', ALL_IN: 'Best hand after the all in', POT_LIMIT: 'Best hand at the pot limit',
};

/** Where the others sit, clockwise from my left, as percentages across and down the table. */
const PLACES = {
  1: [[50, 0]],
  2: [[6, 12], [94, 12]],
  3: [[0, 50], [50, 0], [100, 50]],
  4: [[0, 76], [16, 0], [84, 0], [100, 76]],
  5: [[0, 88], [0, 20], [50, 0], [100, 20], [100, 88]],
};

const RANKING = [
  ['TRAIL', 'Three of a kind', [[14, 'SPADES'], [14, 'HEARTS'], [14, 'CLUBS']]],
  ['PURE_SEQUENCE', 'Three in a row, one suit', [[13, 'HEARTS'], [12, 'HEARTS'], [11, 'HEARTS']]],
  ['SEQUENCE', 'Three in a row', [[9, 'SPADES'], [8, 'DIAMONDS'], [7, 'CLUBS']]],
  ['COLOR', 'Three of one suit', [[13, 'CLUBS'], [9, 'CLUBS'], [4, 'CLUBS']]],
  ['PAIR', 'Two of a kind', [[10, 'HEARTS'], [10, 'SPADES'], [5, 'DIAMONDS']]],
  ['HIGH_CARD', 'None of these: highest card wins', [[14, 'DIAMONDS'], [9, 'SPADES'], [3, 'HEARTS']]],
];
$('tp-ranks').append(
  h('h2', { textContent: 'Which hand wins?' }),
  h('p', { className: 'muted', textContent: 'Best at the top.' }),
  h('ol', {}, ...RANKING.map(([type, meaning, cards]) => h('li', {},
    h('div', { className: 'tp-cards' }, ...cards.map(([rank, suit]) => cardFace({ rank, suit }))),
    h('div', {}, h('strong', { textContent: HAND_NAMES[type] }), h('span', { textContent: meaning }))))),
  h('p', { className: 'muted', textContent: 'A-K-Q is the best run, then A-2-3. Suits never break a tie.' }));

export function render(state, local, actions) {
  document.body.dataset.screen = 'room';
  document.body.dataset.color = '';
  $('feed').replaceChildren(...state.feed.map(text => h('li', { textContent: text })));
  renderPanel(state, local, actions);
  const { game } = state;
  $('tp-table').hidden = !game || !$('panel').hidden;
  $('tp-me').classList.toggle('playing', Boolean(game) && !game.over);
  if (game) {
    renderSeats(state);
    renderPot(state);
  }
  renderMe(state, local, actions);
  renderChat(state, local, actions);
  tick(state);
}

function renderPanel(state, local, actions) {
  const panel = $('panel');
  const over = state.game?.over;
  const waiting = state.lobby.status === 'WAITING';
  panel.hidden = !over && !waiting;
  if (over) {
    const names = over.winnerIds.map(id => playerName(state, id));
    const cash = state.game.cash;
    const totals = cash ? over.handsWon : over.chips;
    const ids = Object.keys(totals).sort((a, b) => totals[b] - totals[a]);
    panel.replaceChildren(
      h('h2', { textContent: cash ? 'That was the last hand' : names.length > 1 ? `${names.join(' and ')} finish level` : `${names[0]} ${names[0] === 'You' ? 'win' : 'wins'} the game` }),
      startRow(state, local, actions, 'Play again'),
      h('table', {}, h('tbody', {}, ...ids.map(id => h('tr', {},
        h('th', { textContent: playerName(state, id) }), h('td', { textContent: cash ? `${totals[id]} won` : `${totals[id]} chips` }))))));
  } else if (waiting) {
    panel.replaceChildren(...lobbyPanel(state, local, actions, state.lobby.computersAllowed === false && CASH_NOTE));
  } else {
    panel.replaceChildren();
  }
}

/** Replaces cards only when they change, so a deal or a flip is never cut short by another update. */
function setCards(holder, player, hand, order, blindLabel) {
  const cards = player.cards;
  const count = player.status === 'OUT' ? 0 : 3;
  const key = `${hand}:${count}:${cards ? cards.map(c => c.rank + c.suit).join() : ''}`;
  if (holder.dataset.key === key) return;
  const newHand = !holder.dataset.key?.startsWith(`${hand}:`);
  holder.dataset.key = key;
  holder.replaceChildren(...Array.from({ length: count }, (_, i) => cards ? cardFace(cards[i]) : cardBack()));
  if (blindLabel) holder.title = cards ? '' : blindLabel;
  if (!moving()) return;
  const pot = $('tp-pot').getBoundingClientRect();
  [...holder.children].forEach((card, i) => {
    if (!newHand) {
      card.animate([{ transform: 'rotateY(90deg)' }, { transform: 'none' }], { duration: 260, delay: i * 90, easing: 'ease-out', fill: 'backwards' });
      return;
    }
    const to = card.getBoundingClientRect();
    const x = pot.left + pot.width / 2 - to.left - to.width / 2;
    const y = pot.top + pot.height / 2 - to.top - to.height / 2;
    card.animate([{ transform: `translate(${x}px, ${y}px) rotate(-60deg) scale(.6)`, opacity: 0 }, { opacity: 1, offset: 0.2 }, { transform: 'none' }],
      { duration: 340, delay: (i * 6 + order) * 60, easing: 'cubic-bezier(.2,.8,.3,1)', fill: 'backwards' });
  });
}

function renderSeats(state) {
  const { game } = state;
  const list = $('tp-seats');
  const others = opponents(state).filter(p => game.players.some(q => q.playerId === p.playerId));
  const lineup = others.map(p => p.playerId).join();
  if (list.dataset.lineup !== lineup) {
    list.dataset.lineup = lineup;
    list.replaceChildren(...others.map((p, i) => {
      const [x, y] = PLACES[others.length][i];
      const el = h('li', { className: 'tp-seat' },
        h('div', { className: 'tp-name' }), h('div', { className: 'tp-cards' }), h('div', { className: 'tp-foot' }));
      Object.assign(el.style, { left: `${x}%`, top: `${y}%`, transform: `translate(-${x}%, -${y}%)` });
      el.dataset.player = p.playerId;
      return el;
    }));
  }
  others.forEach((p, i) => {
    const el = list.children[i];
    const player = game.players.find(q => q.playerId === p.playerId);
    const acting = (game.sideShow?.targetId ?? game.current) === p.playerId;
    const won = game.result?.winnerIds.includes(p.playerId);
    el.className = `tp-seat ${player.status.toLowerCase()}${acting ? ' active' : ''}${won ? ' won' : ''}${p.connected ? '' : ' away'}`;
    const clock = acting && h('span', { className: 'clock' });
    if (clock) clock.dataset.clock = '';
    const [name, cards, foot] = el.children;
    name.replaceChildren(h('strong', { textContent: p.name, title: p.computer ? `${p.name} is a computer player` : p.name }),
      game.dealerId === p.playerId ? h('span', { className: 'tp-dealer', textContent: 'D', title: 'Dealer' }) : '', clock || '');
    setCards(cards, player, game.hand, i + 1);
    foot.replaceChildren(h('b', { textContent: game.cash ? `${player.handsWon} won` : player.chips }),
      h('span', { textContent: p.away ? 'Away' : !p.connected ? 'Reconnecting' : player.handType ? HAND_NAMES[player.handType] : STATUS[player.status] }));
  });
}

function renderPot(state) {
  const { game } = state;
  const pot = $('tp-pot');
  if (!game.result && game.cash) {
    pot.replaceChildren(h('span', { textContent: 'Playing with cash' }), h('strong', { textContent: `Hand ${game.hand}` }),
      h('span', { textContent: 'Seen pays double what blind pays' }));
    return;
  }
  if (!game.result) {
    pot.replaceChildren(
      h('span', { textContent: `Pot, hand ${game.hand} of ${game.hands}` }),
      h('strong', { textContent: game.pot }),
      h('span', { textContent: `Blind pays ${game.stake}, seen pays ${game.stake * 2}` }));
    return;
  }
  const { winnerIds, pot: won, reason } = game.result;
  const names = winnerIds.map(id => playerName(state, id));
  const type = game.players.find(p => p.playerId === winnerIds[0])?.handType;
  const clock = h('b', { className: 'clock' });
  clock.dataset.clock = '';
  pot.replaceChildren(
    h('strong', { className: 'tp-winner', textContent: names.length > 1 ? `${names.join(' and ')} share ${game.cash ? 'the pot' : won}`
      : `${names[0]} ${names[0] === 'You' ? 'win' : 'wins'} ${game.cash ? 'the pot' : won}` }),
    h('span', { textContent: reason !== 'ALL_PACKED' && type ? `${REASONS[reason]}: ${HAND_NAMES[type]}` : REASONS[reason] }),
    game.cash ? h('span', { textContent: state.lobby.hostId === state.me ? 'Deal again when everyone is ready' : `${playerName(state, state.lobby.hostId)} deals the next hand` })
      : h('span', {}, game.hand < game.hands ? 'Next hand in ' : 'Results in ', clock));
}

function renderMe(state, local, actions) {
  const { game } = state;
  const me = game?.players.find(p => p.playerId === state.me);
  const live = Boolean(me) && !game.over && !game.result && (me.status === 'BLIND' || me.status === 'SEEN');
  const asked = live && game.sideShow?.targetId === state.me;
  const turn = live ? game.turn : null;
  $('tp-me').classList.toggle('active', Boolean(turn) || asked);
  $('tp-me').classList.toggle('packed', me?.status === 'PACKED');

  $('tp-info').replaceChildren(h('strong', { textContent: state.names[state.me] }),
    me ? h('span', {}, h('b', { textContent: game.cash ? me.handsWon : me.chips }), game.cash ? ' won' : ' chips') : '',
    me && game.dealerId === state.me ? h('span', { className: 'tp-dealer', textContent: 'D', title: 'You are the dealer' }) : '');

  const cards = $('tp-cards');
  if (me && !game.over) setCards(cards, me, game.hand, 0, 'Tap to see your cards');
  else { cards.replaceChildren(); cards.dataset.key = ''; }
  const canSee = live && me.status === 'BLIND';
  const see = () => actions.teenPatti('SeeCards');
  cards.classList.toggle('can-see', canSee);
  cards.onclick = canSee ? see : null; // a shortcut; the See cards button does the same for keyboards
  $('tp-hand').textContent = !me || game.over ? '' : me.handType ? HAND_NAMES[me.handType] : live ? 'Playing blind' : '';

  const act = (text, type, data, className = '') =>
    Object.assign(button(text, () => actions.teenPatti(type, data), className), { disabled: local.waiting });
  const deals = game?.cash && game.result && !game.over && state.lobby.hostId === state.me;
  const price = (text, amount) => game.cash ? text : `${text} ${amount}`;
  const verb = game?.cash ? 'I have paid' : me?.status === 'BLIND' ? 'Blind' : 'Chaal';
  $('tp-buttons').replaceChildren(...[
    asked && act('Accept', 'AnswerSideShow', { accept: true }),
    asked && act('Refuse', 'AnswerSideShow', { accept: false }, 'quiet'),
    turn && act(turn.allIn ? `All in ${turn.bet}` : price(verb, turn.bet), 'Bet', { raise: false }),
    turn?.raise != null && act(`Raise ${turn.raise}`, 'Bet', { raise: true }),
    turn?.show != null && act(price('Show', turn.show), 'Show', {}, 'quiet'),
    turn?.sideShow != null && act(price('Side show', turn.sideShow), 'AskSideShow', {}, 'quiet'),
    canSee && act('See cards', 'SeeCards', {}, 'quiet'),
    turn && act('Pack', 'Pack', {}, 'quiet'),
    deals && act('Deal next hand', 'DealNextHand'),
    deals && act('End game', 'EndGame', {}, 'quiet'),
  ].filter(Boolean));

  const clock = h('b', { className: 'clock' });
  clock.dataset.clock = '';
  const prompt = asked ? [`${playerName(state, game.sideShow.playerId)} wants to compare cards with you `, clock]
    : turn?.allIn ? ['You are short of chips. Go all in or pack ', clock]
    : turn ? [game.cash ? 'Your turn. Put your money in '  : 'Your turn ', clock]
    : !me || game.over || game.result ? []
    : me.status === 'PACKED' ? ['You packed this hand']
    : me.status === 'OUT' ? ['You are out of chips']
    : game.sideShow ? [`Waiting for ${playerName(state, game.sideShow.targetId)} to answer`]
    : [`${playerName(state, game.current)} to play`];
  $('tp-prompt').replaceChildren(...prompt);
}

/** Chips slide to the pot on a bet and from it to the winner. Runs after the new state is drawn. */
export function motionFor(state, type, data) {
  if (!moving()) return null;
  const placeOf = id => id === state.me ? $('tp-info') : document.querySelector(`.tp-seat[data-player="${id}"]`);
  if (['BetPlaced', 'ShowCalled', 'SideShowAsked'].includes(type)) return () => slideChips(placeOf(data.playerId), $('tp-pot'));
  if (type === 'HandOver') return () => data.result.winnerIds.forEach(id => slideChips($('tp-pot'), placeOf(id), 7));
  return null;
}

function slideChips(from, to, count = 3) {
  const a = from?.getBoundingClientRect();
  const b = to?.getBoundingClientRect();
  if (!a?.width || !b?.width) return;
  const at = (r, i) => `translate(${r.left + r.width / 2 + (i % 3 - 1) * 9}px, ${r.top + r.height / 2 - i * 4}px)`;
  for (let i = 0; i < count; i++) {
    const chip = h('i', { className: 'tp-chip' });
    document.body.append(chip);
    chip.animate([{ transform: at(a, i) }, { transform: at(b, i), opacity: 1, offset: 0.85 }, { transform: at(b, i), opacity: 0 }],
      { duration: 480, delay: i * 45, easing: 'cubic-bezier(.3,.7,.3,1)', fill: 'both' });
    setTimeout(() => chip.remove(), 540 + i * 45);
  }
}

/** Which of the shared sounds a message makes; null for the ones it leaves alone. */
export function soundFor(type, data, me) {
  switch (type) {
    case 'HandDealt': return 'deal';
    case 'CardsSeen': return data.playerId === me ? 'draw' : null;
    case 'BetPlaced': return data.allIn ? 'wild' : 'chip';
    case 'PlayerPacked': return 'card';
    case 'SideShowAsked': return data.targetId === me ? 'turn' : 'chip';
    case 'ShowCalled': return 'uno';
    case 'HandOver': return data.result.winnerIds.includes(me) ? 'win' : null;
    case 'TeenPattiOver': return data.winnerIds.includes(me) ? 'win' : 'lose';
    case 'ChatMessage': return data.playerId === me ? null : 'chat';
    default: return null;
  }
}
