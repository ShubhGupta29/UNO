// Wires the socket, the state and the screen together.

import { cardFace } from './cards.js';
import { connect } from './net.js';
import { apply, newState, ordinal, playerName } from './state.js';
import { isMuted, play, soundFor, toggleMute, unlockOnFirstGesture } from './sound.js';
import * as tambola from './tambola/ui.js';
import { apply as applyTambola, PRIZE_NAMES } from './tambola/state.js';
import { callNumber, hush } from './tambola/voice.js';
import * as liar from './liar/ui.js';
import { apply as applyLiar } from './liar/state.js';
import * as teenpatti from './teenpatti/ui.js';
import { apply as applyTeenPatti } from './teenpatti/state.js';
import { cardFace as playingCard } from './teenpatti/cards.js';
import { celebrate, fitHand, h, motionFor, render, splash, tick, toast } from './ui.js';

const $ = id => document.getElementById(id);
const TOKEN = 'uno.session'; // per tab, so two tabs can be two players
const NAME = 'uno.name';
const SEATS = 'uno.seats'; // recent seats in this browser, so the table code and name can win one back

const state = newState();
/** Things only this screen cares about; the server never sees them. */
const local = { waiting: false, wildCard: null, unoArmed: false, chatOpen: false, seats: null, rejoin: null, pick: null };

/** Chat has room beside the table on wide screens; elsewhere it is a drawer. The same rule as in style.css. */
const roomy = matchMedia('(min-width: 1001px) and (min-height: 641px)');
local.chatOpen = roomy.matches;
roomy.addEventListener('change', () => { local.chatOpen = roomy.matches; if (state.lobby) update(); });

/** What each game brings: its reducer, its screen, its sounds, and anything extra a message sets off. */
const GAMES = {
  uno: {
    name: 'UNO', apply, render, soundFor, motionFor,
    after(type, data) {
      if (type === 'UnoCalled') splash(`${playerName(state, data.playerId)}: UNO!`);
      if (type === 'UnoCaught') splash(`${playerName(state, data.playerId)} got caught!`);
      if (type === 'PlayerFinished') {
        splash(`${playerName(state, data.playerId)}: ${ordinal(data.place)} place!`);
        if (data.playerId === state.me) celebrate();
      }
      if (type === 'RoundOver' && data.winnerId === state.me) celebrate();
    },
  },
  tambola: {
    name: 'Tambola', apply: applyTambola, render: tambola.render, soundFor: tambola.soundFor, motionFor: () => null,
    after(type, data) {
      if (type === 'NumberCalled' && !isMuted()) callNumber(data.number);
      if (type === 'PrizeWon') splash(`${playerName(state, data.playerId)}: ${PRIZE_NAMES[data.prize]}!`);
      if (type === 'TambolaOver' && data.winnerIds.includes(state.me)) celebrate();
      if (type === 'LobbyLeft') hush();
    },
  },
  teenpatti: {
    name: 'Teen Patti', apply: applyTeenPatti, render: teenpatti.render, motionFor: teenpatti.motionFor,
    soundFor: (type, data, me) => type === 'Table' ? state.game.turnBegan && 'turn' : teenpatti.soundFor(type, data, me),
    after(type, data) {
      if (type === 'Table' || type === 'TeenPattiOver') local.waiting = false;
      if (type === 'ShowCalled') splash(`${playerName(state, data.playerId)}: Show!`);
      if (type === 'BetPlaced' && data.allIn) splash(`${playerName(state, data.playerId)}: All in!`);
      if (type === 'HandOver' && data.result.winnerIds.includes(state.me)) celebrate();
    },
  },
  liar: {
    name: 'Liar', apply: applyLiar, render: liar.render, motionFor: () => null,
    soundFor: (type, data, me) => type === 'Table' ? state.game.turnBegan && 'turn' : liar.soundFor(type, data, me),
    after(type, data) {
      if (type === 'Table' || type === 'LiarOver') local.waiting = false;
      if (type === 'RoundBegan') { local.pick = null; $('clue').value = ''; }
      if (type === 'ClueGiven' && data.playerId === state.me) $('clue').value = '';
      if (type === 'RoundBegan' || type === 'VotingBegan' || type === 'LiarRevealed') $('liar').scrollTop = 0;
      if (type === 'VotingBegan') splash('Time to vote!');
      if (type === 'LobbyUpdated' && data.playerId === local.pick && data.event === 'LEFT') local.pick = null;
      if (type === 'LiarRevealed' && liar.soundFor(type, data, state.me) === 'win') celebrate();
    },
  },
};
const gameOf = lobby => GAMES[lobby?.gameId] ?? GAMES.uno;

