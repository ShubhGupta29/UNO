# Message protocol

One WebSocket per player at `ws://<host>:8080/ws`. Every message, both ways, is:

```json
{ "type": "PlayCard", "data": { "cardId": 42, "chosenColor": null, "callUno": false } }
```

The server owns the game. A client only *asks* ("play card 42"); the server checks the rules and tells everyone what happened. Clients never decide an outcome, and never talk to each other directly.

**All** = everyone in the lobby. **You** = only the player concerned.

## How a game runs

```
Host                      Server                         Other players
 | CreateLobby  --------->  |
 | <------- LobbyJoined     |   (lobbyCode, playerId, sessionToken)
 |                          |  <--------- JoinLobby (lobbyCode)
 | <------- LobbyUpdated ---|---- LobbyUpdated -------->
 | StartGame  ----------->  |   (3 to 7 players)
 | <------- RoundStarted ---|---- RoundStarted -------->   All: top card, dealer
 | <------- Hand            |     Hand ---------------->   You: your 7 cards
 | <------- TurnStarted ----|---- TurnStarted --------->   All: whose turn, how long
 | <------- YourTurn        |                              You: which cards you may play
 | PlayCard ------------->  |
 | <------- CardPlayed -----|---- CardPlayed ---------->   All: the card on the table
 | <------- Hand            |                              You: your remaining cards
 | <------- TurnStarted ----|---- TurnStarted --------->   All: next player
```

## Lobby messages (every game uses these)

### Client to server

| Type | Data | Notes |
|---|---|---|
| `CreateLobby` | `gameId`, `playerName`, `options` | `gameId` is `"uno"` or `"tambola"`. You become host. |
| `JoinLobby` | `lobbyCode`, `playerName` | Only before the game starts. Names are unique per lobby, 20 characters at most. |
| `Reconnect` | `sessionToken` | Takes your seat back after a drop. |
| `StartGame` | `seats` (optional) | Host only. UNO needs 3 to 7 players, Tambola 2 to 20. With `seats`, computers fill the table up to that many players. Without it, only people play. |
| `Chat` | `text`, `toPlayerId` | 1 to 300 characters. Leave `toPlayerId` out for the group, or set it for a private message. Works before, during and after a game. |
| `RequestState` | | Asks for a full `State`. |
| `LeaveLobby` | | Gives up your seat for good. |
| `Ping` | | Send every 15 s; a socket silent for 90 s is closed. |

### Server to client

