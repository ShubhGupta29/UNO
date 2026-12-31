// Wires the socket, the state and the screen together.

import { cardFace } from './cards.js';
import { connect } from './net.js';
import { apply, newState, playerName } from './state.js';
import { isMuted, play, soundFor, toggleMute, unlockOnFirstGesture } from './sound.js';
import * as tambola from './tambola/ui.js';
import { apply as applyTambola, PRIZE_NAMES } from './tambola/state.js';
import { callNumber, hush } from './tambola/voice.js';
import * as teenpatti from './teenpatti/ui.js';
import { apply as applyTeenPatti } from './teenpatti/state.js';
import { cardFace as playingCard } from './teenpatti/cards.js';
import { celebrate, fitHand, h, motionFor, render, splash, tick, toast } from './ui.js';

const $ = id => document.getElementById(id);
const TOKEN = 'uno.session'; // per tab, so two tabs can be two players
const NAME = 'uno.name';

const state = newState();
/** Things only this screen cares about; the server never sees them. */
const local = { waiting: false, wildCard: null, unoArmed: false, chatOpen: false, seats: null };

/** What each game brings: its reducer, its screen, its sounds, and anything extra a message sets off. */
const GAMES = {
  uno: {
    apply, render, soundFor, motionFor,
    after(type, data) {
      if (type === 'UnoCalled') splash(`${playerName(state, data.playerId)}: UNO!`);
      if (type === 'UnoCaught') splash(`${playerName(state, data.playerId)} got caught!`);
      if (type === 'RoundOver' && data.winnerId === state.me) celebrate();
    },
  },
  tambola: {
    apply: applyTambola, render: tambola.render, soundFor: tambola.soundFor, motionFor: () => null,
    after(type, data) {
      if (type === 'NumberCalled' && !isMuted()) callNumber(data.number);
      if (type === 'PrizeWon') splash(`${playerName(state, data.playerId)}: ${PRIZE_NAMES[data.prize]}!`);
      if (type === 'TambolaOver' && data.winnerIds.includes(state.me)) celebrate();
      if (type === 'LobbyLeft') hush();
    },
  },
  teenpatti: {
    apply: applyTeenPatti, render: teenpatti.render, motionFor: teenpatti.motionFor,
    soundFor: (type, data, me) => type === 'Table' ? state.game.turnBegan && 'turn' : teenpatti.soundFor(type, data, me),
    after(type, data) {
      if (type === 'Table') local.waiting = false;
      if (type === 'ShowCalled') splash(`${playerName(state, data.playerId)}: Show!`);
      if (type === 'BetPlaced' && data.allIn) splash(`${playerName(state, data.playerId)}: All in!`);
      if (type === 'HandOver' && data.result.winnerIds.includes(state.me)) celebrate();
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
    document.body.dataset.game = state.lobby?.gameId ?? '';
    if (state.lobby) $('table-code').replaceChildren('Table code ', h('strong', { textContent: state.lobby.lobbyCode }));
    gameOf(state.lobby).render(state, local, actions);
    motions.splice(0).forEach(run => run());
  });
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
    if (type === 'LobbyJoined') sessionStorage.setItem(TOKEN, data.sessionToken);
    if (type === 'LobbyLeft') { sessionStorage.removeItem(TOKEN); local.seats = null; }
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

/** What each game shows on the home page, and the options it sends when a table opens. */
const HOME = {
  uno: {
    pictures: () => [['RED', 'SEVEN'], ['YELLOW', 'REVERSE'], ['GREEN', 'TWO'], ['BLUE', 'SKIP'], [null, 'WILD']]
      .map(([color, value]) => cardFace({ color, value })),
    options: () => ({ targetScore: Number($('target').value) }),
  },
  tambola: {
    pictures: () => [7, 22, 90, 45, 11].map(n => h('span', { className: 'ball', textContent: n })),
    options: () => ({}),
  },
  teenpatti: {
    pictures: () => [[12, 'HEARTS'], [13, 'SPADES'], [14, 'DIAMONDS'], [14, 'CLUBS'], [14, 'HEARTS']]
      .map(([rank, suit]) => playingCard({ rank, suit })),
    options: () => ({ hands: Number($('hands').value) }),
  },
};

function showChosenGame() {
  for (const id of Object.keys(HOME)) document.querySelector(`.for-${id}`).hidden = id !== chosenGame();
  $('home-cards').replaceChildren(...HOME[chosenGame()].pictures());
}
$('game-choice').addEventListener('change', showChosenGame);
showChosenGame();

$('home-form').addEventListener('submit', e => {
  e.preventDefault();
  const playerName = $('name').value.trim();
  const code = $('code').value.trim().toUpperCase();
  const joining = e.submitter?.value !== 'create';
  if (joining && !code) { toast('Enter a table code, or open a new table'); $('code').focus(); return; }
  localStorage.setItem(NAME, playerName);
  const sent = joining
    ? net.send('JoinLobby', { lobbyCode: code, playerName })
    : net.send('CreateLobby', { gameId: chosenGame(), playerName, options: HOME[chosenGame()].options() });
  if (!sent) toast('Not connected yet. Try again in a moment');
});

$('table-code').addEventListener('click', actions.copyInvite);

$('leave').addEventListener('click', () => {
  const playing = state.lobby.status === 'PLAYING';
  if (!playing || confirm('Leave the game? You cannot come back to this one.')) net.send('LeaveLobby');
});

function showSound() {
  $('sound').textContent = isMuted() ? 'Sound off' : 'Sound on';
  $('sound').setAttribute('aria-pressed', !isMuted());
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