let queued = false;
let motions = [];
function update() {
  if (queued) return;
  queued = true;
  queueMicrotask(() => {
    queued = false;
    document.body.dataset.game = state.lobby?.gameId ?? chosenGame();
    if (state.lobby) {
      $('game-name').textContent = gameOf(state.lobby).name;
      $('table-code').replaceChildren(h('span', { textContent: 'Table code' }), h('strong', { textContent: state.lobby.lobbyCode }));
    }
    $('rejoin').hidden = !local.rejoin;
    if (local.rejoin) $('rejoin-text').textContent = `You left table ${local.rejoin.code}. Your seat is kept for a few minutes.`;
    gameOf(state.lobby).render(state, local, actions);
    motions.splice(0).forEach(run => run());
  });
}

const savedSeats = () => { try { return JSON.parse(localStorage.getItem(SEATS)) ?? []; } catch { return []; } };
const sameSeat = (code, name) => s => s.code === code && s.name.toLowerCase() === name.toLowerCase();

function saveSeat(code, name, token) {
  const others = savedSeats().filter(s => !sameSeat(code, name)(s));
  localStorage.setItem(SEATS, JSON.stringify([...others, ...token ? [{ code, name, token }] : []].slice(-10)));
}

/** Set while asking for an old seat back; if it is gone, join as someone new instead. */
let joining = null;

function join(code, playerName) {
  const seat = savedSeats().find(sameSeat(code, playerName));
  joining = seat ? { lobbyCode: code, playerName } : null;
  return seat ? net.send('Reconnect', { sessionToken: seat.token }) : net.send('JoinLobby', { lobbyCode: code, playerName });
}

const net = connect({
  onOpen() {
    toast(null);
    const token = sessionStorage.getItem(TOKEN);
    if (token) net.send('Reconnect', { sessionToken: token });
  },
  onMessage(type, data) {
    if (type === 'Pong') return;
    if (type === 'Error') return onError(data);
    if (type === 'LobbyJoined') {
      sessionStorage.setItem(TOKEN, data.sessionToken);
      const { lobbyCode, players } = data.lobby;
      saveSeat(lobbyCode, players.find(p => p.playerId === data.playerId).name, data.sessionToken);
      joining = local.rejoin = null;
    }
    if (type === 'LobbyLeft') {
      sessionStorage.removeItem(TOKEN);
      Object.assign(local, { seats: null, waiting: false, wildCard: null, unoArmed: false });
      const name = state.names[state.me];
      if (data.seatKept) {
        local.rejoin = { code: data.lobbyCode, name };
        $('code').value = data.lobbyCode;
        $('name').value = name;
      } else {
        saveSeat(data.lobbyCode, name, null);
      }
    }
    if (type === 'TurnStarted') Object.assign(local, { waiting: false, wildCard: null, unoArmed: false });
    const game = gameOf(data.lobby ?? state.lobby);
    const motion = game.motionFor(state, type, data);
    if (motion) motions.push(motion);
    state.chatHidden = !$('chat').getClientRects().length; // a closed drawer on small screens
    game.apply(state, type, data);
    if (type === 'State') local.waiting = false;
    play(game.soundFor(type, data, state.me));
    game.after(type, data);
    update();
  },
  onDown() {
    toast('Connection lost. Trying again', true);
  },
  onReplaced() {
    toast('This seat is open in another tab. Refresh to play here instead.', true);
  },
});

