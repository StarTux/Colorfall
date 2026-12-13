package io.github.feydk.colorfall;

import com.cavetale.core.event.hud.PlayerHudEvent;
import com.cavetale.core.event.hud.PlayerHudPriority;
import com.cavetale.core.event.minigame.MinigameFlag;
import com.cavetale.core.event.minigame.MinigameMatchCompleteEvent;
import com.cavetale.core.event.minigame.MinigameMatchType;
import com.cavetale.core.font.VanillaItems;
import com.cavetale.mytems.Mytems;
import com.winthier.creative.BuildWorld;
import com.winthier.creative.review.MapReview;
import io.github.feydk.colorfall.util.Players;
import io.papermc.paper.datacomponent.DataComponentTypes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Instrument;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Note;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import static com.cavetale.core.font.Unicode.tiny;
import static java.util.Comparator.comparing;
import static net.kyori.adventure.text.Component.empty;
import static net.kyori.adventure.text.Component.newline;
import static net.kyori.adventure.text.Component.space;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.Component.textOfChildren;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;
import static net.kyori.adventure.title.Title.Times.times;

@RequiredArgsConstructor @Getter
public final class ColorfallGame {
    protected final ColorfallPlugin plugin;
    // Stuff for keeping track of the game loop and ticks.
    protected GameState state = GameState.INIT;
    protected RoundState roundState;
    protected BukkitRunnable task;
    protected long ticks;
    protected long stateTicks;
    protected long roundTicks;
    protected long winTicks = -1;
    protected boolean disallowPistons;
    protected long randomizeCooldown = 0;
    protected String joinRandomStat;
    protected GameMap gameMap;
    // Debug stuff.
    protected final List<String> debugStrings = new ArrayList<>();
    protected boolean denyStart = false;
    protected boolean moreThanOnePlayed;
    protected GamePlayer winner;
    protected int currentRoundIdx;
    private RoundBalancing balancing;
    protected long currentRoundDuration;
    private boolean shufflePending;
    protected BlockData currentColor;
    private static final int MEMORY_TICKS = 100;
    private RoundVote vote;
    private SpecialRound specialRound;
    private SpecialRound nextSpecialRound;
    private SpecialRound previousSpecialRound;
    private boolean unexpectedSpeedLogged;
    private final List<Block> goldenBlocks = new ArrayList<>();
    protected boolean obsolete = false;
    @Setter protected boolean test = false;
    protected long secondsLeft; // scoreboard
    private final BossBar bossBar = BossBar.bossBar(Component.text("Colorfall"), 0.0f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
    private final Map<UUID, GamePlayer> gamePlayers = new HashMap<>();

    public String getWorldName() {
        return gameMap.getWorld().getName();
    }

    public static ColorfallGame in(World world) {
        for (ColorfallGame it : ColorfallPlugin.colorfallPlugin().getGames()) {
            if (world.equals(it.getGameMap().getWorld())) return it;
        }
        return null;
    }

    public void enable() {
    }

    public void disable() {
        cleanUpMap();
    }

    public void stop() {
        setState(GameState.INIT);
        cleanUpMap();
        gamePlayers.clear();
    }

    public List<Player> getPresentPlayers() {
        return gameMap.getWorld().getPlayers();
    }

    public GamePlayer getGamePlayer(Player player) {
        GamePlayer gp = gamePlayers.computeIfAbsent(player.getUniqueId(), u -> new GamePlayer(this, u));
        gp.setName(player.getName());
        return gp;
    }

    protected void tick() {
        ticks++;
        for (GamePlayer gp : gamePlayers.values()) {
            if (!gp.isPlayer()) continue;
            final Player player = gp.getPlayer();
            if (player != null && player.getWorld().equals(gameMap.getWorld())) {
                gp.setDisconnectedTicks(0);
                if (state == GameState.COUNTDOWN_TO_START) gp.correctCountdownDrift(player);
            } else {
                gp.setDisconnectedTicks(gp.getDisconnectedTicks() + 1);
                if (gp.getDisconnectedTicks() >= plugin.getDisconnectLimit() * 20L) {
                    gp.type = GamePlayer.PlayerType.SPECTATOR;
                    gp.setEndTime(new Date());
                }
            }
        }
        GameState newState = null;
        if (state == GameState.STARTED) {
            // Check if only one player is left.
            int aliveCount = 0;
            GamePlayer survivor = null;
            for (GamePlayer gp : gamePlayers.values()) {
                if (gp.isAlive() && gp.isPlayer()) {
                    survivor = gp;
                    aliveCount += 1;
                }
            }
            // There will only be picked a winner if there were
            // more than one player playing. Meaning that a SP
            // game shouldn't be rewarded with a win.
            if (!test && aliveCount == 1 && survivor != null && survivor.getDisconnectedTicks() == 0 && moreThanOnePlayed) {
                // Consider this scenario: 2 players left
                // alive, both with 1 life left.  Both of them
                // falls about at the same time, but one
                // reaches the void slightly before the other.
                // This should be declared a draw, but without
                // the code below, whoever reaches the void
                // last will win.  So I'm trying to prevent
                // that by waiting a few secs, then see if the
                // 'winner' is actually still alive.
                if (winTicks == -1) {
                    winTicks = 0;
                } else {
                    winTicks++;
                    if (winTicks >= 80) {
                        if (survivor.isAlive()) {
                            winner = survivor;
                            survivor.setWinner();
                            survivor.setEndTime(new Date());
                            survivor.addRound();
                            newState = GameState.END;
                            if (plugin.saveState.event) {
                                List<String> titles = List.of("Colorful",
                                                              "Technicolor",
                                                              "Prismatic",
                                                              "Pastel",
                                                              "Spectral");
                                String cmd = "titles unlockset " + winner.getName() + " " + String.join(" ", titles);
                                plugin.getLogger().info("Running command: " + cmd);
                                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
                            }
                        }
                    }
                }
            } else {
                winTicks = -1;
                if (aliveCount == 0) {
                    winner = null;
                    newState = GameState.END;
                }
            }
            if (randomizeCooldown > 0) {
                randomizeCooldown--;
            }
        }
        if (newState == null) {
            newState = tickState(state);
        }
        if (newState != null && state != newState) {
            onStateChange(state, newState);
            state = newState;
        }
    }

    private void onStateChange(GameState oldState, GameState newState) {
        plugin.getLogger().info("[" + gameMap.getWorld().getName() + "] State " + oldState + " => " + newState);
        stateTicks = 0;
        switch (newState) {
        case INIT:
            break;
        case COUNTDOWN_TO_START:
            for (Player player : getPresentPlayers()) {
                final GamePlayer gp = getGamePlayer(player);
                if (!gp.isPlayer()) continue;
                gp.setLives(plugin.getLives());
                player.teleport(gp.getSpawnLocation());
                Players.clearInventory(player);
                gp.lockForCountdown(player);
            }
            break;
        case STARTED:
            moreThanOnePlayed = countActivePlayers() > 1;
            for (Player player : getPresentPlayers()) {
                final GamePlayer gp = getGamePlayer(player);
                if (!gp.isPlayer()) continue;
                gp.releaseCountdownLock(player);
                startPlaying(player, gp);
            }
            break;
        case END:
            clearRoundSpeed();
            // Match complete event
            do {
                MinigameMatchCompleteEvent mmcEvent = new MinigameMatchCompleteEvent(MinigameMatchType.COLORFALL);
                if (plugin.saveState.event) mmcEvent.addFlags(MinigameFlag.EVENT);
                for (GamePlayer gp : gamePlayers.values()) {
                    if (gp.isDidPlay()) mmcEvent.addPlayerUuid(gp.uuid);
                }
                if (winner != null) {
                    mmcEvent.addWinnerUuid(winner.uuid);
                }
                mmcEvent.callEvent();
            } while (false);
            for (Player player : getPresentPlayers()) {
                getGamePlayer(player).setSpectator();
                player.playSound(player.getEyeLocation(), Sound.ENTITY_ENDER_DRAGON_DEATH, SoundCategory.MASTER, 1f, 1f);
            }
            if (roundState == RoundState.REMOVING_BLOCKS) {
                gameMap.restoreBlocks();
            } else {
                gameMap.restorePaintedBlocks();
            }
            // Map Vote
            MapReview.start(gameMap.getWorld(), gameMap.getBuildWorld()).remindAllOnce();
            // Event score and rewards
            if (plugin.saveState.event) {
                final List<GamePlayer> players = new ArrayList<>(gamePlayers.values());
                players.sort(comparing(GamePlayer::getRoundsPlayed).reversed());
                // We give the winner(s) 10 points, the 2nd 7, then 4, then 1.
                int scoreBonus = 10;
                int roundsPlayed = players.isEmpty() ? 0 : players.get(0).getRoundsPlayed();
                for (GamePlayer gp : players) {
                    if (gp.getRoundsPlayed() <= 0) break;
                    if (roundsPlayed != gp.getRoundsPlayed()) {
                        roundsPlayed = gp.getRoundsPlayed();
                        scoreBonus -= 3;
                    }
                    if (scoreBonus > 0) {
                        plugin.getLogger().info(scoreBonus + " bonus score for " + gp.getName());
                        plugin.saveState.addScore(gp.uuid, scoreBonus);
                    }
                }
                plugin.computeHighscore();
            }
        default:
            break;
        }
    }

    RoundVote voteFor(final Player player) {
        return state == GameState.STARTED && getGamePlayer(player).isSpectator() ? vote : null;
    }

    void inviteToVote(final Player player) {
        final RoundVote ballot = voteFor(player);
        if (ballot != null) ballot.invite(player);
    }

    private void finishVote() {
        if (vote == null || (currentRoundIdx + 1) % 5 != 0) return;
        nextSpecialRound = vote.winner();
        previousSpecialRound = nextSpecialRound;
        vote = null;
        for (final Player player : getPresentPlayers()) {
            player.sendMessage(empty());
            player.sendMessage(text("Round " + (currentRoundIdx + 1) + " - " + nextSpecialRound.title, GOLD));
            player.sendMessage(text(nextSpecialRound.description, AQUA));
            player.sendMessage(empty());
            player.playSound(player, Sound.ENTITY_GHAST_SCREAM, SoundCategory.MASTER, 1f, 1f);
        }
    }

    private boolean canPlay(final Player player) {
        final GamePlayer gp = getGamePlayer(player);
        return state == GameState.STARTED && gp.isPlayer() && !gp.diedThisRound()
            && player.getGameMode() == GameMode.ADVENTURE;
    }

    boolean blockUnexpectedSpeed(final Player player, final String cause) {
        if (state != GameState.STARTED || !getGamePlayer(player).isPlayer()) return false;
        if (roundState == RoundState.RUNNING && currentRoundIdx % 5 == 0
            && specialRound == SpecialRound.NEED_FOR_SPEED && canPlay(player)) return false;
        if (!unexpectedSpeedLogged) {
            unexpectedSpeedLogged = true;
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                                   "Blocked Speed III for " + player.getName() + " in " + getWorldName()
                                   + " round " + currentRoundIdx + " (" + specialRound + ", " + roundState + ", " + cause + ")",
                                   new Throwable("Speed application source"));
        }
        return true;
    }

