package io.github.feydk.colorfall;

import com.cavetale.core.event.minigame.MinigameMatchType;
import com.cavetale.core.util.Json;
import com.cavetale.fam.trophy.Highscore;
import com.cavetale.mytems.util.BlockColor;
import com.cavetale.server.ServerPlugin;
import com.winthier.creative.BuildWorld;
import com.winthier.creative.file.Files;
import com.winthier.creative.vote.MapVote;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Level;
import lombok.Getter;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import static com.cavetale.afk.AFKPlugin.isAfk;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.Component.textOfChildren;
import static net.kyori.adventure.text.format.NamedTextColor.*;

@Getter
public final class ColorfallPlugin extends JavaPlugin {
    private static ColorfallPlugin instance;
    protected final NavigableMap<Integer, Round> rounds = new TreeMap<>();
    protected final ColorfallAdminCommand colorfallAdminCommand = new ColorfallAdminCommand(this);
    protected final ColorfallCommand colorfallCommand = new ColorfallCommand(this);
    // Config stuff.
    protected int disconnectLimit;
    protected int countdownToStartDuration;
    protected int startedDuration;
    protected int endDuration;
    protected int lives;
    //
    private record PendingGame(ColorfallGame game, List<UUID> players, int minimumPlayers) { }
    private final ArrayDeque<PendingGame> pendingGames = new ArrayDeque<>();
    private final List<ColorfallGame> games = new ArrayList<>();
    protected SaveState saveState;
    protected List<Highscore> highscore = List.of();
    public static final Component TITLE = textOfChildren(text("C", BlockColor.ORANGE.textColor),
                                                         text("o", BlockColor.MAGENTA.textColor),
                                                         text("l", BlockColor.LIGHT_BLUE.textColor),
                                                         text("o", BlockColor.YELLOW.textColor),
                                                         text("r", BlockColor.LIME.textColor),
                                                         text("f", BlockColor.PINK.textColor),
                                                         text("a", BlockColor.BLUE.textColor),
                                                         text("l", BlockColor.GREEN.textColor),
                                                         text("l", BlockColor.RED.textColor));
    protected final Map<String, ColorfallWorld> colorfallWorlds = new HashMap<>();

    public static ColorfallPlugin colorfallPlugin() {
        return instance;
    }

    @Override
    public void onLoad() {
        instance = this;
    }

