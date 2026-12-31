// One WebSocket, with a heartbeat and automatic reconnect. Knows nothing about the game.

const PING_MS = 15_000;
const SEAT_TAKEN = 1000; // the server closes with this when the seat moved to another tab

export function connect({ onOpen, onMessage, onDown, onReplaced }) {
  const url = `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`;
  let socket;
  let failures = 0;

  function open() {
    socket = new WebSocket(url);
    socket.onopen = () => { failures = 0; onOpen(); };
    socket.onmessage = e => { const { type, data } = JSON.parse(e.data); onMessage(type, data); };
    socket.onclose = e => {
      if (e.code === SEAT_TAKEN) return onReplaced();
      onDown();
      setTimeout(open, Math.min(500 * 2 ** failures++, 5000));
    };
  }

  function send(type, data = {}) {
    if (socket.readyState !== WebSocket.OPEN) return false;
    socket.send(JSON.stringify({ type, data }));
    return true;
  }

  setInterval(() => send('Ping'), PING_MS);
  open();
  return { send, reopen: open };
}
