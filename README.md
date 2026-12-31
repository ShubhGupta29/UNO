# Game night

Multiplayer UNO (3 to 7 players), Tambola (2 to 20), Teen Patti (2 to 6) and Liar (3 to 10), on a Java engine that can host other games too.

- `engine/`: Java 21, Spring Boot, WebSockets
- `client/`: plain HTML, CSS and JavaScript, no build step
- `tools/bots.mjs`: players that join over a real connection, for testing
- [docs/PROTOCOL.md](docs/PROTOCOL.md): every message, and how a game runs
- [docs/ADDING-A-GAME.md](docs/ADDING-A-GAME.md): how to plug in another game

## Run

### With Docker

Needs only Docker, not Java. From the project folder:

```powershell
docker build -t game-night .
```

```powershell
docker run --rm -p 8080:8080 game-night
```

Open <http://localhost:8080>. Ctrl + C stops it. After changing code, build again. If port 8080 is taken, use `-p 8081:8080` and open port 8081.

### With Java 21

Best while developing, because client edits show on refresh. From `engine/`:

```powershell
.\mvnw.cmd spring-boot:run
```

### Play

Open <http://localhost:8080>, enter a name and open a table. Friends on the same network can use `http://<your IP>:8080` and the table code. Each browser tab is its own player.

To play alone, or with fewer friends than you want, the host picks how many other players to have and starts with computer players in the empty seats. A friend who joins between games takes a computer's seat when the table is full.

If someone leaves by mistake, they can rejoin with the same table code and name, in the same browser, for 5 minutes. The computer plays for them until then.

**UNO** can be played for places (1st, 2nd, 3rd and so on), for a single round, or to 200 or 500 points.

**Teen Patti** can be played with play chips, or with your own cash. With cash you sit together and bet by hand; the app only deals the cards, keeps the turns and says who won. It never handles or records money.

**Liar** is a word game for 3 to 10 people. Everyone gets the same secret word except one player, who gets a similar one, and nobody is told who that is. Each player gives two clues, typed or said aloud, then everyone votes for the liar. A right vote scores 1 point, and a liar who gets away scores 2. The words are in `engine/src/main/resources/liar-words.json`, by genre.

To test UNO or Tambola with two extra players over real connections:

```powershell
node tools/bots.mjs <TABLE CODE> 2
```

Settings are in `engine/src/main/resources/application.yml`; set `PORT` and `ALLOWED_ORIGINS` through the environment (`docker run -e NAME=value`).

## Cards

All cards share one frame in `client/assets/cards.svg`. A card's color is a CSS class (`.c-RED` and so on in `client/css/style.css`) and its value picks a symbol, so a new color or value needs no new card image. Teen Patti's playing cards work the same way, from `client/assets/playing-cards.svg`.

## Sound and motion

Tambola numbers are read aloud by the browser's own voice. All other sounds are synthesized in `client/js/sound.js`, so there are no audio files. They start after the first click, because browsers block audio before that. The speaker button mutes them and is remembered. All motion is switched off for people whose system asks for reduced motion.

## Test

From `engine/`:

```powershell
.\mvnw.cmd test
```

From the project folder:

```powershell
node --test client/test/state.test.mjs client/test/tambola.test.mjs client/test/teenpatti.test.mjs
```

## Version history

- **0.8.0**: Liar, a word game of clues and votes.
- **0.7.0**: Rejoin after leaving, UNO for places, Teen Patti with your own cash, and a new responsive design.
- **0.6.0**: The host calls Tambola numbers with a button; the table code is always in the header.
- **0.5.0**: Teen Patti table screen.
- **0.4.0**: Teen Patti in the engine.
- **0.3.0**: Choose the table size and fill empty seats with computers, so you can play alone.
- **0.2.0**: Computer players in the engine.
- **0.1.0**: Generic multiplayer engine with UNO and Tambola, and a browser client.
