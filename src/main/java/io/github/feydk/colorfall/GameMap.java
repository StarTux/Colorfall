package io.github.feydk.colorfall;

import com.cavetale.core.struct.Vec3i;
import com.cavetale.mytems.util.BlockColor;
import com.winthier.creative.BuildWorld;
import com.winthier.creative.file.Files;
import io.github.feydk.colorfall.util.Players;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import lombok.Getter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

@Getter
public final class GameMap {
    // The blocks to replace with colors (placeholder blocks).
    private Set<BlockData> coloredBlocks = new HashSet<BlockData>();
    // The list of possible colors for the map.
    private List<BlockData> colorPool = new ArrayList<BlockData>();
    // A list of blocks that have been replaced. Ie. the blocks you stand on.
    private List<Block> replacedBlocks = new ArrayList<>();

    // Static arena positions, including decorations that disappear with the floor.
    private final List<Block> removalCandidates = new ArrayList<>();
    private final List<BlockState> removedBlocksSolid = new ArrayList<>();
    private final List<BlockState> removedBlocksUnsolid = new ArrayList<>();
    private final Map<Vec3i, BlockData> paintedBlocks = new LinkedHashMap<>();
    private final List<CompletableFuture<Chunk>> loadingChunks = new ArrayList<>();
    private int chunksCheckedForSigns;
    private int indexedChunks;
    private List<Location> spawnLocations = new ArrayList<Location>();
    private List<String> credits = new ArrayList<String>();
    private int time;
    private boolean lockTime;
    private int creditSignsFound;
    private int timeSignsFound;

    private final BuildWorld buildWorld;
    private final World world;
    private ColorfallGame game;
    private final int chunkRadius = 8;
    private boolean spawnLocationsRandomized;
    private int spawnLocationIter = 0;

    // Stuff used for boundaries.
    private List<Location> boundaries = new ArrayList<Location>();
    private double minX;
    private double minZ;
    private double minY;
    private double maxX;
    private double maxZ;
    private double maxY;
    private Map<Block, Entity> highlightEntities = new HashMap<>();

    public GameMap(final ColorfallGame game, final BuildWorld buildWorld, final World world) {
        this.game = game;
        this.buildWorld = buildWorld;
        this.world = world;
    }

    public int getStartingTime() {
        return time;
    }

    public boolean getLockTime() {
        return lockTime;
    }

    public BlockData getRandomFromColorPool() {
        if (colorPool.isEmpty()) return null;
        Random r = new Random(System.currentTimeMillis());
        return colorPool.get(r.nextInt(colorPool.size()));
    }

    @SuppressWarnings("unused")
    private Block getRandomFromReplaced() {
        Random r = new Random(System.currentTimeMillis());

        return replacedBlocks.get(r.nextInt(replacedBlocks.size()));
    }

    public String getCredits() {
        if (credits.size() > 0) {
            if (credits.size() == 1) {
                return credits.get(0);
            } else {
                String c = "";
                for (int i = 0; i < credits.size(); i++) {
                    c += credits.get(i);
                    int left = credits.size() - (i + 1);
                    if (left == 1) {
                        c += " and ";
                    } else if (left > 1) {
                        c += ", ";
                    }
                }
                return c;
            }
        }
        return "";
    }

    public void animateBlocks(BlockData currentColor) {
        for (Block b : replacedBlocks) {
            if (b.getType() != Material.AIR && b.getBlockData().equals(currentColor)) {
                Color color = Color.fromBlockData(currentColor);
                world.spawnParticle(Particle.DUST, b.getLocation().add(.5, 1.5, .5),
                                    1, .5f, .5f, .5f, .01f,
                                    new Particle.DustOptions(color.toBukkitColor(), 1.0f));
            }
        }
    }

    public void clearHighlightBlocks() {
        for (Entity e : highlightEntities.values()) e.remove();
        highlightEntities.clear();
    }

