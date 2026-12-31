import assert from 'node:assert/strict';
import test from 'node:test';
import { newState } from '../js/state.js';
import { soundNames } from '../js/sound.js';
import { apply } from '../js/tambola/state.js';
import { callText } from '../js/tambola/voice.js';

const lobby = (status = 'PLAYING') => ({ lobbyCode: 'ABCDE', gameId: 'tambola', status, hostId: 'a', minPlayers: 2, maxPlayers: 20,
  players: ['a', 'b'].map(id => ({ playerId: id, name: id.toUpperCase(), connected: true })) });
const prizes = [{ prize: 'TOP_LINE', points: 15, winnerId: null }, { prize: 'FULL_HOUSE', points: 30, winnerId: null }];

function playing() {
  const s = newState();
  apply(s, 'LobbyJoined', { playerId: 'b', lobby: lobby('WAITING'), chatHistory: [] });
  apply(s, 'LobbyUpdated', { event: 'GAME_STARTED', playerId: 'a', lobby: lobby() });
  apply(s, 'CallingStarted', { prizes });
  return s;
}

test('calls, marks and prizes build up', () => {
  const s = playing();
  assert.equal(s.game.deadline, null, 'numbers wait for the host');
  apply(s, 'NumberCalled', { number: 42, count: 1 });
  apply(s, 'Marked', { marked: [42], claimable: ['TOP_LINE'] });
  assert.deepEqual([s.game.called, s.game.marked, s.game.claimable], [[42], [42], ['TOP_LINE']]);
  apply(s, 'PrizeWon', { prize: 'TOP_LINE', playerId: 'a', points: 15, scores: { a: 15, b: 0 } });
  assert.deepEqual(s.game.claimable, [], 'someone else took it');
  assert.equal(s.game.prizes[0].winnerId, 'a');
  assert.equal(s.feed.at(-1), 'A won Top Line');
  apply(s, 'LastClaims', { closesMs: 20000 }, 1000);
  assert.deepEqual([s.game.lastClaims, s.game.deadline], [true, 21000]);
});

test('a snapshot restores ticket and marks after a refresh', () => {
  const s = newState();
  apply(s, 'LobbyJoined', { playerId: 'b', lobby: lobby(), chatHistory: [] });
  apply(s, 'State', { lobby: lobby(), timerMs: 2000,
    game: { called: [5, 6], prizes, scores: { a: 0, b: 0 }, ticket: [[5, 0]], marked: [5], claimable: [] } }, 1000);
  assert.deepEqual([s.game.ticket, s.game.marked, s.game.deadline, s.game.over], [[[5, 0]], [5], 3000, null]);
});

test('chat still works through the shared reducer', () => {
  const s = playing();
  apply(s, 'ChatMessage', { playerId: 'a', name: 'A', text: 'psst', toPlayerId: 'b' });
  assert.deepEqual(s.unread, { a: 1 });
});

test('numbers are called digit by digit', () => {
  assert.equal(callText(42), '4, 2. 42');
  assert.equal(callText(7), 'Only number 7');
  assert.ok(['deal', 'card', 'turn', 'uno', 'reverse', 'win', 'lose', 'chat'].every(n => soundNames.includes(n)));
});
