// Tambola's half of the state. Lobby and chat messages go through the shared reducer.

import { apply as applyShared, playerName } from '../state.js';

export const PRIZE_NAMES = {
  EARLY_FIVE: 'Early Five', TOP_LINE: 'Top Line', MIDDLE_LINE: 'Middle Line',
  BOTTOM_LINE: 'Bottom Line', FOUR_CORNERS: 'Four Corners', FULL_HOUSE: 'Full House',
};
const FEED_LENGTH = 4;

const newGame = () => ({
  called: [], prizes: [], scores: {}, ticket: null, marked: [], claimable: [], deadline: null, lastClaims: false, over: null,
});

export function apply(state, type, data, now = Date.now()) {
  const say = text => { state.feed = [...state.feed, text].slice(-FEED_LENGTH); };
  const game = state.game;

  switch (type) {
    case 'State':
      applyShared(state, type, { ...data, game: null }, now);
      if (data.game) {
        state.game = { ...newGame(), ...data.game, deadline: data.timerMs == null ? null : now + data.timerMs };
        state.game.lastClaims = state.game.called.length === 90;
      }
      break;

    case 'CallingStarted':
      state.game = { ...newGame(), prizes: data.prizes, deadline: now + data.firstCallMs };
      state.feed = [];
      say('Tickets are out. Eyes down');
      break;

    case 'TicketDealt':
      game.ticket = data.ticket;
      break;

    case 'NumberCalled':
      game.called = [...game.called, data.number];
      game.deadline = now + data.nextCallMs;
      break;

    case 'Marked':
      game.marked = data.marked;
      game.claimable = data.claimable;
      break;

    case 'PrizeWon':
      game.prizes = game.prizes.map(p => p.prize === data.prize ? { ...p, winnerId: data.playerId } : p);
      game.claimable = game.claimable.filter(p => p !== data.prize);
      game.scores = data.scores;
      say(`${playerName(state, data.playerId)} won ${PRIZE_NAMES[data.prize]}`);
      break;

    case 'LastClaims':
      game.lastClaims = true;
      game.deadline = now + data.closesMs;
      say('All 90 numbers are out. Last claims');
      break;

    case 'TambolaOver':
      Object.assign(game, { over: data, prizes: data.prizes, scores: data.scores, claimable: [], deadline: null });
      break;

    default:
      applyShared(state, type, data, now);
      if (type === 'LobbyUpdated' && data.event === 'GAME_STARTED') state.game = newGame();
  }
  return state;
}