    public void highlightBlocks(BlockData currentColor) {
        for (Block b : replacedBlocks) {
            Entity entity = highlightEntities.get(b);
            if (b.getType() == Material.AIR || !b.getBlockData().equals(currentColor)) {
                if (entity != null) {
                    entity.remove();
                    highlightEntities.remove(b);
                }
                continue;
            }
            if (entity != null && !entity.isDead()) continue;
            BlockColor blockColor = BlockColor.of(currentColor.getMaterial());
            if (blockColor == null) return;
            entity = world.spawn(b.getLocation().add(0.5, 0.5, 0.5), BlockDisplay.class, e -> {
                    e.setPersistent(false);
                    e.setGlowing(true);
                    e.setBlock(currentColor);
                    e.setGlowColorOverride(blockColor.bukkitColor);
                    e.setBrightness(new BlockDisplay.Brightness(15, 15));
                    e.setTransformation(new Transformation(new Vector3f(-0.5125f, -0.5125f, -0.5125f),
                                                           new AxisAngle4f(0f, 0f, 0f, 0f),
                                                           new Vector3f(1.05f, 1.05f, 1.05f),
                                                           new AxisAngle4f(0f, 0f, 0f, 0f)));
                });
            highlightEntities.put(b, entity);
        }
    }

    public boolean isColoredBlock(Block block) {
        if (block == null) return false;
        for (BlockData blockData : colorPool) {
            if (blockData.equals(block.getBlockData())) {
                return true;
            }
        }
        return false;
    }

    private void warn(String msg) {
        game.getPlugin().getLogger().warning("[" + world.getName() + "] " + msg);
    }

    private void info(String msg) {
        game.getPlugin().getLogger().info("[" + world.getName() + "] " + msg);
    }

    public Location dealSpawnLocation() {
        if (spawnLocations.isEmpty()) {
            warn("No [SPAWN] points were set. Falling back to world spawn.");
            game.debugStrings.add("No [SPAWN] points were set.");
            return world.getSpawnLocation();
        }
        if (!spawnLocationsRandomized) {
            Random random = new Random(System.currentTimeMillis());
            spawnLocationsRandomized = true;
            Collections.shuffle(spawnLocations, random);
        }
        if (spawnLocationIter >= spawnLocations.size()) {
            spawnLocationIter = 0;
        }
        int i = spawnLocationIter++;
        return spawnLocations.get(i);
    }

    // Keep a small window of chunk requests in flight. All world edits run on the server thread.
    boolean process(final long deadline) {
        final Location spawn = world.getSpawnLocation();
        final int width = chunkRadius * 2 + 1;
        final int count = width * width;
        while (chunksCheckedForSigns < count) {
            while (loadingChunks.size() < Math.min(count, chunksCheckedForSigns + 16)) {
                final int index = loadingChunks.size();
                final int x = (spawn.getBlockX() >> 4) + index / width - chunkRadius;
                final int z = (spawn.getBlockZ() >> 4) + index % width - chunkRadius;
                loadingChunks.add(world.getChunkAtAsync(x, z));
            }
            final CompletableFuture<Chunk> future = loadingChunks.get(chunksCheckedForSigns);
            if (!future.isDone()) return false;
            findChunkSigns(future.join());
            chunksCheckedForSigns++;
            if (chunksCheckedForSigns == count) determineBoundaries();
            if (System.nanoTime() >= deadline) return false;
        }
        // All signs must be resolved before indexing the first chunk.
        while (indexedChunks < count) {
            indexArenaBlocks(loadingChunks.get(indexedChunks).join());
            indexedChunks++;
            if (System.nanoTime() >= deadline) return false;
        }
        loadingChunks.clear();
        info("Done processing:"
             + " [block]=" + coloredBlocks.size()
             + " [color]=" + colorPool.size()
             + " [spawn]=" + spawnLocations.size()
             + " [boundary]=" + boundaries.size()
             + " [credits]=" + creditSignsFound
             + " [time]=" + timeSignsFound);
        return true;
    }

