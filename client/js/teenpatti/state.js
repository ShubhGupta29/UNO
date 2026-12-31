// Teen Patti's half of the state. The server sends the whole table after every change, so the small
// messages are only told as a story. Lobby and chat messages go through the shared reducer.

import { apply as applyShared, playerName } from '../state.js';

const FEED_LENGTH = 4;

export const HAND_NAMES = {
  TRAIL: 'Trail', PURE_SEQUENCE: 'Pure sequence', SEQUENCE: 'Sequence', COLOR: 'Color', PAIR: 'Pair', HIGH_CARD: 'High card',
};

/** current, turn and deadline are the names the shared clock looks for. */
function gameFrom(table, timerMs, before, now) {
  const turn = table.options ?? null;
  return {
    ...table, turn, current: table.currentPlayerId, deadline: timerMs == null ? null : now + timerMs, over: null,
    turnBegan: Boolean(turn) && !before?.turn,
  };
}

export function apply(state, type, data, now = Date.now()) {
  const say = text => { state.feed = [...state.feed, text].slice(-FEED_LENGTH); };
  const name = id => playerName(state, id);
  const did = (id, you, they) => say(id === state.me ? `You ${you}` : `${name(id)} ${they}`);

  switch (type) {
    case 'State':
      applyShared(state, type, { ...data, game: null }, now);
      if (data.game) state.game = gameFrom(data.game, data.timerMs, null, now);
      break;

    case 'Table':
      state.game = gameFrom(data.table, data.timerMs, state.game, now);
      break;

    case 'HandDealt':
      state.feed = [];
      say(data.boot ? `Hand ${data.hand}. Everyone pays ${data.boot}` : `Hand ${data.hand}. Everyone puts in the boot`);
      break;

    case 'CardsSeen':
      did(data.playerId, 'looked at your cards', 'looked at their cards');
      break;

    // At a cash table every amount is 0: only the players know what they put in.
    case 'BetPlaced': {
      if (!data.amount) { did(data.playerId, 'put money in', 'put money in'); break; }
      const how = data.allIn ? 'all in with' : data.raised ? 'raised to' : data.blind ? 'played blind for' : 'bet';
      const went = data.allIn ? 'went ' : '';
      did(data.playerId, `${went}${how} ${data.amount}`, `${went}${how} ${data.amount}`);
      break;
    }

    case 'PlayerPacked':
      did(data.playerId, 'packed', 'packed');
      break;

    case 'ShowCalled':
      if (!data.amount) did(data.playerId, 'called a show', 'called a show');
      else did(data.playerId, `paid ${data.amount} for a show`, `paid ${data.amount} for a show`);
      break;

    case 'SideShowAsked': {
      const target = data.targetId === state.me ? 'you' : name(data.targetId);
      did(data.playerId, `asked ${target} for a side show`, `asked ${target} for a side show`);
      break;
    }

    case 'SideShowAnswered':
      if (!data.accepted) did(data.targetId, 'refused the side show', 'refused the side show');
      else did(data.packedId, 'lost the side show and packed', 'lost the side show and packed');
      break;

    case 'HandOver':
      for (const id of data.result.winnerIds) did(id, 'took the pot', 'took the pot');
      break;

    case 'TeenPattiOver':
      Object.assign(state.game, { over: data, deadline: null, current: null, turn: null });
      break;

    default:
      applyShared(state, type, data, now);
      if (type === 'LobbyUpdated' && data.event === 'GAME_STARTED') state.game = null; // the first Table fills it
  }
  return state;
}
