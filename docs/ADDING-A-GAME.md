# Adding a game

The engine has two halves:

- `core` and `ws`: sockets, lobbies, chat, reconnects, threads, timers. They know no game.
- `games/<name>`: the rules of one game.

To add a game, create a package under `games` with:

1. **Messages**: one record per message. The record's name is the `type` on the wire.
2. **A `Game`**: `start`, `onAction`, `onTimer`, `onPlayerRemoved`, `stateFor`, and `computerMove`, which says what a computer in a seat wants to do now (null for nothing). The lobby adds the thinking time.
3. **A `GameDefinition`** marked `@Component`: id, player limits, accepted messages, and how to create a match.

Nothing in `core` or `ws` changes. Clients then send `CreateLobby` with the new `gameId`.

Through `GameContext` a game can `broadcast`, `send` to one player, `setTimer`, and `finish`.

## Threading rules

- Each lobby has one thread. Every message, timer and disconnect for that lobby runs on it in turn, so a `Game` needs no locks. Two players acting in the same instant are simply handled one after the other.
- Never block in a `Game` (no HTTP, database or sleep). It would freeze that lobby.
- Each socket has its own writer thread and queue, so one slow player cannot delay the rest.
- To refuse a move, throw `GameException` *before* changing any state.
- Send hidden information only with `send`, never `broadcast`.

## The client side

Tambola is the example to copy: `client/js/tambola/` and `client/css/tambola.css`.

1. Write a reducer that handles your messages and passes the rest to the shared one in `state.js`.
2. Write a `render`, reusing `renderChat`, `lobbyPanel` and `startRow` from `ui.js`.
3. Add an entry to `GAMES` in `main.js`, a choice on the home page, and your sections in `index.html`.

## Two kinds of game, and the next one

| | UNO | Tambola | 3 Patti (not built) |
|---|---|---|---|
| Timer | Turn clock | Calls the next number | Turn clock |
| Private | Hand | Ticket and marks | Hand, once the player looks |
| Player messages | One player acts at a time | Everyone acts at once | `SeeCards`, `Bet`, `Pack`, `SideShow`, `Show` |
| Still needed | | | A chip balance that outlives a match; the core stores nothing today |