    private void determineBoundaries() {
        // Determine boundaries.
        if (boundaries.size() == 2) {
            Location b1 = boundaries.get(0);
            Location b2 = boundaries.get(1);
            if (b1.getX() >= b2.getX()) {
                minX = b2.getX();
                maxX = b1.getX() + 1.0;
            } else {
                minX = b1.getX();
                maxX = b2.getX() + 1.0;
            }
            if (b1.getY() >= b2.getY()) {
                minY = b2.getY();
                maxY = b1.getY() + 1.0;
            } else {
                minY = b1.getY();
                maxY = b2.getY() + 1.0;
            }
            if (b1.getZ() >= b2.getZ()) {
                minZ = b2.getZ();
                maxZ = b1.getZ() + 1.0;
            } else {
                minZ = b1.getZ();
                maxZ = b2.getZ() + 1.0;
            }
        }
    }

    private void findChunkSigns(final Chunk chunk) {
        chunk.addPluginChunkTicket(game.getPlugin());
        for (BlockState state : chunk.getTileEntities()) {
            if (state instanceof Sign) {
                Sign signBlock = (Sign) state;
                Block attachedBlock;
                if (state.getBlockData() instanceof org.bukkit.block.data.type.Sign) {
                    attachedBlock = state.getBlock().getRelative(BlockFace.DOWN);
                } else if (state.getBlockData() instanceof org.bukkit.block.data.type.WallSign) {
                    org.bukkit.block.data.type.WallSign signBlockData = (org.bukkit.block.data.type.WallSign) state.getBlockData();
                    attachedBlock = state.getBlock().getRelative(signBlockData.getFacing().getOppositeFace());
                } else {
                    continue;
                }
                List<String> lines = new ArrayList<>();
                for (Component line : signBlock.getSide(Side.FRONT).lines()) {
                    lines.add(PlainTextComponentSerializer.plainText().serialize(line).toLowerCase());
                }
                String firstLine = lines.get(0);
                if (firstLine != null && firstLine.startsWith("[") && firstLine.endsWith("]")) {
                    // A sign with [BLOCK] defines that this block is
                    // a valid color block in the map. These are the
                    // blocks that will be replaced with a block from
                    // the color pool.
                    if (firstLine.equals("[block]")) {
                        BlockData data = attachedBlock.getBlockData();
                        coloredBlocks.add(data);
                        state.getBlock().setType(Material.AIR);
                        attachedBlock.setType(Material.AIR);
                        // A sign with [COLOR] defines that this block
                        // goes into the color pool. These are the
                        // colors that players will have to find and
                        // stand on during the game.
                    } else if (firstLine.equals("[color]")) {
                        BlockData data = attachedBlock.getBlockData();
                        colorPool.add(data);
                        state.getBlock().setType(Material.AIR);
                        attachedBlock.setType(Material.AIR);
                        // Spawn locations.
                    } else if (firstLine.equals("[spawn]")) {
                        Location location = state.getBlock().getLocation().add(.5, .5, .5);
                        Vector lookAt = world.getSpawnLocation().toVector().subtract(location.toVector());
                        location.setDirection(lookAt);
                        spawnLocations.add(location);
                        state.getBlock().setType(Material.AIR);
                        // Boundaries.
                    } else if (firstLine.equals("[boundary]")) {
                        Location location = state.getBlock().getLocation();
                        boundaries.add(location);
                        state.getBlock().setType(Material.AIR);
                        attachedBlock.setType(Material.AIR);
                        // Credits.
                    } else if (firstLine.equals("[credits]")) {
                        for (int i = 1; i < 4; ++i) {
                            String credit = lines.get(i);
                            if (credit != null && !credit.isEmpty()) {
                                credits.add(credit);
                            }
                        }
                        state.getBlock().setType(Material.AIR);
                        creditSignsFound += 1;
                    } else if (firstLine.equals("[time]")) {
                        String t = lines.get(1);
                        if (t != null && !t.isEmpty()) {
                            try {
                                time = Integer.parseInt(t);
                            } catch (NumberFormatException e) { }
                        }
                        if (time > -1) {
                            String l = lines.get(2);
                            if (l != null && !l.isEmpty()) {
                                if (l.toLowerCase().equals("lock")) lockTime = true;
                            }
                        }
                        state.getBlock().setType(Material.AIR);
                        timeSignsFound += 1;
                    }
                }
            }
        }
    }

