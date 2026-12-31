// Every card is the same frame from assets/cards.svg. The color is only a CSS class; the value picks a symbol.

const SHEET = 'assets/cards.svg';
const NS = 'http://www.w3.org/2000/svg';
const CORNER = new Set(['DRAW_TWO', 'WILD_DRAW_FOUR']); // these have their own corner symbol

function use(symbol, x, y, width, height, turned) {
  const el = document.createElementNS(NS, 'use');
  el.setAttribute('href', `${SHEET}#${symbol}`);
  Object.entries({ x, y, width, height }).forEach(([k, v]) => el.setAttribute(k, v));
  if (turned) el.setAttribute('transform', 'rotate(180 60 90)');
  return el;
}

function svg(className) {
  const el = document.createElementNS(NS, 'svg');
  el.setAttribute('viewBox', '0 0 120 180');
  el.setAttribute('class', `card ${className}`);
  el.setAttribute('aria-hidden', 'true');
  return el;
}

/** color overrides the card's own, so a played wild takes on the color its player chose. */
export function cardFace(card, color = card.color) {
  const el = svg(`c-${color ?? 'WILD'}`);
  const corner = `${CORNER.has(card.value) ? 'i' : 'v'}-${card.value}`;
  el.append(use('frame', 0, 0, 120, 180), use(`v-${card.value}`, 24, 38, 72, 104));
  for (const turned of [false, true]) {
    el.append(use(corner, 12, 13, 19, 29, turned));
    if (color) el.append(use(`s-${color}`, 94, 16, 13, 13, turned));
  }
  return el;
}

export function cardBack() {
  const el = svg('');
  el.append(use('back', 0, 0, 120, 180));
  return el;
}
