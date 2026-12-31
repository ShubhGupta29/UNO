// Turns server messages into one state object. No DOM, no sockets, so it can be tested in Node.

const FEED_LENGTH = 4;
const COLOR_NAMES = { RED: 'red', YELLOW: 'yellow', GREEN: 'green', BLUE: 'blue' };
const VALUE_NAMES = {
  ZERO: '0', ONE: '1', TWO: '2', THREE: '3', FOUR: '4', FIVE: '5', SIX: '6', SEVEN: '7', EIGHT: '8', NINE: '9',
  SKIP: 'Skip', REVERSE: 'Reverse', DRAW_TWO: 'Draw Two', WILD: 'Wild', WILD_DRAW_FOUR: 'Wild Draw Four',
};

export const colorName = color => COLOR_NAMES[color] ?? '';
export const cardName = card => card.color ? `${colorName(card.color)} ${VALUE_NAMES[card.value]}` : VALUE_NAMES[card.value];

export function newState() {
  return { me: null, lobby: null, chat: [], unread: {}, chatWith: null, game: null, feed: [] };
}

const newGame = () => ({
  round: 0, phase: null, current: null, direction: 1, topCard: null, color: null,
  counts: {}, scores: {}, hand: [], drawn: [], turn: null, catchable: null, deadline: null, result: null, winner: null,
  positions: false, places: [], // when playing on until everyone has a place
});

export const ordinal = n => `${n}${n % 100 > 10 && n % 100 < 14 ? 'th' : ['th', 'st', 'nd', 'rd'][n % 10] ?? 'th'}`;

export const playerName = (state, id) =>
  id === state.me ? 'You' : state.lobby?.players.find(p => p.playerId === id)?.name ?? state.names?.[id] ?? 'Someone';

/** Which conversation a message belongs to: null for the group, else the other player's id. */
export const conversationOf = (state, m) =>
  m.toPlayerId == null ? null : m.playerId === state.me ? m.toPlayerId : m.playerId;

/** Everyone but me, in the order they play after me. */
export function opponents(state) {
  const players = state.lobby?.players ?? [];
  const mine = players.findIndex(p => p.playerId === state.me);
  return [...players.slice(mine + 1), ...players.slice(0, Math.max(mine, 0))];
}

/**
 * How the table would fill if the host started now. `chosen` is the table size the host picked, if any;
 * otherwise it stays as it was last match, or starts one above the smallest table.
 */
export function seating({ players, minPlayers, maxPlayers, computersAllowed = true }, chosen) {
  const people = players.filter(p => !p.computer);
  if (!computersAllowed) chosen = people.length;
  const least = Math.max(minPlayers, people.length);
  const usual = people.length < players.length ? players.length : minPlayers + 1;
  const seats = Math.min(maxPlayers, Math.max(least, chosen ?? usual));
  return { people: people.length, least, seats, computers: computersAllowed ? seats - people.length : 0,
    missing: Math.max(0, minPlayers - people.filter(p => p.connected).length) };
}

function setLobby(state, lobby) {
  state.lobby = lobby;
  state.names ??= {};
  for (const p of lobby.players) state.names[p.playerId] = p.name; // still needed after someone leaves
}

