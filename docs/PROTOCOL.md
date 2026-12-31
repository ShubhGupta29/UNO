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
| `CreateLobby` | `gameId`, `playerName`, `options` | `gameId` is `"uno"`, `"tambola"` or `"teenpatti"`. You become host. |
| `JoinLobby` | `lobbyCode`, `playerName` | Only before the game starts. Names are unique per lobby, 20 characters at most. |
| `Reconnect` | `sessionToken` | Takes your seat back after a drop, or after leaving during a game. |
| `StartGame` | `seats` (optional) | Host only. UNO needs 3 to 7 players, Tambola 2 to 20, Teen Patti 2 to 6, Liar 3 to 10 (people only). With `seats`, computers fill the table up to that many players. Without it, only people play. |
| `Chat` | `text`, `toPlayerId` | 1 to 300 characters. Leave `toPlayerId` out for the group, or set it for a private message. Works before, during and after a game. |
| `RequestState` | | Asks for a full `State`. |
| `LeaveLobby` | | Gives up your seat. During a game it is kept for 5 minutes. |
| `Ping` | | Send every 15 s; a socket silent for 90 s is closed. |

### Server to client

| Type | To | Data |
|---|---|---|
| `LobbyJoined` | You | `playerId`, `sessionToken`, `lobby`, `chatHistory` (last 50) |
| `LobbyUpdated` | All | `event`, `playerId`, `lobby`. Events: `JOINED` `LEFT` `DISCONNECTED` `AWAY` `RECONNECTED` `GAME_STARTED` `GAME_FINISHED` |
| `LobbyLeft` | You | `lobbyCode`, `seatKept`: `Reconnect` still works for now |
| `ChatMessage` | All, or just the two players if private | `playerId`, `name`, `text`, `sentAt`, `toPlayerId` (`null` for the group) |
| `State` | You | `lobby`, `timerMs`, `game` (each game's is below) |
| `Pong` | You | `serverTime` |
| `Error` | You | `code`, `message`, `request` (the type that was refused) |

`lobby` is `{ lobbyCode, gameId, status: WAITING|PLAYING, hostId, minPlayers, maxPlayers, computersAllowed, players: [{ playerId, name, connected, computer, away }] }`. Computers keep their seats between matches until the next `StartGame`, or until a person joining needs the seat. They never host or chat, and a lobby closes when its last person leaves.

**Away players.** A player who leaves during a game, or drops for 60 s, is `away`: the computer plays for them, and if they were host someone else becomes host. `Reconnect` brings them back. After 5 more minutes, or when the game ends, they are removed (`LEFT`).

## UNO messages

A card is `{ "id": 42, "color": "RED", "value": "SEVEN" }`.
Colors: `RED` `YELLOW` `GREEN` `BLUE`, or `null` for wild cards.
Values: `ZERO` to `NINE`, `SKIP`, `REVERSE`, `DRAW_TWO`, `WILD`, `WILD_DRAW_FOUR`.

`CreateLobby` options for UNO: `{ "targetScore": 500 }` (1 to 1000; 1 means a single round), or `{ "positions": true }` to play one deal on until everyone has a place.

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
| `RoundStarted` | All | `round`, `positions`, `dealerId`, `topCard`, `color`, `direction`, `cardCounts` |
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
| `PlayerFinished` | All | `playerId`, `place` (playing for places only) |
| `GameOver` | All | `winnerId`, `scores`, `places` (first to last; empty when playing for points) |

`phase`: `PLAY`, `PLAY_DRAWN` (play the drawn card or pass), `CHOOSE_COLOR`, `RESPOND_DRAW_FOUR`, `ROUND_OVER`.

`CardsDrawn.reason`: `TURN`, `DRAW_TWO`, `DRAW_FOUR`, `CHALLENGE_WON`, `CHALLENGE_LOST`, `UNO_PENALTY`.

`State.game`: `round`, `phase`, `currentPlayerId`, `direction`, `topCard`, `color`, `drawPileCount`, `unoCatchableId`, `targetScore`, `positions`, `places` (who is out so far), `players` still holding cards (`playerId`, `cardCount`, `score`), and your own `hand`, `playableCardIds` and `canDraw`.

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
- **For places:** a player with no cards takes the next place and the rest play on. Their last action card still takes effect. The last one holding cards comes last.
- With two players left, Reverse acts as Skip.

Engine rules, for online play:

- 20 s per turn. On timeout the server draws and passes, accepts the Draw Four, or picks a random color.
- The timer plays for a dropped player for 60 s, then the computer does (see Away players). When they are removed, their cards go under the draw pile.
- If only one player remains, they win.

## Tambola messages

Tambola has no `CreateLobby` options.

Prizes: `EARLY_FIVE` (10 points), `TOP_LINE`, `MIDDLE_LINE`, `BOTTOM_LINE`, `FOUR_CORNERS` (15 each), `FULL_HOUSE` (30).

### Client to server

| Type | Data | When |
|---|---|---|
| `CallNumber` | | Host only: rolls out the next number. If the host leaves, the next host takes over. |
| `MarkNumber` | `number` | The number is on your ticket and has been called, at any time since. |
| `ClaimPrize` | `prize` | You have marked every number it needs and nobody has won it. |

### Server to client

| Type | To | Data |
|---|---|---|
| `CallingStarted` | All | `prizes` |
| `TicketDealt` | **You** | `ticket`: three rows of nine numbers, `0` for a blank |
| `NumberCalled` | All | `number`, `count` |
| `Marked` | **You** | `marked` (all your marks), `claimable` (open prizes you can claim now) |
| `PrizeWon` | All | `prize`, `playerId`, `points`, `scores` |
| `LastClaims` | All | `closesMs`: all 90 are out |
| `TambolaOver` | All | `winnerIds` (several on a tie, none if no prize was won), `prizes`, `scores` |

`prizes` is a list of `{ prize, points, winnerId }`.

`State.game`: `called`, `prizes`, `scores`, and your own `ticket`, `marked` and `claimable`.

### Tambola rules in force

- The host calls the numbers, at whatever pace suits the table.
- One ticket each: 15 numbers, five in every row, at least one in every column.
- You mark your own numbers. The server never marks for you or tells you that you missed one.
- The first valid claim to arrive wins the prize. A claim that is not complete is refused, with no penalty.
- Four Corners are the first and last numbers of the top and bottom rows.
- Full House ends the game. Otherwise it ends 20 s after the 90th number.
- Most points wins. If only one player remains, the game ends.

## Teen Patti messages

`CreateLobby` options for Teen Patti: `{ "hands": 10 }` (1 to 50), or `{ "cash": true }` for a cash table (see below).

A card is `{ "rank": 14, "suit": "SPADES" }`. Ranks run from 2 to 14 (11 Jack, 12 Queen, 13 King, 14 Ace). Suits: `SPADES` `HEARTS` `CLUBS` `DIAMONDS`.

### Client to server

| Type | Data | When |
|---|---|---|
| `SeeCards` | | You are still blind. Any time in a hand, not only on your turn. |
| `Bet` | `raise` | Your turn. `raise: true` doubles the stake. |
| `Pack` | | Your turn. |
| `Show` | | Your turn, when `options.show` has a price. |
| `AskSideShow` | | Your turn, when `options.sideShow` has a price. |
| `AnswerSideShow` | `accept` | You are `sideShow.targetId`. |
| `DealNextHand` | | Cash table, between hands, host only. |
| `EndGame` | | Cash table, between hands, host only. |

### Server to client

The small messages say what just happened. `Table` follows each change with everything you may see, so a client can draw from `Table` alone.

| Type | To | Data |
|---|---|---|
| `HandDealt` | All | `hand`, `dealerId`, `boot`, `playerIds` |
| `CardsSeen` | All | `playerId`. Never which cards. |
| `BetPlaced` | All | `playerId`, `amount`, `blind`, `raised`, `allIn` |
| `PlayerPacked` | All | `playerId` |
| `ShowCalled` | All | `playerId`, `amount` |
| `SideShowAsked` | All | `playerId`, `targetId`, `amount` |
| `SideShowAnswered` | All | `playerId`, `targetId`, `accepted`, `packedId` (`null` if refused) |
| `HandOver` | All | `result` |
| `TeenPattiOver` | All | `winnerIds` (several on a tie, none at a cash table), `chips`, `handsWon` |
| `Table` | **You** | `timerMs`, `table` |

`table`, and `State.game`: `cash`, `hand`, `hands`, `phase` (`BETTING` `SIDE_SHOW` `HAND_OVER`), `dealerId`, `currentPlayerId`, `boot`, `stake`, `pot`, `potLimit`, `players`, `options`, `sideShow`, `result`.

- `players`: `{ playerId, chips, bet, handsWon, status, cards, handType }`. `status` is `BLIND` `SEEN` `PACKED` or `OUT`. `cards` and `handType` are `null` unless you may see them.
- `options`, only on your turn: `{ bet, allIn, raise, show, sideShow, sideShowId }`. Each is a price; `null` means not allowed.
- `sideShow`: `{ playerId, targetId }` while an answer is awaited.
- `result`, once the hand is over: `{ winnerIds, pot, reason }`. `reason` is `ALL_PACKED` `SHOW` `ALL_IN` or `POT_LIMIT`.
- `handType`, weakest first: `HIGH_CARD` `PAIR` `COLOR` `SEQUENCE` `PURE_SEQUENCE` `TRAIL`.

### Teen Patti rules in force

Chips are for play only. Everyone starts a match with 1000, and nothing is kept afterwards.

- Everyone pays a boot of 10 and gets three cards face down. Play starts after the dealer.
- **Winning hands**, best first: trail (three of a kind), pure sequence (a run in one suit), sequence, color (one suit), pair, high card. A-K-Q is the best run and A-2-3 the second best. Suits do not rank.
- A blind player pays the stake. A player who has seen their cards pays double. A raise doubles both.
- **Show:** with two players left, pay and compare. A seen player cannot call it while the other is still blind. The caller loses a tie.
- **Side show:** with three or more left, a seen player may pay and ask the player before them, if also seen, to compare in private. The weaker hand packs, and the asker packs on a tie. It may be refused.

Engine rules, for online play:

- 25 s per turn, then you pack. 12 s to answer a side show, then it is refused.
- **All in:** too few chips for the plain bet? You put in what you have and everyone left shows. The best hand takes the whole pot.
- When the pot reaches 2000, everyone left shows. Equal hands share the pot.
- A player who cannot pay the boot sits out. The match ends after the chosen number of hands, or when only one player can pay. Most chips wins.
- What a leaver has bet stays in the pot.

### Cash tables

Players sit together and bet real money by hand. The server deals, keeps the turns and compares hands, and never knows an amount: every amount in the messages is 0.

- `Bet` means "I have put my money in". There is no `raise`, all in or pot limit; players agree on those aloud.
- Turns last 2 minutes. The host deals each hand with `DealNextHand` and stops with `EndGame`. A table where nobody deals for 10 minutes ends.
- No computers. For an away player the computer only packs, so it never spends their money.

## Liar messages

`CreateLobby` options for `liar`: `{ "genre": "Sports" }`, a key of `liar-words.json`. Without it, every round takes a random genre.

| You send | Data | When |
|---|---|---|
| `GiveClue` | `text` (60 characters at most; null when said aloud) | Your turn |
| `Vote` | `playerId`, or null for nobody | Once, while voting |
| `NextRound` | `genre` (null keeps the last choice, `""` means any) | Between rounds, host only |
| `EndGame` | | Between rounds, host only |

| You receive | Who | Data |
|---|---|---|
| `RoundBegan` | All | `round`, `genre` |
| `ClueGiven` | All | `playerId`, `clue` (empty when said aloud or skipped) |
| `VotingBegan` | All | |
| `VoteCast` | All | `playerId`; never says for whom |
| `LiarRevealed` | All | `result` |
| `Table` | You | `timerMs`, `table`; sent after every change |
| `LiarOver` | All | `winnerIds`, `scores` |

`State.game` and `Table.table`: `round`, `genre`, `phase` (`CLUES`, `VOTE`, `RESULT`), `clueRound`, `clueRounds`, `currentPlayerId`, `players` (`{ playerId, score, clues, voted }`, in speaking order), `word` (yours), `myVote`, `result`.

`result` is null until the vote ends, then `{ liarId, word, liarWord, votes, caught, liarLeft }`. Until then nothing tells any player, the liar included, whose word is different.

- Two clues each, 60 s a clue, then 2 minutes to vote. A clue that runs out of time is skipped.
- The liar is caught with more votes than anyone else. A tie lets them go.
- A right vote scores 1. A liar who gets away scores 2. If the liar leaves, the round ends without points.
- For an away player the server skips the clue and votes for nobody.
- With fewer than 3 players left, or 10 minutes without a new round, the game ends.

## Client notes

- To rejoin after `LobbyLeft` with `seatKept`, send `Reconnect` instead of `JoinLobby`. The browser client remembers its last ten seats by table code and name.
- Keep `sessionToken` in `sessionStorage` and send `Reconnect` when the socket drops.
- Do not reconnect automatically after close code 1000: the seat was opened in another tab, or this client fell too far behind.
- Render chat and names as text, never as HTML. The server passes them through as typed.
- Match cards by `id`, and pick artwork by `color` and `value`.

## Error codes

Lobby: `BAD_NAME` `NAME_TAKEN` `LOBBY_NOT_FOUND` `LOBBY_FULL` `GAME_IN_PROGRESS` `NOT_ENOUGH_PLAYERS` `NOT_HOST` `NOT_IN_LOBBY` `ALREADY_IN_LOBBY` `GAME_NOT_STARTED` `SESSION_EXPIRED` `UNKNOWN_GAME` `BAD_OPTIONS` `BAD_CHAT` `UNKNOWN_PLAYER` `SERVER_FULL`

General: `BAD_MESSAGE` `UNKNOWN_TYPE` `RATE_LIMITED` `SERVER_ERROR`

UNO: `NOT_YOUR_TURN` `WRONG_PHASE` `CARD_NOT_IN_HAND` `CARD_NOT_PLAYABLE` `ONLY_DRAWN_CARD` `MUST_PLAY` `COLOR_REQUIRED` `CANNOT_CALL_UNO` `NOTHING_TO_CATCH` `NOT_PLAYING`

Tambola: `NOT_HOST` `ALL_CALLED` `NOT_ON_TICKET` `NOT_CALLED` `NOT_COMPLETE` `PRIZE_TAKEN` `NOT_PLAYING`

Teen Patti: `NOT_YOUR_TURN` `CANNOT_SEE` `NOT_ENOUGH_CHIPS` `CANNOT_SHOW` `CANNOT_SIDE_SHOW` `NOT_ASKED` `CANNOT_DEAL` `NOT_HOST` `NOT_PLAYING`

Liar: `NOT_YOUR_TURN` `BAD_CLUE` `WORD_IN_CLUE` `NOT_VOTING` `ALREADY_VOTED` `BAD_VOTE` `ROUND_RUNNING` `NOT_HOST` `NOT_PLAYING`
