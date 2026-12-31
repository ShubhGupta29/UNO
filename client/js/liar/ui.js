// Draws the liar game: everyone's clues above, my word and what I have to do below.

import { playerName } from '../state.js';
import { button, h, lobbyPanel, renderChat, startRow, tick } from '../ui.js';
import { GENRES, verdict } from './state.js';

const $ = id => document.getElementById(id);
const NOTE = 'Everyone gets the same secret word, except one player, who gets a similar one and is not told. Give clues in turn, then vote for the liar.';

const genreOptions = () => ['', ...GENRES].map(g => h('option', { value: g, textContent: g || 'Any genre' }));
$('genre').append(...genreOptions());
$('liar-genre').append(h('option', { value: 'same', textContent: 'Same choice' }), ...genreOptions());

export function render(state, local, actions) {
  document.body.dataset.screen = 'room';
  document.body.dataset.color = '';
  renderPanel(state, local, actions);
  const { game } = state;
  const playing = Boolean(game) && $('panel').hidden;
  $('liar').hidden = !playing;
  if (playing) {
    renderTop(state);
    renderPlayers(state, local, actions);
    renderMe(state, local, actions);
  }
  renderChat(state, local, actions);
  tick(state);
}

function renderPanel(state, local, actions) {
  const panel = $('panel');
  const over = state.game?.over;
  const waiting = state.lobby.status === 'WAITING';
  panel.hidden = !over && !waiting;
  if (over) {
    const names = over.winnerIds.map(id => playerName(state, id));
    const ids = Object.keys(over.scores).sort((a, b) => over.scores[b] - over.scores[a]);
    panel.replaceChildren(
      h('h2', { textContent: !names.length ? 'Nobody scored' : names.length > 1 ? `${names.join(' and ')} finish level`
        : `${names[0]} ${names[0] === 'You' ? 'win' : 'wins'} the game` }),
      startRow(state, local, actions, 'Play again'),
      h('table', {}, h('tbody', {}, ...ids.map(id => h('tr', {},
        h('th', { textContent: playerName(state, id) }), h('td', { textContent: points(over.scores[id]) }))))));
  } else if (waiting) {
    panel.replaceChildren(...lobbyPanel(state, local, actions, NOTE));
  } else {
    panel.replaceChildren();
  }
}

const points = n => `${n} ${n === 1 ? 'pt' : 'pts'}`;

function clock() {
  const el = h('b', { className: 'clock' });
  el.dataset.clock = '';
  return el;
}

function renderTop(state) {
  const { game } = state;
  const { result } = game;
  $('liar-top').replaceChildren(
    h('p', { className: 'muted', textContent: `Round ${game.round}, ${game.genre}` }),
    h('h2', { textContent: result ? verdict(state) : game.phase === 'VOTE' ? 'Who is the liar?' : `Clue ${game.clueRound} of ${game.clueRounds}` }),
    h('p', {}, result
      ? h('span', {}, 'The word was ', h('strong', { textContent: result.word }), '. The liar had ', h('strong', { textContent: result.liarWord }), '.')
      : game.phase === 'VOTE' ? 'Talk it over, then vote. It could even be you.' : 'One of you has a different word. It could be you.'));
}

function renderPlayers(state, local, actions) {
  const { game } = state;
  const { result } = game;
  const voting = game.phase === 'VOTE' && game.turn;
  $('liar-players').replaceChildren(...game.players.map(p => {
    const id = p.playerId;
    const seat = state.lobby.players.find(q => q.playerId === id);
    const active = game.current === id;
    const picked = voting && local.pick === id;
    const against = result ? Object.keys(result.votes).filter(voter => result.votes[voter] === id) : [];
    const status = seat?.away ? 'away' : seat && !seat.connected ? 'reconnecting' : game.phase === 'VOTE' && p.voted ? 'voted' : points(p.score);
    const tile = h('li', { className: `liar-player${active ? ' active' : ''}${picked ? ' picked' : ''}${result?.liarId === id ? ' liar' : ''}${seat?.connected ? '' : ' away'}` },
      h('div', { className: 'liar-name' }, h('strong', { textContent: playerName(state, id) }), active ? clock() : h('span', { textContent: status })),
      h('ol', {}, ...p.clues.map(text => h('li', text ? { textContent: text } : { className: 'muted', textContent: 'No written clue' }))),
      against.length > 0 && h('p', { className: 'liar-votes', textContent: `Voted for by ${against.map(v => playerName(state, v)).join(', ')}` }));
    if (voting && id !== state.me) {
      const pick = button(picked ? 'Chosen' : 'Choose', () => actions.pickLiar(id), `small${picked ? '' : ' quiet'}`);
      pick.setAttribute('aria-pressed', picked);
      pick.setAttribute('aria-label', `Choose ${playerName(state, id)}`);
      pick.dataset.pick = id;
      tile.append(pick);
    }
    return tile;
  }));
}

/** The clue box and the genre list stay in the page, so nothing typed is lost when the table changes. */
function renderMe(state, local, actions) {
  const { game } = state;
  const { result } = game;
  const host = state.lobby.hostId === state.me;
  const speaking = game.phase === 'CLUES' && game.turn;
  $('liar-me').classList.toggle('active', game.turn);
  $('liar-word').replaceChildren(h('span', { textContent: 'Your word' }), h('strong', { textContent: game.word }));

  $('clue-form').hidden = !speaking;
  for (const b of $('clue-form').querySelectorAll('button')) b.disabled = local.waiting;
  $('liar-next').hidden = !(result && host);

  const left = game.players.filter(p => !p.voted).length;
  $('liar-prompt').replaceChildren(...result ? [host ? 'Play another round?' : `Waiting for ${playerName(state, state.lobby.hostId)} to start the next round`]
    : speaking ? ['Your turn. Describe it without saying the word ', clock()]
    : game.phase === 'CLUES' ? [`${playerName(state, game.current)} to give a clue`]
    : game.turn ? ['Choose who has the different word ', clock()]
    : [`${game.myVote ? `You voted for ${playerName(state, game.myVote)}` : 'You did not vote'}. Waiting for ${left} more `, clock()]);

  const voting = game.phase === 'VOTE' && game.turn;
  const picked = voting && local.pick && playerName(state, local.pick);
  $('liar-buttons').replaceChildren(...voting ? [
    Object.assign(button(picked ? `Vote for ${picked}` : 'Vote', () => actions.liar('Vote', { playerId: local.pick }), ''), { disabled: !picked || local.waiting }),
    Object.assign(button('Skip my vote', () => actions.liar('Vote', { playerId: null }), 'quiet'), { disabled: local.waiting }),
  ] : []);
}

export function soundFor(type, data, me) {
  switch (type) {
    case 'RoundBegan': return 'deal';
    case 'ClueGiven': return 'card';
    case 'VoteCast': return 'chip';
    case 'LiarRevealed': {
      const { liarId, caught, liarLeft, votes } = data.result;
      if (liarLeft) return 'reverse';
      return (liarId === me ? !caught : votes[me] === liarId) ? 'win' : 'lose';
    }
    case 'LiarOver': return data.winnerIds.includes(me) ? 'win' : null;
    case 'ChatMessage': return data.playerId === me ? null : 'chat';
    default: return null;
  }
}