function onError({ code, message }) {
  local.waiting = false;
  if (!state.lobby) local.rejoin = null; // that seat or table is gone
  if (code === 'SESSION_EXPIRED' && joining) {
    const wanted = joining;
    joining = null;
    saveSeat(wanted.lobbyCode, wanted.playerName, null);
    net.send('JoinLobby', wanted);
    return;
  }
  if (code === 'SESSION_EXPIRED') {
    sessionStorage.removeItem(TOKEN);
    Object.assign(state, newState());
  }
  toast(message);
  update();
}

/** Sends a move and locks the hand until the server answers, so a double click cannot play twice. */
function move(type, data) {
  if (local.waiting) return;
  if (!net.send(type, data)) return;
  local.waiting = true;
  local.wildCard = null;
  update();
}

const actions = {
  play(card) {
    if (card.color) return move('PlayCard', { cardId: card.id, callUno: local.unoArmed });
    local.wildCard = card.id;
    update();
  },
  playWild(color) { move('PlayCard', { cardId: local.wildCard, chosenColor: color, callUno: local.unoArmed }); },
  cancelWild() { local.wildCard = null; update(); },
  chooseColor(color) { move('ChooseColor', { color }); },
  draw() { move('DrawCard'); },
  pass() { move('PassTurn'); },
  respond(challenge) { move('RespondDrawFour', { challenge }); },
  armUno() { local.unoArmed = !local.unoArmed; update(); },
  callUno() { net.send('CallUno'); },
  catchUno(playerId) { net.send('CatchUno', { playerId }); },
  mark(number, cell) {
    if (state.game.marked.includes(number)) return;
    if (state.game.called.includes(number)) return net.send('MarkNumber', { number });
    tambola.shake(cell);
    toast(`${number} has not been called yet`);
  },
  /** Any Teen Patti move; the buttons know which. */
  teenPatti(type, data = {}) { move(type, data); },
  liar(type, data = {}) { move(type, data); },
  pickLiar(id) {
    local.pick = id;
    update();
    queueMicrotask(() => document.querySelector(`[data-pick="${CSS.escape(id)}"]`)?.focus()); // the tile was just rebuilt
  },
  callNumber() { net.send('CallNumber'); },
  claim(prize) { net.send('ClaimPrize', { prize }); },
  /** seats is the table size to fill with computers; leave it out to play with people only. */
  start(seats) { net.send('StartGame', { seats }); },
  setSeats(seats) {
    local.seats = seats;
    update();
    queueMicrotask(() => $('seats')?.focus()); // the panel was just rebuilt
  },
  openChat(id) {
    state.chatWith = id;
    delete state.unread[id ?? 'all'];
    local.chatOpen = true;
    update();
    $('chat-text').focus();
  },
  async copyInvite() {
    const link = `${location.origin}${location.pathname}#${state.lobby.lobbyCode}`;
    try {
      await navigator.clipboard.writeText(link);
      toast('Invite link copied');
    } catch { // browsers allow copying only on https or localhost
      prompt('Copy this link', link);
    }
  },
};

const chosenGame = () => document.querySelector('[name=game]:checked').value;

const ALONE = 'Playing alone? Open a table and let the computer fill the empty seats.';

/** What each game shows on the home page, and the options it sends when a table opens. */
const HOME = {
  uno: {
    pictures: () => [['RED', 'SEVEN'], ['YELLOW', 'REVERSE'], ['GREEN', 'TWO'], ['BLUE', 'SKIP'], [null, 'WILD']]
      .map(([color, value]) => cardFace({ color, value })),
    options: () => $('target').value === 'positions' ? { positions: true } : { targetScore: Number($('target').value) },
    note: () => ALONE,
  },
  tambola: {
    pictures: () => [7, 22, 90, 45, 11].map(n => h('span', { className: 'ball', textContent: n })),
    options: () => ({}),
    note: () => ALONE,
  },
  teenpatti: {
    pictures: () => [[12, 'HEARTS'], [13, 'SPADES'], [14, 'DIAMONDS'], [14, 'CLUBS'], [14, 'HEARTS']]
      .map(([rank, suit]) => playingCard({ rank, suit })),
    options: () => $('hands').value === 'cash' ? { cash: true } : { hands: Number($('hands').value) },
    note: () => $('hands').value === 'cash' ? 'Sit together and bet your own money by hand. The app only deals the cards and keeps the turns.' : ALONE,
  },
  liar: {
    pictures: () => ['Tea', 'Tea', 'Coffee', 'Tea', 'Tea'].map(word =>
      h('span', { className: `card word-card${word === 'Tea' ? '' : ' odd'}`, textContent: word })),
    options: () => $('genre').value ? { genre: $('genre').value } : {},
    note: () => 'Everyone gets the same word except one, and nobody is told who. For 3 to 10 people, no computers.',
  },
};