| Type | To | Data |
|---|---|---|
| `LobbyJoined` | You | `playerId`, `sessionToken`, `lobby`, `chatHistory` (last 50) |
| `LobbyUpdated` | All | `event`, `playerId`, `lobby`. Events: `JOINED` `LEFT` `DISCONNECTED` `RECONNECTED` `GAME_STARTED` `GAME_FINISHED` |
| `LobbyLeft` | You | `lobbyCode` |
| `ChatMessage` | All, or just the two players if private | `playerId`, `name`, `text`, `sentAt`, `toPlayerId` (`null` for the group) |
| `State` | You | `lobby`, `timerMs`, `game` (each game's is below) |
| `Pong` | You | `serverTime` |
| `Error` | You | `code`, `message`, `request` (the type that was refused) |

`lobby` is `{ lobbyCode, gameId, status: WAITING|PLAYING, hostId, minPlayers, maxPlayers, players: [{ playerId, name, connected, computer }] }`. Computers keep their seats between matches until the next `StartGame`, or until a person joining needs the seat. They never host or chat, and a lobby closes when its last person leaves.

## UNO messages

A card is `{ "id": 42, "color": "RED", "value": "SEVEN" }`.
Colors: `RED` `YELLOW` `GREEN` `BLUE`, or `null` for wild cards.
Values: `ZERO` to `NINE`, `SKIP`, `REVERSE`, `DRAW_TWO`, `WILD`, `WILD_DRAW_FOUR`.

`CreateLobby` options for UNO: `{ "targetScore": 500 }` (1 to 1000; 1 means a single round).

### Client to server

| Type | Data | When |
|---|---|---|
| `PlayCard` | `cardId`, `chosenColor`, `callUno` | Your turn. `chosenColor` is required for wilds. Set `callUno` when this leaves you one card. |
| `DrawCard` | | Your turn, when `canDraw` is true: no colored card in your hand matches. |
| `PassTurn` | | You drew a playable card and want to keep it. |
| `ChooseColor` | `color` | The round opened on a Wild and you are first. |
| `RespondDrawFour` | `challenge` | You were hit by a Wild Draw Four: `true` challenges, `false` accepts. |
| `CallUno` | | You are on one card and forgot; valid until caught or the next player acts. |
| `CatchUno` | `playerId` | Anyone else, during that same window. |

### Server to client

| Type | To | Data |
|---|---|---|
| `RoundStarted` | All | `round`, `dealerId`, `topCard`, `color`, `direction`, `cardCounts` |
| `Hand` | **You** | `cards` (full hand), `drawn` (just added) |
| `TurnStarted` | All | `playerId`, `phase`, `turnMs` |
| `YourTurn` | **You** | `phase`, `playableCardIds`, `canDraw` |
| `CardPlayed` | All | `playerId`, `card`, `color` (now in play), `cardsLeft` |
| `CardsDrawn` | All | `playerId`, `count`, `reason`, `cardsLeft`. Never which cards. |
| `TurnPassed` | All | `playerId` |
| `PlayerSkipped` | All | `playerId` |
| `DirectionChanged` | All | `direction`: `1` seating order, `-1` reversed |
| `ColorChosen` | All | `playerId`, `color` (opening Wild only) |
| `ChallengeResult` | All | `challengerId`, `offenderId`, `success` |
| `UnoCalled` | All | `playerId` |
| `UnoCaught` | All | `playerId`, `caughtById` |
| `DeckReshuffled` | All | `drawPileCount` |
| `RoundOver` | All | `winnerId`, `points`, `scores`, `hands` (now revealed), `nextRoundMs` |
| `GameOver` | All | `winnerId`, `scores` |

`phase`: `PLAY`, `PLAY_DRAWN` (play the drawn card or pass), `CHOOSE_COLOR`, `RESPOND_DRAW_FOUR`, `ROUND_OVER`.

`CardsDrawn.reason`: `TURN`, `DRAW_TWO`, `DRAW_FOUR`, `CHALLENGE_WON`, `CHALLENGE_LOST`, `UNO_PENALTY`.

`State.game`: `round`, `phase`, `currentPlayerId`, `direction`, `topCard`, `color`, `drawPileCount`, `unoCatchableId`, `targetScore`, `players` (`playerId`, `cardCount`, `score`), and your own `hand`, `playableCardIds` and `canDraw`.

## UNO rules in force

These follow the official rules, except where marked.

- 7 cards each. Match the color or the value, or play a wild.
- **House rule:** you may draw only when no colored card in your hand matches. Holding a wild does not stop you drawing.
- You draw one card. If it is playable you may play it at once.
- Draw Two and Wild Draw Four do **not** stack.
- Wild Draw Four is legal only if you hold no card of the current color, but the server lets you bluff. The next player may challenge. Caught bluffing: you draw 4 and they take a normal turn. Wrong challenge: they draw 6 and lose the turn.
- One card left without calling UNO, and caught before the next player acts: draw 2.
- A final Draw Two or Wild Draw Four still takes effect before scoring.
- The round winner scores everyone's leftovers: face value, 20 for action cards, 50 for wilds. First to 500 wins.
- With two players left (others quit), Reverse acts as Skip.

Engine rules, for online play:

- 20 s per turn. On timeout the server draws and passes, accepts the Draw Four, or picks a random color.
- A dropped player keeps their seat for 60 s while the timer plays for them, then leaves. Their cards go under the draw pile.
- If only one player remains, they win.

## Tambola messages

`CreateLobby` options for Tambola: `{ "callSeconds": 5 }` (2 to 15).

Prizes: `EARLY_FIVE` (10 points), `TOP_LINE`, `MIDDLE_LINE`, `BOTTOM_LINE`, `FOUR_CORNERS` (15 each), `FULL_HOUSE` (30).

### Client to server

| Type | Data | When |
|---|---|---|
| `MarkNumber` | `number` | The number is on your ticket and has been called, at any time since. |
| `ClaimPrize` | `prize` | You have marked every number it needs and nobody has won it. |

### Server to client

| Type | To | Data |
|---|---|---|
| `CallingStarted` | All | `prizes`, `firstCallMs` |
| `TicketDealt` | **You** | `ticket`: three rows of nine numbers, `0` for a blank |
| `NumberCalled` | All | `number`, `count`, `nextCallMs` |
| `Marked` | **You** | `marked` (all your marks), `claimable` (open prizes you can claim now) |
| `PrizeWon` | All | `prize`, `playerId`, `points`, `scores` |
| `LastClaims` | All | `closesMs`: all 90 are out |
| `TambolaOver` | All | `winnerIds` (several on a tie, none if no prize was won), `prizes`, `scores` |

`prizes` is a list of `{ prize, points, winnerId }`.

`State.game`: `called`, `prizes`, `scores`, and your own `ticket`, `marked` and `claimable`.

### Tambola rules in force

- One ticket each: 15 numbers, five in every row, at least one in every column.
- You mark your own numbers. The server never marks for you or tells you that you missed one.
- The first valid claim to arrive wins the prize. A claim that is not complete is refused, with no penalty.
- Four Corners are the first and last numbers of the top and bottom rows.
- Full House ends the game. Otherwise it ends 20 s after the 90th number.
- Most points wins. If only one player remains, the game ends.

## Client notes

- Keep `sessionToken` in `sessionStorage` and send `Reconnect` when the socket drops.
- Do not reconnect automatically after close code 1000: the seat was opened in another tab, or this client fell too far behind.
- Render chat and names as text, never as HTML. The server passes them through as typed.
- Match cards by `id`, and pick artwork by `color` and `value`.

## Error codes

Lobby: `BAD_NAME` `NAME_TAKEN` `LOBBY_NOT_FOUND` `LOBBY_FULL` `GAME_IN_PROGRESS` `NOT_ENOUGH_PLAYERS` `NOT_HOST` `NOT_IN_LOBBY` `ALREADY_IN_LOBBY` `GAME_NOT_STARTED` `SESSION_EXPIRED` `UNKNOWN_GAME` `BAD_OPTIONS` `BAD_CHAT` `UNKNOWN_PLAYER` `SERVER_FULL`

General: `BAD_MESSAGE` `UNKNOWN_TYPE` `RATE_LIMITED` `SERVER_ERROR`

UNO: `NOT_YOUR_TURN` `WRONG_PHASE` `CARD_NOT_IN_HAND` `CARD_NOT_PLAYABLE` `ONLY_DRAWN_CARD` `MUST_PLAY` `COLOR_REQUIRED` `CANNOT_CALL_UNO` `NOTHING_TO_CATCH` `NOT_PLAYING`

Tambola: `NOT_ON_TICKET` `NOT_CALLED` `NOT_COMPLETE` `PRIZE_TAKEN` `NOT_PLAYING`
