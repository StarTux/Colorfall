# Colorfall

Colorfall is a Cavetale minigame for Minecraft. Find the color shown in the boss bar and get onto a matching block before the floor disappears. The last player with a life left wins.

## How to play

Join the lobby and vote for a map. Each round starts with a freshly colored floor. **Look for particles and glowing outlines** to find safe blocks. Watch for reshuffles, especially if you've already found a good spot.

You start with three lives by default. Fall into the void and you lose a life. If you have lives left, you spectate until the next round. Once you're out, you can help choose the next special round.

Rounds start at 15 seconds and get one second shorter every three rounds, down to seven seconds. Safe blocks become scarce as the game goes on. If time runs out without a winner, the match ends in a draw.

## Powerups

Pick up glowing items around the arena and right-click to use them. A safe tile with **golden particles** is a Golden Block. Stand on it when the floor drops to earn a bonus powerup. Everyone sharing the tile gets a reward.

| Powerup | Effect |
| --- | --- |
| Ender Pearl | Teleport to another part of the arena. |
| Feather | Jump up and forward, even while falling. |
| Paintbrush | Repaint a tile in the brush's color until the next shuffle or round. |
| Hourglass | Give everyone five more seconds. |
| Randomizer | Shuffle the floor while keeping the same target color. |
| Snowball | Knock another player off their block. |
| Magnet | Pull players within eight blocks toward you. |
| Anchor | Resist knockback and Magnets for five seconds. |
| Extra Life | Consume a Heart to gain one life, even above your starting total. |

Hearts are exclusive to Golden Blocks. Each reward has a 5% chance to be a Heart until you've earned one that game. The limit applies only to drops.

## Special rounds

Every fifth round has a special rule. Voting opens two rounds ahead. Spectators can click the chat invitation or use `/cf vote` to choose between three rules, change their vote, or abstain. Ties are settled randomly. If nobody votes, the game picks one of the three.

| Round | What changes |
| --- | --- |
| Memory Round | Study the highlighted safe tiles for five seconds before they turn gray. Right-click a gray tile for a private color, sound, and Safe or Unsafe message. Aim away from tiles to use items. |
| Blackout | Darkness limits your view. Look for particles to find safe tiles without glowing outlines. |
| Disco Fever | The floor reshuffles every two seconds until the final three seconds. |
| Low Gravity | Jump higher and fall slowly. |
| Need for Speed | Everyone gets Speed III. |
| Snowball Frenzy | Throw unlimited snowballs until the floor drops. |
| Jackpot | Double the usual powerup drops and up to five Golden Blocks. |

## Running a game

Colorfall uses Creative for maps and map voting. Automatic voting starts with at least two active lobby players and targets groups of six.

Administrators with `colorfall.admin` can use `/colorfalladmin` or `/cfa`.

| Command | Action |
| --- | --- |
| `/cfa start <map>` | Start a confirmed Colorfall map with the lobby players. |
| `/cfa test <map>` | Test a Colorfall map with the lobby players, including unconfirmed maps. |
| `/cfa stop` | Stop the game in your current world. |
| `/cfa item <item>` | Give yourself a powerup in-game. Use tab completion for item names. |
| `/cfa pause true` or `false` | Pause or resume automatic map voting. |
| `/cfa event true` or `false` | Toggle event scoring and the smaller share of safe blocks. |

## Building and configuration

Build with `mvn clean package` in a Cavetale development environment. The plugin JAR is written to `target/Colorfall.jar`. See [plugin.yml](src/main/resources/plugin.yml) for the Paper API version and required plugins.

[config.yml](src/main/resources/config.yml) controls starting lives, reconnect grace, and match timers. The default match limit is 20 minutes. Set `general.startedDuration` to `0` for unlimited play. [RoundBalancing.java](src/main/java/io/github/feydk/colorfall/RoundBalancing.java) controls round duration, safe-block density, reshuffle chances, and powerup drops.