    @Override
    public void onEnable() {
        colorfallAdminCommand.enable();
        colorfallCommand.enable();
        reloadConfig();
        saveDefaultConfig();
        saveResource("rounds.yml", false);
        loadConf();
        // Retiring the config value for now.
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 1, 1);
        getServer().getPluginManager().registerEvents(new EventListener(this), this);
        loadSave();
        computeHighscore();
    }

    @Override
    public void onDisable() {
        MapVote.stop(MinigameMatchType.COLORFALL);
        if (saveState != null) save();
        while (!pendingGames.isEmpty()) {
            pendingGames.remove().game().cleanUpMap();
        }
        for (ColorfallGame game : List.copyOf(games)) {
            stopGame(game);
        }
        ServerPlugin.getInstance().setServerSidebarLines(null);
    }

    void loadSave() {
        saveState = Json.load(new File(getDataFolder(), "save.json"), SaveState.class, SaveState::new);
    }

    void save() {
        Json.save(new File(getDataFolder(), "save.json"), saveState, true);
    }

    protected void loadConf() {
        disconnectLimit = getConfig().getInt("general.disconnectLimit");
        countdownToStartDuration = getConfig().getInt("general.countdownToStartDuration");
        startedDuration = getConfig().getInt("general.startedDuration");
        endDuration = getConfig().getInt("general.endDuration");
        lives = getConfig().getInt("general.lives");
        loadRounds();
    }

    protected void loadRounds() {
        rounds.clear();
        ConfigurationSection config = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "rounds.yml"));
        // Load root config nodes from. Each root node is valid for rounds until a new root node is found.
        for (String key : config.getKeys(false)) {
            long roundDuration = config.getLong(key + ".duration") * 20;
            double roundPvp = config.getDouble(key + ".pvp");
            double roundRandomize = config.getDouble(key + ".randomize");
            final ConfigurationSection roundPowerups = config.getConfigurationSection(key + ".powerups");
            Round round = new Round();
            round.setDuration(roundDuration);
            round.setPvpChance(roundPvp);
            round.setRandomizeChance(roundRandomize);
            // Parse powerups.
            if (roundPowerups != null) {
                for (String powerupKey : roundPowerups.getKeys(false)) {
                    final Powerup powerup = Powerup.fromKey(powerupKey);
                    if (powerup == null) {
                        getLogger().warning("Unknown powerup in round " + key + ": " + powerupKey);
                        continue;
                    }
                    round.addPowerup(powerup, roundPowerups.getDouble(powerupKey));
                }
            }
            rounds.put(Integer.parseInt(key), round);
        }
    }

    public void stopGame(ColorfallGame game) {
        games.remove(game);
        game.stop();
    }

    private void tick() {
        for (ColorfallGame game : List.copyOf(games)) {
            if (game.isObsolete()) {
                games.remove(game);
                game.stop();
            } else {
                try {
                    game.tick();
                } catch (Exception e) {
                    getLogger().log(Level.SEVERE, game.getWorldName(), e);
                    games.remove(game);
                    game.stop();
                }
            }
        }
        if (!pendingGames.isEmpty()) {
            prepareGame(pendingGames.remove());
        }
        scheduleMapVote();
    }

    private void scheduleMapVote() {
        if (saveState.pause || (saveState.event && !games.isEmpty())) {
            MapVote.stop(MinigameMatchType.COLORFALL);
            return;
        }
        if (!pendingGames.isEmpty()) return;
        int availablePlayers = 0;
        for (Player player : getLobbyWorld().getPlayers()) {
            if (isAfk(player)) continue;
            availablePlayers += 1;
        }
        if (MapVote.isActive(MinigameMatchType.COLORFALL) && availablePlayers < 2) {
            MapVote.stop(MinigameMatchType.COLORFALL);
            return;
        }
        if (!MapVote.isActive(MinigameMatchType.COLORFALL) && availablePlayers >= 2) {
            MapVote.start(MinigameMatchType.COLORFALL, mapVote -> {
                    mapVote.setTitle(TITLE);
                    mapVote.setLobbyWorld(getLobbyWorld());
                    mapVote.setDesiredGroupSize(4);
                    mapVote.setCallback(result -> {
                            final List<Player> players = result.getPlayers().stream()
                                .filter(player -> player.getWorld().equals(getLobbyWorld()))
                                .toList();
                            if (players.size() < 2) {
                                result.delete();
                                return;
                            }
                            final BuildWorld buildWorld = result.getBuildWorldWinner();
                            final World world = result.getLocalWorldCopy();
                            startGame(buildWorld, world, players, false, 2);
                        });
                });
        }
    }

    void startGame(final BuildWorld buildWorld, final World world, final List<Player> players, final boolean test, final int minimumPlayers) {
        if (!isEnabled()) {
            Files.deleteWorld(world);
            return;
        }
        final ColorfallGame game = new ColorfallGame(this);
        try {
            game.loadMap(buildWorld, world);
            game.setTest(test);
            pendingGames.add(new PendingGame(game, players.stream().map(Player::getUniqueId).toList(), minimumPlayers));
        } catch (RuntimeException exception) {
            failStart(game, buildWorld, world, players, exception);
        }
    }

    private void prepareGame(final PendingGame pending) {
        final ColorfallGame game = pending.game();
        final GameMap map = game.getGameMap();
        final List<Player> players = pending.players().stream()
            .map(Bukkit::getPlayer)
            .filter(player -> player != null && player.getWorld().equals(getLobbyWorld()))
            .toList();
        if (players.size() < pending.minimumPlayers()) {
            game.cleanUpMap();
            return;
        }
        try {
            if (!map.process(System.nanoTime() + 4_000_000L)) {
                pendingGames.add(pending);
                return;
            }
            game.finishLoading();
            games.add(game);
            game.bringPlayers(players);
            game.setState(GameState.COUNTDOWN_TO_START);
        } catch (RuntimeException exception) {
            failStart(game, map.getBuildWorld(), map.getWorld(), players, exception);
        }
    }

    private void failStart(final ColorfallGame game, final BuildWorld buildWorld, final World world,
                           final List<Player> players, final RuntimeException exception) {
        getLogger().log(Level.SEVERE, "Could not start Colorfall on " + buildWorld.getPath(), exception);
        games.remove(game);
        if (game.getGameMap() != null) {
            game.cleanUpMap();
        } else {
            Files.deleteWorld(world);
        }
        for (Player player : players) {
            player.sendMessage(Component.text("Could not start Colorfall on " + buildWorld.getName()));
        }
    }

    public World getLobbyWorld() {
        return Bukkit.getWorlds().get(0);
    }

    public List<String> getWorldNames(boolean requireConfirmation) {
        final List<String> result = new ArrayList<>();
        for (BuildWorld buildWorld : BuildWorld.findMinigameWorlds(MinigameMatchType.COLORFALL, requireConfirmation)) {
            result.add(buildWorld.getPath());
        }
        return result;
    }

    protected void computeHighscore() {
        highscore = Highscore.of(saveState.scores);
    }
}
