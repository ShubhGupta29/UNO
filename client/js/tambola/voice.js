// Calls the numbers aloud with the browser's own speech, the way a caller does: "four, two. Forty two".

export const callText = n => n < 10 ? `Only number ${n}` : `${Math.floor(n / 10)}, ${n % 10}. ${n}`;

export function callNumber(n) {
  if (!('speechSynthesis' in window)) return;
  speechSynthesis.cancel(); // never fall behind the game
  const words = new SpeechSynthesisUtterance(callText(n));
  words.lang = 'en-IN';
  words.rate = 1.1;
  speechSynthesis.speak(words);
}

export const hush = () => window.speechSynthesis?.cancel();
