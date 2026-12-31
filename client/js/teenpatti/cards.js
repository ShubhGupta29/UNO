// Teen Patti's playing cards: one frame from assets/playing-cards.svg, with the rank written on top.

const SHEET = 'assets/playing-cards.svg';
const NS = 'http://www.w3.org/2000/svg';
const LETTERS = { 11: 'J', 12: 'Q', 13: 'K', 14: 'A' };

export const rankName = rank => LETTERS[rank] ?? String(rank);

function make(tag, attributes, text) {
  const el = document.createElementNS(NS, tag);
  Object.entries(attributes).forEach(([k, v]) => el.setAttribute(k, v));
  if (text) el.textContent = text;
  return el;
}

const use = (symbol, x, y, width, height = width) => make('use', { href: `${SHEET}#${symbol}`, x, y, width, height });

function svg(className, label) {
  return make('svg', { viewBox: '0 0 120 180', class: `card ${className}`, role: 'img', 'aria-label': label });
}

export function cardFace({ rank, suit }) {
  const el = svg(`suit-${suit}`, `${rankName(rank)} of ${suit.toLowerCase()}`);
  const court = rank > 10 && rank < 14;
  el.append(use('frame', 0, 0, 120, 180));
  if (court) el.append(use(`court-${rank}`, 27, 44, 66, 40), use(suit, 34, 88, 52));
  else el.append(use(suit, 23, 53, 74));
  for (const turned of [false, true]) {
    const corner = make('g', turned ? { transform: 'rotate(180 60 90)' } : {});
    corner.append(make('text', { x: 22, y: 37, 'text-anchor': 'middle', class: 'rank' }, rankName(rank)), use(suit, 12, 43, 20));
    el.append(corner);
  }
  return el;
}

export function cardBack() {
  const el = svg('', 'Face-down card');
  el.append(use('back', 0, 0, 120, 180));
  return el;
}
