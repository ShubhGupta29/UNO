// The liar game's half of the state. Like Teen Patti, the server sends the whole table after every change.

import { apply as applyShared, playerName } from '../state.js';

/** The keys of liar-words.json in the engine; a test keeps the two in step. */
export const GENRES = ['Countries', 'Films', 'Household objects', 'Objects', 'Sports', 'Food', 'Animals', 'Places', 'Jobs'];

/** current, turn and deadline are the names the shared clock looks for. */
function gameFrom(table, timerMs, me, before, now) {
  const voted = table.players.find(p => p.playerId === me)?.voted;
  const turn = table.phase === 'CLUES' ? table.currentPlayerId === me : table.phase === 'VOTE' && !voted;
  return {
    ...table, turn, current: table.currentPlayerId, over: null,
    deadline: timerMs == null || table.phase === 'RESULT' ? null : now + timerMs, // the long idle limit is no countdown
    turnBegan: turn && !(before?.turn && before.phase === table.phase),
  };
}

export function apply(state, type, data, now = Date.now()) {
  switch (type) {
    case 'State':
      applyShared(state, type, { ...data, game: null }, now);
      if (data.game) state.game = gameFrom(data.game, data.timerMs, state.me, null, now);
      break;

    case 'Table':
      state.game = gameFrom(data.table, data.timerMs, state.me, state.game, now);
      break;

    case 'LiarOver':
      Object.assign(state.game, { over: data, deadline: null, current: null, turn: false });
      break;

    default:
      applyShared(state, type, data, now);
      if (type === 'LobbyUpdated' && data.event === 'GAME_STARTED') state.game = null; // the first Table fills it
  }
  return state;
}

/** One line on how the round ended. */
export function verdict(state) {
  const { liarId, caught, liarLeft } = state.game.result;
  const mine = liarId === state.me;
  const name = playerName(state, liarId);
  if (liarLeft) return `${name} was the liar, and left`;
  if (caught) return mine ? 'You were the liar, and they caught you' : `${name} was the liar. Caught!`;
  return mine ? 'You were the liar, and you got away' : `${name} was the liar, and got away`;
}
