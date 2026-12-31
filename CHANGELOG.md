# Changelog

## [0.6.0] - 2026-12-31

### Added
- The table code is in the header for every player, before and during a game. Clicking it copies the invite link.
- `GameContext.hostId`, so a game can give the host a special role.

### Changed
- Tambola numbers no longer come on a timer. The host rolls out each one with a "Call next number" button (`CallNumber`).

### Removed
- Tambola's `callSeconds` option, the `tambola.first-call-delay` and `tambola.call-time` settings, and `firstCallMs` and `nextCallMs` in its messages.

## [0.5.0] - 2026-12-31

### Added
- Teen Patti screen: players around a felt table, the pot in the middle, and your cards and choices below, on desktop and phone.
- A playing-card deck built from one shared frame, and a "Which hand wins?" guide.
- Chips that slide to the pot and to the winner, with a chip sound.

### Changed
- Each game's home-page pictures and options now sit together in `HOME` in `client/js/main.js`.

## [0.4.0] - 2026-12-31

### Added
- Teen Patti in the engine for 2 to 6 players: blind and seen betting, raises, side shows, shows, and a match of 1 to 50 hands with play chips.
- Computer players for Teen Patti.

## [0.3.0] - 2026-12-31

### Added
- The host picks how many other players they want (up to 6 in UNO, 19 in Tambola) and can fill the empty seats with computer players, or start with people only.
- Computer players are labeled at the table and have no private chat.

### Changed
- "Play again" sits above the scores, so it stays in view at a full table.

### Fixed
- A full Tambola table no longer pushes the number board over the ticket.

## [0.2.0] - 2026-12-31

### Added
- Computer players in the engine. `StartGame` takes `seats` and fills the table up to that many players, so one person can play alone.
- `Game.computerMove`, which every game implements for its own computer players. They act only on what a person in that seat could see.
- `computer` on each player in the lobby, and the `engine.computer-think-time` setting.

## [0.1.0] - 2026-12-31

### Added
- Generic multiplayer core: lobbies with join codes, one thread per lobby, chat, reconnects, timers, and a writer thread per socket.
- `GameDefinition` and `Game` interfaces for plugging in further games.
- UNO for 3 to 7 players with the official rules, including Wild Draw Four challenges and UNO catches.
- Tambola for 2 to 20 players: self-marked tickets, six prizes, spoken number calls, and a choice of calling speed.
- Message protocol and new-game guide.
- Browser client in plain JavaScript: table, private hand, other players, reconnect, phone layout.
- Card artwork built from one shared frame, colored in CSS.
- Group and private chat.
- Sounds for dealing, plays, draws, turns, UNO, catches, round results, chat and the last five seconds of a turn, with a mute button.
- Card-by-card dealing, cards that fly from the deck, UNO callouts and a burst when you win a round.
- House rule: a player may draw only without a matching colored card.
- `tools/bots.mjs` for trying the game alone.