export function apply(state, type, data, now = Date.now()) {
  const game = state.game;
  const name = id => playerName(state, id);
  const say = text => { state.feed = [...state.feed, text].slice(-FEED_LENGTH); };
  const did = (id, you, they) => say(id === state.me ? `You ${you}` : `${name(id)} ${they}`);

  switch (type) {
    case 'LobbyJoined':
      state.me = data.playerId;
      state.chat = data.chatHistory;
      setLobby(state, data.lobby);
      break;

    case 'LobbyUpdated': {
      setLobby(state, data.lobby);
      const id = data.playerId;
      if (data.event === 'LEFT') {
        did(id, 'left', 'left');
        if (state.chatWith === id) state.chatWith = null;
        delete state.unread[id];
      }
      if (id !== state.me) {
        if (data.event === 'JOINED') say(`${name(id)} joined`);
        if (data.event === 'DISCONNECTED') say(`${name(id)} lost connection`);
        if (data.event === 'AWAY') say(`${name(id)} stepped away`);
        if (data.event === 'RECONNECTED') say(`${name(id)} is back`);
      }
      if (data.event === 'GAME_STARTED') state.game = newGame();
      break;
    }

    case 'LobbyLeft':
      Object.assign(state, newState());
      break;

    case 'ChatMessage': {
      state.chat.push(data);
      const with_ = conversationOf(state, data);
      if (data.playerId !== state.me && (with_ !== state.chatWith || state.chatHidden)) {
        const key = with_ ?? 'all';
        state.unread[key] = (state.unread[key] ?? 0) + 1;
      }
      break;
    }

    case 'State': {
      setLobby(state, data.lobby);
      const g = data.game;
      if (!g) { if (!state.game?.winner) state.game = null; break; }
      state.game = {
        ...newGame(),
        round: g.round, phase: g.phase, current: g.currentPlayerId, direction: g.direction, topCard: g.topCard,
        color: g.color, catchable: g.unoCatchableId, hand: g.hand, positions: g.positions, places: g.places ?? [],
        counts: Object.fromEntries(g.players.map(p => [p.playerId, p.cardCount])),
        scores: Object.fromEntries(g.players.map(p => [p.playerId, p.score])),
        turn: g.currentPlayerId === state.me ? { phase: g.phase, playable: g.playableCardIds, canDraw: g.canDraw } : null,
        deadline: data.timerMs == null ? null : now + data.timerMs,
      };
      break;
    }

    case 'RoundStarted':
      state.game = {
        ...newGame(), scores: game?.scores ?? {}, round: data.round, topCard: data.topCard, color: data.color,
        direction: data.direction, counts: data.cardCounts, positions: data.positions,
      };
      state.feed = [];
      say(`Round ${data.round} opens on ${cardName(data.topCard)}`);
      break;

    case 'Hand':
      game.hand = data.cards;
      game.drawn = data.drawn.map(c => c.id);
      break;

    case 'TurnStarted':
      Object.assign(game, { current: data.playerId, phase: data.phase, deadline: now + data.turnMs, turn: null });
      break;

    case 'YourTurn':
      game.turn = { phase: data.phase, playable: data.playableCardIds, canDraw: data.canDraw };
      break;

    case 'CardPlayed':
      Object.assign(game, { topCard: data.card, color: data.color, turn: null, drawn: [] });
      game.counts[data.playerId] = data.cardsLeft;
      game.catchable = data.cardsLeft === 1 ? data.playerId : null; // UnoCalled follows at once if they called it
      did(data.playerId, `played ${cardName(data.card)}`, `played ${cardName(data.card)}`);
      if (!data.card.color) say(`Color is now ${colorName(data.color)}`);
      break;

    case 'CardsDrawn':
      game.counts[data.playerId] = data.cardsLeft;
      // A Draw Two is part of the previous play; any other draw means the next player acted.
      if (data.reason !== 'DRAW_TWO') game.catchable = null;
      did(data.playerId, `drew ${data.count}`, `drew ${data.count}`);
      break;

    case 'TurnPassed':
      did(data.playerId, 'passed', 'passed');
      break;

    case 'PlayerSkipped':
      did(data.playerId, 'lose a turn', 'loses a turn');
      break;

    case 'DirectionChanged':
      game.direction = data.direction;
      say('Direction reversed');
      break;

    case 'ColorChosen':
      game.color = data.color;
      did(data.playerId, `chose ${colorName(data.color)}`, `chose ${colorName(data.color)}`);
      break;

    case 'ChallengeResult':
      game.catchable = null;
      did(data.challengerId, 'challenged', 'challenged');
      say(data.success ? 'It was a bluff' : 'The Draw Four was fair');
      break;

    case 'UnoCalled':
      game.catchable = null;
      did(data.playerId, 'called UNO', 'called UNO');
      break;

    case 'UnoCaught':
      game.catchable = null;
      say(`${name(data.caughtById)} caught ${data.playerId === state.me ? 'you' : name(data.playerId)} without UNO`);
      break;

    case 'DeckReshuffled':
      say('Deck reshuffled');
      break;

    case 'RoundOver':
      Object.assign(game, {
        phase: 'ROUND_OVER', current: null, turn: null, catchable: null, scores: data.scores, result: data,
        deadline: data.nextRoundMs ? now + data.nextRoundMs : null,
      });
      break;

    case 'PlayerFinished':
      game.places = [...game.places, data.playerId];
      did(data.playerId, `finished ${ordinal(data.place)}`, `finished ${ordinal(data.place)}`);
      break;

    case 'GameOver':
      if (data.places?.length) game.places = data.places;
      Object.assign(game, { phase: 'GAME_OVER', current: null, turn: null, deadline: null, scores: data.scores, winner: data.winnerId });
      break;
  }
  return state;
}