    private void indexArenaBlocks(final Chunk chunk) {
        final int minHeight = world.getMinHeight();
        final int maxHeight = world.getMaxHeight();
        final ChunkSnapshot snapshot = chunk.getChunkSnapshot(false, false, false, false);
        for (int baseY = minHeight; baseY < maxHeight; baseY += 16) {
            // Paper indexes snapshot sections relative to the world's minimum height.
            if (snapshot.isSectionEmpty((baseY - minHeight) >> 4)) continue;
            for (int y = baseY; y < baseY + 16; y++) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        if (snapshot.getBlockType(x, y, z).isAir()) continue;
                        final Block block = chunk.getBlock(x, y, z);
                        if (coloredBlocks.contains(block.getBlockData())) {
                            replacedBlocks.add(block);
                        }
                        if (isBlockWithinCuboid(block)) {
                            removalCandidates.add(block);
                        }
                    }
                }
            }
        }
    }

    public void randomizeBlocks() {
        restorePaintedBlocks();
        replaceBlocks();
    }

    // Replaces blocks with color blocks.
    // This is a part of the map preparation logic that one potentially could have a little fun with, using different algorithms and such.
    // For now it's real simple by distributing every color from the pool evenly(-ish) throughout the map.
    // This makes sure that every color is represented.
    private void replaceBlocks() {
        final int numberOfBlocks = replacedBlocks.size();
        final int numberOfColors = colorPool.size();
        if (numberOfColors == 0 || numberOfBlocks == 0) {
            game.denyStart = true;
            warn("No [BLOCK] and/or [COLOR] configured. Skipping the part that replaces blocks in the map");
            if (numberOfBlocks == 0) {
                game.debugStrings.add("No [BLOCK] blocks were configured.");
            }
            if (numberOfColors == 0) {
                game.debugStrings.add("No [COLOR] blocks were configured.");
            }
            return;
        }
        // Need to have exactly two boundaries.
        if (boundaries.size() > 0 && boundaries.size() != 2) {
            game.denyStart = true;
            warn("Map boundaries misconfigured. Skipping the part that replaces blocks in the map");
            game.debugStrings.add("There must be two and only two [BOUNDARY] signs.");
            return;
        }
        // Determine correct and wrong colors
        final BlockData correctColor = game.getCurrentColor();
        final List<BlockData> wrongColors = new ArrayList<>();
        for (BlockData color : colorPool) {
            if (!color.equals(correctColor)) wrongColors.add(color);
        }
        if (wrongColors.isEmpty()) wrongColors.add(correctColor); // failsafe
        Collections.shuffle(wrongColors);
        // Calculate new color distribution.  There is always a
        // certain number of correct colors plus some wrong colors.
        double correctFraction = game.getPlugin().getSaveState().isEvent()
            ? 0.25
            : 0.5;
        for (int i = 0; i < game.getCurrentRoundIdx(); i += 1) {
            correctFraction *= 0.9;
        }
        final int correctColorCount = Math.min(numberOfBlocks, Math.max(game.goldenBlockCount(), (int) (numberOfBlocks * correctFraction)));
        final int wrongColorCount = numberOfBlocks - correctColorCount;
        game.getPlugin().getLogger().info("Correct Colors: "
                                          + Math.round(correctFraction * 100.0) + "% "
                                          + correctColorCount + "/" + numberOfBlocks);
        final List<BlockData> newColors = new ArrayList<>(numberOfBlocks);
        for (int i = 0; i < correctColorCount; i += 1) {
            newColors.add(correctColor);
        }
        for (int i = 0; i < wrongColorCount; i += 1) {
            newColors.add(wrongColors.get(i % wrongColors.size()));
        }
        Collections.shuffle(newColors);
        for (int i = 0; i < numberOfBlocks; i += 1) {
            replacedBlocks.get(i).setBlockData(newColors.get(i), false);
        }
    }

    void hideColors() {
        final BlockData gray = Material.GRAY_CONCRETE.createBlockData();
        for (final Block block : replacedBlocks) {
            paintedBlocks.put(Vec3i.of(block), block.getBlockData());
            block.setBlockData(gray, false);
        }
    }

    // Remove blocks that are not the currently active color.
    public void removeBlocks(final BlockData currentColor) {
        removedBlocksSolid.clear();
        removedBlocksUnsolid.clear();
        for (Block block : removalCandidates) {
            final BlockData data = block.getBlockData();
            if (data.getMaterial().isAir() || data.equals(currentColor)) continue;
            if (data.getMaterial().isSolid()) {
                removedBlocksSolid.add(block.getState());
            } else {
                removedBlocksUnsolid.add(block.getState());
            }
        }
        // Remove attachments before their supports and restore them in reverse order.
        for (BlockState state : removedBlocksUnsolid) {
            state.getBlock().setType(Material.AIR, false);
        }
        for (BlockState state : removedBlocksSolid) {
            state.getBlock().setType(Material.AIR, false);
        }
    }

    public void restoreBlocks() {
        for (BlockState entry : removedBlocksSolid) {
            entry.update(true, false);
        }
        for (BlockState entry : removedBlocksUnsolid) {
            entry.update(true, false);
        }
        restorePaintedBlocks();
    }

    boolean paintBlock(final Block block, final Color dyeColor) {
        final BlockData original = block.getBlockData();
        if (Color.fromBlockData(original) == dyeColor) return false;
        final BlockData painted = dyeColor.stain(original);
        paintedBlocks.putIfAbsent(Vec3i.of(block), original);
        block.setBlockData(painted);
        return true;
    }

    void restorePaintedBlocks() {
        for (Map.Entry<Vec3i, BlockData> entry : paintedBlocks.entrySet()) {
            entry.getKey().toBlock(world).setBlockData(entry.getValue(), false);
        }
        paintedBlocks.clear();
    }

    public boolean isBlockWithinCuboid(Block b) {
        if (boundaries.size() > 0) {
            double x = b.getX();
            double y = b.getY();
            double z = b.getZ();
            return new Vector(x, y, z).isInAABB(new Vector(minX, minY, minZ), new Vector(maxX, maxY, maxZ));
        }
        return true;
    }

    public boolean isWithinBoundariesOrBelow(Location location) {
        if (boundaries.size() == 0) return true;
        double x = location.getX();
        double y = location.getY();
        double z = location.getZ();
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ && y <= maxY;
    }

    /**
     * Remove ender pearls still in the air to prevent cheating.
     */
    public void removeEnderPearls() {
        for (Entity e: world.getEntities()) {
            if (e.getType() == EntityType.ENDER_PEARL) {
                e.remove();
            }
        }
    }

    public void cleanUp() {
        world.removePluginChunkTickets(game.getPlugin());
        clearHighlightBlocks();
        for (Player player : world.getPlayers()) {
            Players.heal(player);
            player.eject();
            player.leaveVehicle();
            player.teleport(game.getPlugin().getLobbyWorld().getSpawnLocation());
            Players.reset(player);
        }
        Files.deleteWorld(world);
    }
}
