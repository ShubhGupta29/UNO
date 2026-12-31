# Changelog

## [0.8.0] - 2026-12-31

### Added
- Liar, the fourth game (`liar`, 3 to 10 people). Everyone gets the same word except one player, who gets a similar one and is not told. Two clues each, then a vote.
- Nine genres with 14 word pairs each: countries, films, household objects, objects, sports, food, animals, places and jobs. The host can change genre between rounds.
- Clues that contain the player's own word are refused.
- The waiting room lists who has joined, at tables for people only.

## [0.7.0] - 2026-12-31

### Added
- A player who leaves during a game can come back with the same table code and name, or the Rejoin button, for 5 minutes. The computer plays for them meanwhile (`AWAY`, `engine.rejoin-grace`).
- UNO for places: play goes on after the first player is out, until everyone has a position. This is now the default on the home page (`positions` option, `PlayerFinished`).
- Teen Patti with real cash: players bet their own money by hand, and the app deals, keeps the turns and compares hands. The host deals each hand until they stop. People only (`cash` option, `DealNextHand`, `EndGame`, `teenpatti.cash-turn-time`).
- `GameDefinition.computersAllowed`, for tables that only people may join.

### Changed
- New look: one header for all games with a red Leave button in the corner, a color for each game, and a chat panel that can be closed.
- Responsive layouts for phones (upright and sideways), tablets, laptops and large screens.
- After 60 seconds a dropped player is played by the computer instead of losing their seat, and another player becomes host.
- Protocol: `LobbyLeft.seatKept`, `lobby.computersAllowed`, `away` on players, `GameOver.places`, `TeenPattiOver.handsWon`.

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
