// Fills a table with simple players so you can try the game alone.
// Usage: node tools/bots.mjs <TABLE CODE> [how many, default 2] [server, default localhost:8080]
// BOT_MS sets how long they think, default 900.

const [code, count = '2', server = 'localhost:8080'] = process.argv.slice(2);
if (!code) throw new Error('Usage: node tools/bots.mjs <TABLE CODE> [count] [server]');
const THINK = Number(process.env.BOT_MS ?? 900);
const NAMES = ['Asha', 'Ravi', 'Meera', 'Kabir', 'Zoya', 'Dev'];
const COLORS = ['RED', 'YELLOW', 'GREEN', 'BLUE'];
const pick = list => list[Math.floor(Math.random() * list.length)];

for (const name of NAMES.slice(0, Number(count))) {
  const socket = new WebSocket(`ws://${server}/ws`);
  const send = (type, data = {}) => socket.readyState === WebSocket.OPEN && socket.send(JSON.stringify({ type, data }));
  let me;
  let ticket = []; // Tambola only
  socket.onopen = () => send('JoinLobby', { lobbyCode: code, playerName: name });
  socket.onclose = () => console.log(name, 'disconnected');
  setInterval(() => send('Ping'), 15_000);
  socket.onmessage = e => {
    const { type, data } = JSON.parse(e.data);
    if (type === 'Error') console.log(name, data.code, data.message); // PRIZE_TAKEN just means someone was faster
    if (type === 'LobbyJoined') { me = data.playerId; console.log(name, 'joined'); }
    if (type === 'ChatMessage' && data.toPlayerId === me) send('Chat', { text: `You said: ${data.text}`.slice(0, 300), toPlayerId: data.playerId });
    if (type === 'TicketDealt') ticket = data.ticket.flat();
    if (type === 'NumberCalled' && ticket.includes(data.number)) setTimeout(() => send('MarkNumber', { number: data.number }), THINK + Math.random() * THINK);
    if (type === 'Marked') for (const prize of data.claimable) setTimeout(() => send('ClaimPrize', { prize }), THINK + Math.random() * THINK);
    if (type === 'YourTurn') setTimeout(() => {
      if (data.phase === 'CHOOSE_COLOR') send('ChooseColor', { color: pick(COLORS) });
      else if (data.phase === 'RESPOND_DRAW_FOUR') send('RespondDrawFour', { challenge: Math.random() < 0.3 });
      else if (data.playableCardIds.length) send('PlayCard', { cardId: pick(data.playableCardIds), chosenColor: pick(COLORS), callUno: Math.random() < 0.7 });
      else send('DrawCard');
    }, THINK + Math.random() * THINK);
  };
}
