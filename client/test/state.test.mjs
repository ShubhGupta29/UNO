import assert from 'node:assert/strict';
import test from 'node:test';
import { soundFor, soundNames } from '../js/sound.js';
import { apply, conversationOf, newState, opponents, ordinal, seating } from '../js/state.js';

const lobby = (status = 'PLAYING') => ({ lobbyCode: 'ABCDE', status, hostId: 'a', minPlayers: 3, maxPlayers: 7,
  players: ['a', 'b', 'c'].map(id => ({ playerId: id, name: id.toUpperCase(), connected: true })) });
const card = { id: 1, color: 'RED', value: 'FIVE' };

function playing(me = 'b') {
  const s = newState();
  apply(s, 'LobbyJoined', { playerId: me, sessionToken: 't', lobby: lobby(), chatHistory: [] });
  apply(s, 'RoundStarted', { round: 1, dealerId: 'a', topCard: card, color: 'RED', direction: 1, cardCounts: { a: 7, b: 7, c: 7 } });
  return s;
}

test('opponents are listed in turn order after me', () => {
  assert.deepEqual(opponents(playing('b')).map(p => p.playerId), ['c', 'a']);
});

test('the table size decides how many computers fill it', () => {
  const table = (people, computers = 0) => ({ minPlayers: 3, maxPlayers: 7, players:
    Array.from({ length: people + computers }, (_, i) => ({ connected: true, computer: i >= people })) });
  const of = (lobby, chosen) => { const s = seating(lobby, chosen); return [s.seats, s.computers, s.missing]; };
  assert.deepEqual(of(table(1)), [4, 3, 2]);
  assert.deepEqual(of(table(1), 7), [7, 6, 2]);
  assert.deepEqual(of(table(5), 4), [5, 0, 0], 'friends are never left out');
  assert.deepEqual(of(table(2, 4)), [6, 4, 1], 'a rematch keeps the size');
  assert.deepEqual(of(table(1), 20), [7, 6, 2]);
  assert.deepEqual(of({ ...table(3), computersAllowed: false }, 6), [3, 0, 0], 'a cash table is for people only');
});

test('a card on the table updates everyone, my turn arrives separately', () => {
  const s = playing();
  apply(s, 'CardPlayed', { playerId: 'a', card: { id: 9, color: null, value: 'WILD' }, color: 'BLUE', cardsLeft: 6 });
  apply(s, 'TurnStarted', { playerId: 'b', phase: 'PLAY', turnMs: 20000 }, 1000);
  assert.equal(s.game.turn, null);
  apply(s, 'YourTurn', { phase: 'PLAY', playableCardIds: [], canDraw: true });
  assert.deepEqual([s.game.color, s.game.counts.a, s.game.deadline, s.game.turn.canDraw], ['BLUE', 6, 21000, true]);
});

test('UNO can be caught until it is called or the next player acts', () => {
  const s = playing();
  const down = () => apply(s, 'CardPlayed', { playerId: 'a', card, color: 'RED', cardsLeft: 1 });
  down();
  apply(s, 'CardsDrawn', { playerId: 'b', count: 2, reason: 'DRAW_TWO', cardsLeft: 9 });
  assert.equal(s.game.catchable, 'a');
  apply(s, 'CardsDrawn', { playerId: 'c', count: 1, reason: 'TURN', cardsLeft: 8 });
  assert.equal(s.game.catchable, null);
  down();
  apply(s, 'UnoCalled', { playerId: 'a' });
  assert.equal(s.game.catchable, null);
});

test('private chat is kept apart from the group and counted as unread', () => {
  const s = playing('b');
  apply(s, 'ChatMessage', { playerId: 'a', name: 'A', text: 'psst', toPlayerId: 'b' });
  apply(s, 'ChatMessage', { playerId: 'b', name: 'B', text: 'what', toPlayerId: 'a' });
  apply(s, 'ChatMessage', { playerId: 'c', name: 'C', text: 'hi', toPlayerId: null });
  assert.deepEqual(s.chat.map(m => conversationOf(s, m)), ['a', 'a', null]);
  assert.deepEqual(s.unread, { a: 1 });
  s.chatHidden = true;
  apply(s, 'ChatMessage', { playerId: 'c', name: 'C', text: 'anyone?', toPlayerId: null });
  assert.deepEqual(s.unread, { a: 1, all: 1 });
});

test('a snapshot restores the whole table after a reconnect', () => {
  const s = newState();
  apply(s, 'LobbyJoined', { playerId: 'b', lobby: lobby(), chatHistory: [] });
  apply(s, 'State', { lobby: lobby(), timerMs: 5000, game: { round: 2, phase: 'PLAY', currentPlayerId: 'b', direction: -1,
    topCard: card, color: 'RED', unoCatchableId: null, players: [{ playerId: 'b', cardCount: 1, score: 40 }],
    hand: [card], playableCardIds: [1], canDraw: false } }, 1000);
  assert.deepEqual([s.game.turn.playable, s.game.scores.b, s.game.deadline], [[1], 40, 6000]);
});

test('places build up while the others play on', () => {
  const s = playing();
  apply(s, 'PlayerFinished', { playerId: 'c', place: 1 });
  assert.deepEqual([s.game.places, s.game.winner, s.feed.at(-1)], [['c'], null, 'C finished 1st']);
  apply(s, 'GameOver', { winnerId: 'c', scores: {}, places: ['c', 'a', 'b'] });
  assert.deepEqual([s.game.places, s.game.winner], [['c', 'a', 'b'], 'c']);
  assert.deepEqual([1, 2, 3, 4, 7, 11, 12, 13, 21].map(ordinal), ['1st', '2nd', '3rd', '4th', '7th', '11th', '12th', '13th', '21st']);
});

test('scores carry over to the next round', () => {
  const s = playing();
  apply(s, 'RoundOver', { winnerId: 'a', points: 30, scores: { a: 30, b: 0, c: 0 }, hands: {}, nextRoundMs: 8000 });
  apply(s, 'RoundStarted', { round: 2, dealerId: 'b', topCard: card, color: 'RED', direction: 1, cardCounts: {} });
  assert.deepEqual([s.game.scores.a, s.game.result], [30, null]);
});

test('messages map to sounds that exist, and my own chat stays silent', () => {
  const heard = [
    soundFor('CardPlayed', { card: { value: 'WILD_DRAW_FOUR' } }, 'b'), soundFor('CardPlayed', { card }, 'b'),
    soundFor('YourTurn', { phase: 'PLAY' }, 'b'), soundFor('CardsDrawn', { count: 4 }, 'b'), soundFor('CardsDrawn', { count: 1 }, 'b'),
    soundFor('RoundOver', { winnerId: 'b' }, 'b'), soundFor('RoundOver', { winnerId: 'a' }, 'b'), soundFor('UnoCalled', {}, 'b'),
  ];
  assert.deepEqual(heard, ['wild', 'card', 'turn', 'penalty', 'draw', 'win', 'lose', 'uno']);
  assert.ok(heard.every(name => soundNames.includes(name)));
  assert.equal(soundFor('ChatMessage', { playerId: 'b' }, 'b'), null);
  assert.equal(soundFor('YourTurn', { phase: 'PLAY_DRAWN' }, 'b'), null);
});