    private void clearRoundSpeed() {
        if (specialRound != SpecialRound.NEED_FOR_SPEED) return;
        for (final Player player : getPresentPlayers()) {
            if (!getGamePlayer(player).isPlayer()) continue;
            final PotionEffect effect = player.getPotionEffect(PotionEffectType.SPEED);
            if (effect != null && effect.getAmplifier() == 2) player.removePotionEffect(PotionEffectType.SPEED);
        }
    }

    boolean hasUnlimitedSnowballs(final Player player) {
        return specialRound == SpecialRound.SNOWBALL_FRENZY && roundState == RoundState.RUNNING && canPlay(player);
    }

    int goldenBlockCount() {
        return specialRound == SpecialRound.JACKPOT ? 5 : 1;
    }

    private void shuffleFloor() {
        gameMap.randomizeBlocks();
        goldenBlocks.clear();
        if (specialRound == SpecialRound.MEMORY) return;
        final List<Block> blocks = gameMap.getReplacedBlocks();
        final int start = ThreadLocalRandom.current().nextInt(blocks.size());
        for (int i = 0; i < blocks.size(); i++) {
            final Block block = blocks.get((start + i) % blocks.size());
            if (block.getBlockData().equals(currentColor) && gameMap.isBlockWithinCuboid(block)
                && block.getRelative(0, 1, 0).isPassable() && block.getRelative(0, 2, 0).isPassable()) {
                goldenBlocks.add(block);
                if (goldenBlocks.size() == goldenBlockCount()) break;
            }
        }
    }

