import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { apply, GENRES, verdict } from '../js/liar/state.js';
import { newState } from '../js/state.js';

const lobby = { lobbyCode: 'ABCDE', gameId: 'liar', status: 'PLAYING', hostId: 'a', minPlayers: 3, maxPlayers: 10, computersAllowed: false,
  players: ['a', 'b', 'c'].map(id => ({ playerId: id, name: id.toUpperCase(), connected: true })) };
const table = (extra = {}) => ({ round: 1, genre: 'Food', phase: 'CLUES', currentPlayerId: 'b', word: 'Tea', result: null,
  players: ['a', 'b', 'c'].map(id => ({ playerId: id, score: 0, clues: [], voted: false })), ...extra });

function playing() {
  const s = newState();
  apply(s, 'LobbyJoined', { playerId: 'b', lobby, chatHistory: [] });
  return s;
}

test('the genres on screen are the ones the engine has', () => {
  const words = JSON.parse(readFileSync(new URL('../../engine/src/main/resources/liar-words.json', import.meta.url)));
  assert.deepEqual(GENRES, Object.keys(words));
});

test('my turn is my clue, then my vote, and each chimes once', () => {
  const s = playing();
  const send = t => { apply(s, 'Table', { timerMs: 60000, table: t }, 1000); return [s.game.turn, s.game.turnBegan]; };
  assert.deepEqual(send(table()), [true, true]);
  assert.equal(s.game.deadline, 61000);
  assert.deepEqual(send(table()), [true, false]);
  assert.deepEqual(send(table({ phase: 'VOTE', currentPlayerId: null })), [true, true], 'speaking last, then voting');
  const voted = table({ phase: 'VOTE', currentPlayerId: null });
  voted.players[1].voted = true;
  assert.deepEqual(send(voted), [false, false]);
  send(table({ phase: 'RESULT', currentPlayerId: null, result: {} }));
  assert.deepEqual([s.game.turn, s.game.deadline], [false, null]);
});

test('the verdict fits whoever reads it', () => {
  const s = playing();
  const say = result => { s.game = { result }; return verdict(s); };
  assert.equal(say({ liarId: 'a', caught: true }), 'A was the liar. Caught!');
  assert.equal(say({ liarId: 'a', caught: false }), 'A was the liar, and got away');
  assert.equal(say({ liarId: 'b', caught: false }), 'You were the liar, and you got away');
  assert.equal(say({ liarId: 'a', caught: false, liarLeft: true }), 'A was the liar, and left');
});
