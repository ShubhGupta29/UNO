// Every sound is synthesized here with Web Audio, so there are no audio files to load.

const MUTED = 'uno.muted';
const VOLUME = 1; // single sounds peak near 0.5, leaving room for overlaps

/** Which sound a server message makes, or null. Pure, so it can be tested in Node. */
export function soundFor(type, data, me) {
  switch (type) {
    case 'RoundStarted': return 'deal';
    case 'YourTurn': return data.phase === 'PLAY_DRAWN' ? null : 'turn'; // still the same turn
    case 'CardPlayed': return data.card.value.startsWith('WILD') ? 'wild' : 'card';
    case 'CardsDrawn': return data.count > 1 ? 'penalty' : data.count ? 'draw' : null;
    case 'PlayerSkipped': return data.playerId === me ? 'skipped' : null;
    case 'DirectionChanged': return 'reverse';
    case 'UnoCalled': return 'uno';
    case 'UnoCaught': return 'caught';
    case 'PlayerFinished': return data.playerId === me ? 'win' : 'reverse';
    case 'RoundOver': return data.winnerId === me ? 'win' : 'lose';
    case 'ChatMessage': return data.playerId === me ? null : 'chat';
    default: return null;
  }
}

function tone(ctx, out, { at = 0, from, to = from, length = 0.15, gain = 0.3, wave = 'triangle' }) {
  const start = ctx.currentTime + at;
  const osc = ctx.createOscillator();
  const level = ctx.createGain();
  osc.type = wave;
  osc.frequency.setValueAtTime(from, start);
  osc.frequency.exponentialRampToValueAtTime(to, start + length);
  level.gain.setValueAtTime(0.0001, start);
  level.gain.exponentialRampToValueAtTime(gain, start + 0.012);
  level.gain.exponentialRampToValueAtTime(0.0001, start + length);
  osc.connect(level).connect(out);
  osc.start(start);
  osc.stop(start + length + 0.02);
}

/** A short burst of filtered noise: a card sliding over felt. */
function swish(ctx, out, { at = 0, pitch = 2400, length = 0.09, gain = 0.5 }) {
  const start = ctx.currentTime + at;
  const buffer = ctx.createBuffer(1, Math.ceil(ctx.sampleRate * length), ctx.sampleRate);
  const samples = buffer.getChannelData(0);
  for (let i = 0; i < samples.length; i++) samples[i] = (Math.random() * 2 - 1) * (1 - i / samples.length) ** 2;
  const source = ctx.createBufferSource();
  const filter = ctx.createBiquadFilter();
  const level = ctx.createGain();
  source.buffer = buffer;
  filter.type = 'bandpass';
  filter.frequency.value = pitch;
  level.gain.value = gain;
  source.connect(filter).connect(level).connect(out);
  source.start(start);
}

const notes = (ctx, out, list, step, options) =>
  list.forEach((from, i) => tone(ctx, out, { at: i * step, from, ...options }));

const SOUNDS = {
  card(c, o) { swish(c, o, {}); tone(c, o, { from: 190, to: 90, length: 0.09, gain: 0.35, wave: 'sine' }); },
  draw(c, o) { swish(c, o, { pitch: 1500, length: 0.14, gain: 0.6 }); },
  deal(c, o) { for (let i = 0; i < 10; i++) swish(c, o, { at: i * 0.11, pitch: 1700 + (i % 3) * 350, gain: 0.4 }); },
  penalty(c, o) { for (let i = 0; i < 3; i++) swish(c, o, { at: i * 0.08, pitch: 1400 }); tone(c, o, { at: 0.1, from: 300, to: 170, length: 0.3 }); },
  wild(c, o) { swish(c, o, {}); notes(c, o, [523, 659, 784, 1047], 0.055, { length: 0.16, gain: 0.2 }); },
  reverse(c, o) { tone(c, o, { from: 600, to: 330, length: 0.12, gain: 0.18 }); tone(c, o, { at: 0.12, from: 330, to: 600, length: 0.14, gain: 0.18 }); },
  skipped(c, o) { notes(c, o, [330, 247], 0.13, { length: 0.17 }); },
  turn(c, o) { notes(c, o, [659, 880], 0.11, { length: 0.26, gain: 0.28, wave: 'sine' }); },
  uno(c, o) { notes(c, o, [784, 784, 1175], 0.1, { length: 0.22, gain: 0.32 }); },
  caught(c, o) { notes(c, o, [440, 415, 349], 0.11, { length: 0.2 }); },
  win(c, o) { notes(c, o, [523, 659, 784, 1047, 1319], 0.11, { length: 0.38, gain: 0.26 }); },
  lose(c, o) { notes(c, o, [392, 349, 294], 0.17, { length: 0.32, gain: 0.2 }); },
  chip(c, o) { for (const at of [0, 0.05, 0.11]) tone(c, o, { at, from: 2300 + at * 4000, to: 1700, length: 0.05, gain: 0.16 }); },
  chat(c, o) { tone(c, o, { from: 988, to: 1175, length: 0.1, gain: 0.14, wave: 'sine' }); },
  tick(c, o) { tone(c, o, { from: 1250, length: 0.045, gain: 0.2, wave: 'sine' }); },
};

export const soundNames = Object.keys(SOUNDS);

/** Renders one sound into any audio context. */
export function synthesize(name, ctx) {
  const out = ctx.createGain();
  out.gain.value = VOLUME;
  out.connect(ctx.destination);
  SOUNDS[name](ctx, out);
}

let context;
let muted = globalThis.localStorage?.getItem(MUTED) === '1';

export const isMuted = () => muted;

export function toggleMute() {
  muted = !muted;
  localStorage.setItem(MUTED, muted ? '1' : '0');
  if (!muted) play('turn');
}

export function play(name) {
  if (name && !muted && context?.state === 'running') synthesize(name, context);
}

/** Browsers stay silent until the first click or key press, so audio starts there. */
export function unlockOnFirstGesture() {
  const unlock = () => {
    context ??= new AudioContext();
    if (context.state !== 'running') context.resume();
  };
  addEventListener('pointerdown', unlock, true);
  addEventListener('keydown', unlock, true);
}
