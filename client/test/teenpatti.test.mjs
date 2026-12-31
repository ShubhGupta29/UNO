import assert from 'node:assert/strict';
import test from 'node:test';
import { soundNames } from '../js/sound.js';
import { newState } from '../js/state.js';
import { apply } from '../js/teenpatti/state.js';

const lobby = (status = 'PLAYING') => ({ lobbyCode: 'ABCDE', gameId: 'teenpatti', status, hostId: 'a', minPlayers: 2, maxPlayers: 6,
  players: ['a', 'b', 'c'].map(id => ({ playerId: id, name: id.toUpperCase(), connected: true })) });
const table = (extra = {}) => ({ hand: 1, hands: 10, phase: 'BETTING', currentPlayerId: 'b', pot: 30, stake: 10, players: [],
  options: { bet: 10 }, sideShow: null, result: null, ...extra });

function playing() {
  const s = newState();
  apply(s, 'LobbyJoined', { playerId: 'b', lobby: lobby(), chatHistory: [] });
  apply(s, 'LobbyUpdated', { event: 'GAME_STARTED', playerId: 'a', lobby: lobby() });
  assert.equal(s.game, null);
  apply(s, 'HandDealt', { hand: 1, dealerId: 'a', boot: 10, playerIds: ['a', 'b', 'c'] });
  return s;
}

test('the turn chime plays once, however often the table is sent', () => {
  const s = playing();
  apply(s, 'Table', { timerMs: 25000, table: table() }, 1000);
  assert.deepEqual([s.game.turnBegan, s.game.current, s.game.deadline, s.game.turn.bet], [true, 'b', 26000, 10]);
  apply(s, 'Table', { timerMs: 20000, table: table() });
  assert.equal(s.game.turnBegan, false);
  apply(s, 'Table', { timerMs: 25000, table: table({ options: null, currentPlayerId: 'c' }) });
  apply(s, 'Table', { timerMs: 25000, table: table() });
  assert.equal(s.game.turnBegan, true);
});

test('the story is told from my side', () => {
  const s = playing();
  const last = (type, data) => apply(s, type, data).feed.at(-1);
  assert.equal(last('BetPlaced', { playerId: 'a', amount: 10, blind: true, raised: false, allIn: false }), 'A played blind for 10');
  assert.equal(last('BetPlaced', { playerId: 'b', amount: 40, blind: false, raised: true, allIn: false }), 'You raised to 40');
  assert.equal(last('BetPlaced', { playerId: 'a', amount: 0, blind: true, raised: false, allIn: false }), 'A put money in', 'cash tables have no amounts');
  assert.equal(last('BetPlaced', { playerId: 'c', amount: 7, blind: false, raised: false, allIn: true }), 'C went all in with 7');
  assert.equal(last('SideShowAsked', { playerId: 'c', targetId: 'b', amount: 20 }), 'C asked you for a side show');
  assert.equal(last('SideShowAnswered', { playerId: 'c', targetId: 'b', accepted: false, packedId: null }), 'You refused the side show');
  assert.equal(last('SideShowAnswered', { playerId: 'c', targetId: 'b', accepted: true, packedId: 'c' }), 'C lost the side show and packed');
});

test('a snapshot restores the table, and the result outlives the match', () => {
  const s = newState();
  apply(s, 'LobbyJoined', { playerId: 'b', lobby: lobby(), chatHistory: [] });
  apply(s, 'State', { lobby: lobby(), timerMs: 4000, game: table() }, 1000);
  assert.deepEqual([s.game.pot, s.game.deadline], [30, 5000]);
  apply(s, 'TeenPattiOver', { winnerIds: ['b'], chips: { a: 900, b: 1100 } });
  apply(s, 'LobbyUpdated', { event: 'GAME_FINISHED', playerId: null, lobby: lobby('WAITING') });
  assert.equal(s.game.over.chips.b, 1100);
  assert.ok(soundNames.includes('chip'));
});