function showChosenGame() {
  for (const id of Object.keys(HOME)) document.querySelector(`.for-${id}`).hidden = id !== chosenGame();
  $('home-cards').replaceChildren(...HOME[chosenGame()].pictures());
  showNote();
  if (!state.lobby) document.body.dataset.game = chosenGame(); // each game has its own colors
}
function showNote() { $('home-note').textContent = HOME[chosenGame()].note(); }
$('hands').addEventListener('change', showNote);
$('game-choice').addEventListener('change', showChosenGame);
showChosenGame();

$('home-form').addEventListener('submit', e => {
  e.preventDefault();
  const playerName = $('name').value.trim();
  const code = $('code').value.trim().toUpperCase();
  const toJoin = e.submitter?.value !== 'create';
  if (toJoin && !code) { toast('Enter a table code, or open a new table'); $('code').focus(); return; }
  localStorage.setItem(NAME, playerName);
  const sent = toJoin
    ? join(code, playerName)
    : net.send('CreateLobby', { gameId: chosenGame(), playerName, options: HOME[chosenGame()].options() });
  if (!sent) toast('Not connected yet. Try again in a moment');
});

$('table-code').addEventListener('click', actions.copyInvite);
$('rejoin-button').addEventListener('click', () => join(local.rejoin.code, local.rejoin.name));

$('leave').addEventListener('click', () => {
  const playing = state.lobby.status === 'PLAYING';
  if (!playing || confirm('Leave the game? You can rejoin with the same table code for a few minutes.')) net.send('LeaveLobby');
});

function showSound() {
  const label = isMuted() ? 'Sound is off' : 'Sound is on';
  Object.assign($('sound'), { title: label, ariaLabel: label });
  $('sound').classList.toggle('muted-sound', isMuted());
}
$('sound').addEventListener('click', () => { toggleMute(); showSound(); if (isMuted()) hush(); });
showSound();
unlockOnFirstGesture();

$('chat-toggle').addEventListener('click', () => {
  local.chatOpen = !local.chatOpen;
  if (local.chatOpen) delete state.unread[state.chatWith ?? 'all'];
  update();
});

$('chat-form').addEventListener('submit', e => {
  e.preventDefault();
  const text = $('chat-text').value.trim();
  if (text && net.send('Chat', { text, toPlayerId: state.chatWith })) $('chat-text').value = '';
});

$('clue-form').addEventListener('submit', e => {
  e.preventDefault();
  actions.liar('GiveClue', { text: $('clue').value });
});
$('clue-aloud').addEventListener('click', () => actions.liar('GiveClue', { text: null }));
$('next-round').addEventListener('click', () => actions.liar('NextRound', { genre: $('liar-genre').value === 'same' ? null : $('liar-genre').value }));
$('end-liar').addEventListener('click', () => actions.liar('EndGame'));

addEventListener('resize', fitHand);
let lastTick = null;
setInterval(() => {
  const left = tick(state);
  // Count down the last five seconds, but only to the player who has to move.
  const hurry = state.game?.turn && left > 0 && left <= 5 ? left : null;
  if (hurry && hurry !== lastTick) play('tick');
  lastTick = hurry;
}, 250);

$('name').value = localStorage.getItem(NAME) ?? '';
$('code').value = location.hash.slice(1, 6).toUpperCase();