    private void awardGoldenBlocks() {
        if (goldenBlocks.isEmpty()) return;
        for (final Player player : getPresentPlayers()) {
            if (!canPlay(player)) continue;
            final Block floor = player.getLocation().subtract(0, 0.05, 0).getBlock();
            if (!goldenBlocks.contains(floor) || !floor.getBlockData().equals(currentColor)) continue;
            final Powerup reward = balancing.goldenReward(getGamePlayer(player));
            givePowerup(player, reward.create(gameMap));
            player.sendMessage(text(reward == Powerup.HEART
                                    ? "Golden Block! You earned an Extra Life. Right-click to use it."
                                    : "Golden Block! You earned a powerup.", GOLD));
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.5f);
        }
        goldenBlocks.clear();
    }

    private void givePowerup(final Player player, final ItemStack item) {
        for (final ItemStack leftover : player.getInventory().addItem(item).values()) {
            player.getWorld().dropItem(player.getLocation(), leftover).setOwner(player.getUniqueId());
        }
    }

    private boolean memoryHidden() {
        return specialRound == SpecialRound.MEMORY && roundTicks >= MEMORY_TICKS;
    }

    private void updateTargetName() {
        final Color color = Color.fromBlockData(currentColor);
        final Component target = text(color.niceName, color.toTextColor(), BOLD);
        if (specialRound == SpecialRound.MEMORY && !memoryHidden()) {
            final long seconds = (MEMORY_TICKS - roundTicks) / 20;
            bossBar.name(textOfChildren(text("Memorize! " + seconds + " — ", GOLD), target));
        } else {
            bossBar.name(target);
        }
    }

    private void tickSpecialRound() {
        if (specialRound == SpecialRound.DISCO_FEVER && roundTicks % 40 == 0 && currentRoundDuration - roundTicks >= 60) {
            shuffleFloor();
            for (final Player player : getPresentPlayers()) {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
            }
        }
        if (roundTicks % 4 == 0) {
            for (final Block block : goldenBlocks) {
                gameMap.getWorld().spawnParticle(Particle.DUST, block.getLocation().add(0.5, 1.8, 0.5),
                                                 12, 0.25, 0.48, 0.25, 0,
                                                 new Particle.DustOptions(org.bukkit.Color.fromRGB(0xFFD700), 1.7f));
            }
        }
        if (specialRound == SpecialRound.MEMORY && roundTicks == MEMORY_TICKS - 20) {
            for (final Player player : getPresentPlayers()) {
                player.playSound(player.getEyeLocation(), Sound.BLOCK_BELL_USE, 1f, 1.5f);
            }
        }
        if (specialRound == SpecialRound.MEMORY && roundTicks == MEMORY_TICKS) {
            gameMap.clearHighlightBlocks();
            gameMap.hideColors();
            for (final Player player : getPresentPlayers()) {
                player.sendActionBar(text("Right-click a gray tile to check it. Aim away to use items.", GOLD));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1f);
            }
        }
        if (roundTicks % 10 != 1 || (specialRound != SpecialRound.LOW_GRAVITY
                                     && specialRound != SpecialRound.BLACKOUT
                                     && specialRound != SpecialRound.NEED_FOR_SPEED)) {
            return;
        }
        final int duration = (int) Math.min(12L, currentRoundDuration - roundTicks);
        if (duration <= 0) return;
        for (final Player player : getPresentPlayers()) {
            if (!canPlay(player)) continue;
            switch (specialRound) {
            case LOW_GRAVITY:
                player.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, duration, 2, false, false));
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, duration, 0, false, false));
                break;
            case NEED_FOR_SPEED:
                player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, duration, 2, false, false));
                break;
            case BLACKOUT:
                // Darkness starts fading when only 22 ticks remain.
                player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, duration + 22, 0, false, false));
                break;
            default: break;
            }
        }
    }

    private void onRoundStateChange(RoundState oldState, RoundState newState) {
        roundTicks = 0;
        World world = gameMap.getWorld();
        switch (newState) {
            // We started a new round.
        case RUNNING:
            currentRoundIdx++;
            specialRound = nextSpecialRound;
            nextSpecialRound = null;
            if (currentRoundIdx % 5 == 3) {
                vote = new RoundVote(currentRoundIdx + 2, previousSpecialRound);
                for (final Player player : getPresentPlayers()) inviteToVote(player);
            }
            setColorForRound();
            // Randomize every round
            shuffleFloor();
            balancing = new RoundBalancing(currentRoundIdx, specialRound);
            currentRoundDuration = balancing.durationTicks();
            shufflePending = balancing.rollShuffle();
            if (specialRound == SpecialRound.MEMORY) {
                currentRoundDuration += MEMORY_TICKS;
            }
            updateTargetName();
            bossBar.progress(1f);
            // Do this again to make sure. It seems 1.9 changed this somehow.
            world.setWeatherDuration(Integer.MAX_VALUE);
            world.setStorm(false);
            List<Block> blocks = new ArrayList<>(gameMap.getReplacedBlocks());
            Collections.shuffle(blocks);
            Iterator<Block> blocksIter = blocks.iterator();
            List<Player> players = new ArrayList<>(getPresentPlayers());
            Collections.shuffle(players);
            for (Player player : players) {
                GamePlayer gp = getGamePlayer(player);
                if (gp.isAlive() && gp.isPlayer()) {
                    gp.addRound();
                    gp.setDiedThisRound(false);
                    // Hand out powerups.
                    for (final Powerup powerup : balancing.rollDrops()) {
                        final ItemStack stack = powerup.create(gameMap);
                        if (blocksIter.hasNext()) {
                            Block block = blocksIter.next();
                            Location location = block.getLocation().add(0.5, 1.01, 0.5);
                            Item item = location.getWorld().dropItem(location, stack);
                            item.setGlowing(true);
                            item.setVelocity(new Vector(0, 0, 0));
                        } else {
                            player.getInventory().addItem(stack.clone());
                        }
                    }
                    if (gp.isPlayer() && player.getGameMode() == GameMode.SPECTATOR) {
                        player.teleport(gp.getSpawnLocation());
                        gp.setPlayer();
                    }
                }
                if (specialRound == SpecialRound.SNOWBALL_FRENZY && canPlay(player)) {
                    givePowerup(player, Powerup.SNOWBALLS.create(gameMap));
                }
                if (currentRoundIdx == 1) {
                    player.sendMessage(text("Stand in the golden particles when the floor drops to win a powerup!", GOLD));
                }
            }
            break;
            // Round time is over, remove blocks.
        case REMOVING_BLOCKS:
            clearRoundSpeed();
            gameMap.clearHighlightBlocks();
            if (specialRound == SpecialRound.MEMORY) gameMap.restorePaintedBlocks();
            awardGoldenBlocks();
            gameMap.removeBlocks(currentColor);
            for (GamePlayer gp : gamePlayers.values()) {
                if (!gp.isPlayer()) continue;
                Player player = Bukkit.getPlayer(gp.getUuid());
                if (player == null || !player.getWorld().equals(world)) continue;
                checkOutOfBounds(player, gp);
            }
            break;
            // Restore blocks.
        case RESTORING_BLOCKS:
            gameMap.removeEnderPearls();
            gameMap.restoreBlocks();
            disallowPistons = false;
            break;
            // Round is over, wait for next round.
        case OVER:
            finishVote();
            break;
        default:
            break;
        }
    }

    private void checkOutOfBounds(Player player, GamePlayer gp) {
        Block playerBlock = player.getLocation().getBlock();
        if (!gameMap.isBlockWithinCuboid(playerBlock)) {
            player.setHealth(20);
            player.setVelocity(new Vector().zero());
            Location location = gp.getSpawnLocation();
            if (location == null) location = player.getWorld().getSpawnLocation();
            player.teleport(location);
            player.setHealth(20.0);
            if (state == GameState.STARTED && gp.isPlayer()) {
                player.setGameMode(GameMode.SPECTATOR);
                gp.died();
            }
        }
    }

    private void setColorForRound() {
        final Color previous = currentColor != null ? Color.fromBlockData(currentColor) : null;
        final List<BlockData> choices = gameMap.getColorPool().stream()
            .filter(blockData -> Color.fromBlockData(blockData) != previous)
            .toList();
        currentColor = choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
    }

    private GameState tickState(GameState theState) {
        long theTicks = this.stateTicks++;
        switch (theState) {
        case INIT: return tickInit(theTicks);
        case COUNTDOWN_TO_START: return tickCountdownToStart(theTicks);
        case STARTED: return tickStarted(theTicks);
        case END: return tickEnd(theTicks);
        default: return null;
        }
    }

    private GameState tickInit(long theTicks) {
        return null;
    }

    public void bringPlayers(List<Player> playerList) {
        for (Player player : playerList) {
            GamePlayer gp = getGamePlayer(player);
            final Location loc = gameMap.dealSpawnLocation();
            gp.setSpawnLocation(loc);
            if (!player.teleport(loc, TeleportCause.PLUGIN)) continue;
            Players.reset(player);
            if (player.isPermissionSet("group.streamer") && player.hasPermission("group.streamer")) {
                gp.setSpectator();
            } else {
                gp.setPlayer();
                gp.setLives(plugin.getLives());
            }
        }
        gameMap.getBuildWorld().announceMap(gameMap.getWorld());
    }

    private GameState tickCountdownToStart(long theTicks) {
        long timeLeft = (plugin.getCountdownToStartDuration() * 20) - theTicks;

        // Every second..
        if (timeLeft % 20L == 0) {
            long seconds = timeLeft / 20;
            this.secondsLeft = seconds;
            for (Player player : getPresentPlayers()) {
                if (seconds == 0) {
                    player.showTitle(Title.title(text("Go!", GREEN),
                                                 empty(),
                                                 times(Duration.ZERO, Duration.ofSeconds(1), Duration.ZERO)));
                    player.playSound(player.getEyeLocation(), Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.MASTER, 0.2f, 1f);
                } else if (seconds == plugin.getCountdownToStartDuration()) {
                    player.showTitle(Title.title(text("Get ready!", GREEN),
                                                 text("Game starts in " + plugin.getCountdownToStartDuration() + " seconds",
                                                      GREEN)));
                    player.sendMessage(text(" Game starts in " + seconds + " seconds", AQUA));
                } else {
                    player.showTitle(Title.title(text("Get ready!", GREEN),
                                                 text(seconds, GREEN)));
                    player.playNote(player.getEyeLocation(), Instrument.PIANO, new Note((int) seconds));
                }
            }
        }
        if (timeLeft <= 0) return GameState.STARTED;
        return null;
    }

    private GameState tickStarted(long theTicks) {
        RoundState newState = null;
        if (denyStart) {
            for (Player player : getPresentPlayers()) {
                player.sendMessage(text(" Not starting game, due to missing configuration.", RED));
            }
            return GameState.END;
        }
        if (roundState == null) {
            newState = RoundState.RUNNING;
        }
        roundTicks++;
        long timeLeft = (plugin.getStartedDuration() * 20) - theTicks;
        long roundTimeLeft = 0;
        if (roundState == RoundState.RUNNING) {
            roundTimeLeft = currentRoundDuration - roundTicks;
        } else if (roundState == RoundState.REMOVING_BLOCKS) {
            roundTimeLeft = 60 - roundTicks; // 3 seconds
        } else if (roundState == RoundState.RESTORING_BLOCKS) {
            roundTimeLeft = 20 - roundTicks;
        } else if (roundState == RoundState.OVER) {
            roundTimeLeft = 80 - roundTicks;
        }
        this.secondsLeft = (roundTimeLeft - 1) / 20 + 1;
        World world = gameMap.getWorld();
        if (roundState == RoundState.RUNNING) tickSpecialRound();
        if (roundState == RoundState.RUNNING && roundTimeLeft % 20L == 0) {
            updateTargetName();
            bossBar.progress(currentRoundDuration == 0.0f
                                         ? 0.0f
                                         : (float) roundTimeLeft / (float) currentRoundDuration);
            long seconds = roundTimeLeft / 20;
            for (Player player : getPresentPlayers()) {
                // Countdown 3 seconds before round ends.
                if (seconds > 0 && seconds <= 3 && (specialRound != SpecialRound.MEMORY || roundTicks > MEMORY_TICKS)) {
                    player.showTitle(Title.title(empty(),
                                                 text(seconds, RED),
                                                 times(Duration.ZERO, Duration.ofSeconds(1), Duration.ZERO)));
                    player.playNote(player.getEyeLocation(), Instrument.PIANO, new Note((int) seconds));
                    if (seconds <= 2) disallowPistons = true;
                } else if (seconds == 0) {
                    // Reset title so we don't have the '1' from the countdown hanging too long.
                    player.resetTitle();
                }
            }
            // Check once per second, leaving at least three full seconds to react.
            if (shufflePending && randomizeCooldown <= 0 && seconds > 3 && roundTimeLeft <= roundTicks + 20) {
                shuffleFloor();
                shufflePending = false;
                randomizeCooldown = 5 * 20;
                final Component title = textOfChildren(text("R", DARK_AQUA),
                                                       text("a", DARK_PURPLE),
                                                       text("n", GOLD),
                                                       text("d", GREEN),
                                                       text("o", AQUA),
                                                       text("m", RED),
                                                       text("i", WHITE),
                                                       text("z", LIGHT_PURPLE),
                                                       text("e", AQUA),
                                                       text("d", GOLD),
                                                       text("!", WHITE));
                for (Player player : getPresentPlayers()) {
                    player.showTitle(Title.title(empty(), title));
                    player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, SoundCategory.MASTER, 0.2f, 1f);
                }
            }
        }
        if (roundState == RoundState.RUNNING) {
            if (roundTimeLeft <= 0) {
                newState = RoundState.REMOVING_BLOCKS;
            } else if (!memoryHidden()) {
                gameMap.animateBlocks(currentColor);
                if (specialRound != SpecialRound.BLACKOUT) gameMap.highlightBlocks(currentColor);
            }
        }
        if (roundState == RoundState.REMOVING_BLOCKS && roundTimeLeft <= 0) {
            newState = RoundState.RESTORING_BLOCKS;
        }
        if (roundState == RoundState.RESTORING_BLOCKS && roundTimeLeft <= 0) {
            newState = RoundState.OVER;
        }
        if (roundState == RoundState.OVER && roundTimeLeft % 20L == 0) {
            long seconds = roundTimeLeft / 20;
            for (Player player : getPresentPlayers()) {
                if (seconds <= 0) {
                    player.playSound(player.getEyeLocation(), Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.MASTER, 0.2f, 1f);
                } else {
                    player.showTitle(Title.title(text(seconds, GREEN),
                                                 text(nextSpecialRound != null ? nextSpecialRound.title : "Round " + (currentRoundIdx + 1), GREEN),
                                                 times(Duration.ZERO, Duration.ofSeconds(1), Duration.ZERO)));
                    player.playNote(player.getEyeLocation(), Instrument.PIANO, new Note((int) seconds));
                }
            }
            if (roundTimeLeft <= 0) {
                newState = RoundState.RUNNING;
            }
        }
        if (newState != null && roundState != newState) {
            onRoundStateChange(roundState, newState);
            roundState = newState;
        }
        if (plugin.getStartedDuration() > 0 && timeLeft <= 0) {
            return GameState.END;
        }
        return null;
    }

    private GameState tickEnd(long theTicks) {
        long timeLeft = (plugin.getEndDuration() * 20) - theTicks;
        this.secondsLeft = (timeLeft - 1) / 20  + 1;
        // Every 5 seconds, show/refresh the winner title announcement.
        if (timeLeft % (20 * 5) == 0) {
            for (Player player : getPresentPlayers()) {
                if (winner != null) {
                    player.showTitle(Title.title(text(winner.getName(), GREEN),
                                                 text("Wins the Game!", GREEN)));
                } else {
                    player.showTitle(Title.title(text("Draw!", RED),
                                                 text("Nobody wins", RED)));
                }
            }
        }
        if (timeLeft <= 0) {
            obsolete = true;
        }
        return null;
    }

    void startPlaying(final Player player, final GamePlayer gp) {
        if (gp.getStartTime() != null) return;
        gp.setStartTime(new Date());
        player.getInventory().addItem(Powerup.SPECIAL_DYE.create(gameMap));
        player.playSound(player.getEyeLocation(), Sound.ENTITY_WITHER_SPAWN, SoundCategory.MASTER, 1f, 1f);
        if (plugin.saveState.event) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "ml add " + player.getName());
            plugin.saveState.addScore(player.getUniqueId(), 1);
            plugin.computeHighscore();
        }
    }

    public void onPlayerDeath(Player player) {
        final Component msg = textOfChildren(newline(),
                                             space(), Mytems.SKELETON_FACE.component,
                                             text(player.getName() + " had bad timing and lost a life.", RED),
                                             newline());
        for (Player p : getPresentPlayers()) {
            if (!p.equals(player)) {
                p.sendMessage(msg);
            }
        }
        if (roundState == RoundState.RUNNING || roundState == RoundState.REMOVING_BLOCKS) {
            player.sendMessage(text(" You lost a life and are put in spectator mode until this round is over.",
                                    RED));
        }
    }

    public void onPlayerElimination(Player player) {
        getGamePlayer(player).setEndTime(new Date());
        inviteToVote(player);
        for (Player p : getPresentPlayers()) {
            player.showTitle(Title.title(empty(),
                                         text(player.getName() + " died and is out of the game", RED)));
        }
    }

    boolean isAnchored(final Player player) {
        return canPlay(player) && ticks < getGamePlayer(player).getAnchorUntil();
    }

    private boolean useMagnet(final Player player) {
        final Location center = player.getLocation();
        int pulled = 0;
        for (final Player target : getPresentPlayers()) {
            if (player.equals(target) || !canPlay(target)) continue;
            final Vector pull = center.toVector().subtract(target.getLocation().toVector());
            if (pull.lengthSquared() > 64.0 || pull.lengthSquared() < 0.01) continue;
            if (isAnchored(target)) {
                target.playSound(target.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1f);
                continue;
            }
            pull.multiply(0.2);
            target.setVelocity(pull.setY(Math.clamp(pull.getY() + 0.3, -0.5, 0.7)));
            target.sendActionBar(text(player.getName() + " pulled you with a Magnet!", GOLD));
            pulled++;
        }
        if (pulled == 0) {
            player.sendActionBar(text("No unanchored players in range.", RED));
            return false;
        }
        player.getWorld().playSound(center, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.5f);
        return true;
    }

    public boolean tryUseItemInHand(Player p) {
        if (!canPlay(p)) return false;
        final ItemStack itemInHand = p.getInventory().getItemInMainHand();
        if (itemInHand == null || itemInHand.getType() == Material.AIR) return false;
        if (itemInHand.getType() == Material.HEART_OF_THE_SEA
            && Mytems.HEART.getNamespacedKey().equals(itemInHand.getData(DataComponentTypes.ITEM_MODEL))) {
            itemInHand.subtract(1);
            getGamePlayer(p).addLife();
            p.getWorld().spawnParticle(Particle.HEART, p.getEyeLocation(), 12, 0.4, 0.5, 0.4, 0);
            p.playSound(p.getEyeLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.5f);
            final Component message = textOfChildren(
                Mytems.HEART.component,
                space(),
                text(p.getName() + " gained an extra life!", GOLD)
            );
            for (final Player player : getPresentPlayers()) player.sendMessage(message);
            return true;
        }
        if (itemInHand.getType() == Material.FEATHER) {
            if (roundState != RoundState.RUNNING && roundState != RoundState.REMOVING_BLOCKS) return true;
            final Vector jump = p.getLocation().getDirection().multiply(0.65).setY(0.85);
            p.setVelocity(jump);
            p.setFallDistance(0f);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 0.7f, 1.5f);
            itemInHand.subtract(1);
            return true;
        }
        if (roundState != RoundState.RUNNING) return false;
        if (itemInHand.getType() == Material.IRON_NUGGET) {
            if (useMagnet(p)) itemInHand.subtract(1);
            return true;
        }
        if (itemInHand.getType() == Material.IRON_INGOT) {
            if (isAnchored(p)) return true;
            getGamePlayer(p).setAnchorUntil(ticks + 100);
            p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 0.7f);
            p.sendActionBar(text("Anchored for 5 seconds!", AQUA));
            itemInHand.subtract(1);
            return true;
        }
        // The clock.
        if (itemInHand.getType() == Material.CLOCK) {
            for (Player pp : getPresentPlayers()) {
                pp.sendMessage(textOfChildren(newline(),
                                              space(), VanillaItems.CLOCK.component,
                                              text(p.getName() + " used a clock to extend the round!", GOLD),
                                              newline()));
            }
            currentRoundDuration += 100;
            // Allow pistons again since there is now at least 5 seconds left.
            disallowPistons = false;
            itemInHand.subtract(1);
            getGamePlayer(p).addClock();
            return true;
        } else if (itemInHand.getType() == Material.EMERALD) {
            if (!balancing.allowsRandomizer()) {
                p.sendMessage(text("Randomizers are disabled during " + specialRound.title + ".", RED));
            } else if (currentRoundDuration - roundTicks <= 60) {
                p.sendMessage(text(" " + "You can't use the randomizer this late in the round!", RED));
            } else {
                if (randomizeCooldown <= 0) {
                    randomizeCooldown = 5 * 20;
                    shuffleFloor();
                    itemInHand.subtract(1);
                    getGamePlayer(p).addRandomizer();
                    final Component message = textOfChildren(newline(),
                                                             space(), VanillaItems.EMERALD.component,
                                                             text(p.getName() + " "),
                                                             text("r", DARK_AQUA),
                                                             text("a", DARK_PURPLE),
                                                             text("n", GOLD),
                                                             text("d", GREEN),
                                                             text("o", AQUA),
                                                             text("m", RED),
                                                             text("i", WHITE),
                                                             text("z", LIGHT_PURPLE),
                                                             text("e", AQUA),
                                                             text("d", GOLD),
                                                             text(" the colors!", WHITE),
                                                             newline());
                    for (Player pp : getPresentPlayers()) {
                        pp.sendMessage(message);
                        pp.playSound(pp.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, SoundCategory.MASTER, 0.2f, 1f);
                    }
                } else {
                    p.sendMessage(text(" " + "Randomize is on cooldown for another " + (randomizeCooldown / 20) + " seconds.",
                                       RED));
                }
            }
            return true;
        }
        return false;
    }

    Location getJoinSpawnOverride(final UUID uuid) {
        final GamePlayer gp = gamePlayers.get(uuid);
        if (state == GameState.STARTED && gp != null && gp.isPlayer()) return null;
        if (state == GameState.INIT || state == GameState.COUNTDOWN_TO_START) {
            if (gp != null && gp.getSpawnLocation() != null) return gp.getSpawnLocation().clone();
        }
        return gameMap.getWorld().getSpawnLocation();
    }

    public void setState(GameState newState) {
        GameState oldState = state;
        if (newState == oldState) return;
        state = newState;
        onStateChange(oldState, newState);
    }

    void cleanUpMap() {
        if (gameMap == null) return;
        for (Player player : getPresentPlayers()) {
            final GamePlayer gp = gamePlayers.get(player.getUniqueId());
            if (gp != null) gp.releaseCountdownLock(player);
        }
        gameMap.cleanUp();
        gameMap = null;
    }

    public void loadMap(final BuildWorld buildWorld, final World world) {
        world.setDifficulty(Difficulty.HARD);
        world.setGameRule(GameRules.PVP, false);
        world.setGameRule(GameRules.BLOCK_DROPS, false);
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        world.setGameRule(GameRules.FALL_DAMAGE, true);
        world.setGameRule(GameRules.LOCATOR_BAR, false);
        world.setWeatherDuration(Integer.MAX_VALUE);
        world.setStorm(false);
        WorldBorder worldBorder = world.getWorldBorder();
        worldBorder.setSize(8192);
        this.gameMap = new GameMap(this, buildWorld, world);
    }

    void finishLoading() {
        final World world = gameMap.getWorld();
        if (gameMap.getColorPool().stream().map(Color::fromBlockData).distinct().count() < 2) {
            throw new IllegalArgumentException("The map needs at least two distinct [COLOR] blocks");
        }
        if (gameMap.getReplacedBlocks().isEmpty()) {
            throw new IllegalArgumentException("No [BLOCK] tiles found");
        }
        if (gameMap.getBoundaries().size() == 1 || gameMap.getBoundaries().size() > 2) {
            throw new IllegalArgumentException("The map needs zero or two [BOUNDARY] signs");
        }
        setColorForRound();
        gameMap.randomizeBlocks();
        if (gameMap.getStartingTime() == -1) {
            world.setTime(1000L);
        } else {
            world.setTime(gameMap.getStartingTime());
        }
        world.setGameRule(GameRules.ADVANCE_TIME, !gameMap.getLockTime());
        for (String debugString : debugStrings) {
            plugin.getLogger().warning(debugString);
        }
    }

    private boolean inspectMemoryTile(final Player player, final Block block) {
        final BlockData original = gameMap.hiddenColor(block);
        if (original == null) return false;
        final GamePlayer gp = getGamePlayer(player);
        if (ticks < gp.getNextInspectionTick()) return true;
        gp.setNextInspectionTick(ticks + 10);
        final Color color = Color.fromBlockData(original);
        final boolean safe = original.equals(currentColor);
        player.spawnParticle(Particle.DUST, block.getLocation().add(0.5, 1.2, 0.5),
                             18, 0.18, 0.1, 0.18, 0, new Particle.DustOptions(color.toBukkitColor(), 1.4f));
        player.sendActionBar(text(color.niceName + (safe ? " — Safe" : " — Unsafe"), safe ? GREEN : RED, BOLD));
        player.playSound(player.getEyeLocation(), safe ? Sound.BLOCK_NOTE_BLOCK_CHIME : Sound.BLOCK_NOTE_BLOCK_BASS,
                         1f, safe ? 1.5f : 0.7f);
        return true;
    }

    /**
     * @return true if the event shall be cancelled, false otherwise.
     */
    public boolean onPlayerRightClick(Player player, ItemStack hand, Block block) {
        if (!canPlay(player)) return false;
        if (roundState == RoundState.RUNNING && memoryHidden() && block != null && inspectMemoryTile(player, block)) {
            return true;
        }
        if (hand == null || hand.getType() == Material.AIR) return false;
        if (hand.getType() == Material.FEATHER || hand.getType() == Material.HEART_OF_THE_SEA) return tryUseItemInHand(player);
        if (roundState == RoundState.RUNNING) {
            // Dyes.
            Color dyeColor = Color.fromDyeMaterial(hand.getType());
            if (dyeColor != null && specialRound == SpecialRound.MEMORY) {
                player.sendMessage(text("Dyes are disabled during Memory Round.", RED));
                return true;
            }
            if (dyeColor != null && block != null && gameMap.isColoredBlock(block)) {
                if (goldenBlocks.contains(block)) {
                    player.sendMessage(text("The Golden Block cannot be painted.", GOLD));
                    return true;
                }
                if (!gameMap.paintBlock(block, dyeColor)) return true;
                player.getWorld().playSound(block.getLocation(), Sound.ENTITY_SHEEP_SHEAR, SoundCategory.MASTER, 0.2f, 1f);
                hand.subtract(1);
                getGamePlayer(player).addDye();
                return true;
            } else {
                return tryUseItemInHand(player);
            }
        }
        return true;
    }

    public int countActivePlayers() {
        int count = 0;
        for (GamePlayer gp : gamePlayers.values()) {
            if (gp.isPlayer()) count += 1;
        }
        return count;
    }

    public void onPlayerHud(PlayerHudEvent event) {
        final List<Component> lines = new ArrayList<>();
        lines.add(plugin.TITLE);
        switch (state) {
        case COUNTDOWN_TO_START:
            lines.add(text("Get ready.. " + secondsLeft, GREEN));
            break;
        case STARTED:
            lines.add(textOfChildren(text(tiny("round "), GRAY), text(currentRoundIdx, WHITE)));
            if (specialRound != null && roundState == RoundState.RUNNING) lines.add(text(specialRound.title, GOLD));
            lines.add(textOfChildren(text(tiny("time "), GRAY), text(secondsLeft, WHITE)));
            final GamePlayer gp = getGamePlayer(event.getPlayer());
            if (gp.isPlayer() && gp.isAlive()) {
                if (gp.getAnchorUntil() > ticks) {
                    lines.add(text("Anchored " + ((gp.getAnchorUntil() - ticks + 19) / 20) + "s", AQUA));
                }
                lines.add(textOfChildren(text(tiny("lives "), GRAY), text(gp.getLivesLeft(), WHITE)));
            }
            break;
        case END:
            lines.add(text("Game Over " + secondsLeft, RED));
            break;
        default: break;
        }
        final List<GamePlayer> gamePlayerList = new ArrayList<>(gamePlayers.values());
        gamePlayerList.removeIf(gp -> !gp.isPlayer());
        Collections.sort(gamePlayerList, (a, b) -> Integer.compare(b.livesLeft, a.livesLeft));
        for (GamePlayer gamePlayer : gamePlayerList) {
            lines.add(textOfChildren(Mytems.HEART.component,
                                     text(gamePlayer.livesLeft, RED),
                                     space(),
                                     text(gamePlayer.name)));
        }
        event.sidebar(PlayerHudPriority.HIGHEST, lines);
        event.bossbar(PlayerHudPriority.HIGH, bossBar);
    }
}
