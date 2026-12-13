package io.github.feydk.colorfall;

import com.cavetale.core.event.hud.PlayerHudEvent;
import com.cavetale.core.event.hud.PlayerHudPriority;
import com.cavetale.core.event.player.PlayerTPAEvent;
import com.cavetale.fam.trophy.Highscore;
import com.cavetale.mytems.item.trophy.TrophyCategory;
import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import io.github.feydk.colorfall.util.Players;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

@RequiredArgsConstructor
public final class EventListener implements Listener {
    private final ColorfallPlugin plugin;

    private boolean isColorfallWorld(final World world) {
        return world.equals(plugin.getLobbyWorld()) || ColorfallGame.in(world) != null;
    }

    // Called whenever a player joins. This could be after a player disconnect during a game, for instance.
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        if (player.getWorld().equals(plugin.getLobbyWorld())) {
            Players.reset(player);
            return;
        }
        enterArena(player);
    }

    @EventHandler
    public void onPlayerChangedWorld(final PlayerChangedWorldEvent event) {
        final Player player = event.getPlayer();
        releaseCountdownLock(player, event.getFrom());
        enterArena(player);
    }

    private void enterArena(final Player player) {
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        if (game == null) return;
        final GamePlayer gp = game.getGamePlayer(player);
        gp.setDisconnectedTicks(0);
        if (!gp.isPlayer() || game.getState() == GameState.END) {
            gp.setSpectator();
            game.inviteToVote(player);
        } else {
            player.setGameMode(gp.diedThisRound() ? GameMode.SPECTATOR : GameMode.ADVENTURE);
            if (game.getState() == GameState.COUNTDOWN_TO_START) gp.lockForCountdown(player);
            if (game.getState() == GameState.STARTED) game.startPlaying(player, gp);
        }
    }

    @EventHandler
    public void onPlayerQuit(final PlayerQuitEvent event) {
        final Player player = event.getPlayer();
        releaseCountdownLock(player, player.getWorld());
    }

    private void releaseCountdownLock(final Player player, final World world) {
        final ColorfallGame game = ColorfallGame.in(world);
        if (game == null) return;
        final GamePlayer gp = game.getGamePlayers().get(player.getUniqueId());
        if (gp != null) gp.releaseCountdownLock(player);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerToggleFlight(final PlayerToggleFlightEvent event) {
        final Player player = event.getPlayer();
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        if (game == null) return;
        final GamePlayer gp = game.getGamePlayers().get(player.getUniqueId());
        if (gp != null && gp.isCountdownLocked()) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        final Player player = event.getPlayer();
        final ColorfallGame game = ColorfallGame.in(event.getTo().getWorld());
        if (game == null) return;
        if (event.getCause() != TeleportCause.ENDER_PEARL) {
            return;
        }
        if (!game.getGameMap().isBlockWithinCuboid(event.getTo().getBlock())) {
            event.setCancelled(true);
        } else {
            game.getGamePlayer(player).addEnderpearl();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onThrowSnowball(final PlayerLaunchProjectileEvent event) {
        if (!(event.getProjectile() instanceof Snowball)) return;
        final Player player = event.getPlayer();
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        if (game != null && game.hasUnlimitedSnowballs(player)) event.setShouldConsume(false);
    }

    @EventHandler
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        final ColorfallGame game = ColorfallGame.in(event.getEntity().getWorld());
        if (game == null) return;
        if (event.getEntity() instanceof Snowball snowball) {
            if (snowball.getShooter() instanceof Player playerThrower) {
                game.getGamePlayer(playerThrower).addSnowball();
            }
        }
    }

    @EventHandler
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        if (game == null) return;
        if (event.getDamager() instanceof Snowball snowball) {
            if (snowball.getShooter() instanceof Player playerThrower) {
                game.getGamePlayer(playerThrower).addSnowballHit();
            }
        }
        player.setHealth(20);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpeedEffect(final EntityPotionEffectEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        final PotionEffect effect = event.getNewEffect();
        if (effect == null || !effect.getType().equals(PotionEffectType.SPEED) || effect.getAmplifier() != 2) return;
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        if (game != null && game.blockUnexpectedSpeed(player, event.getCause().name())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onKnockback(final EntityKnockbackEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        if (game != null && game.isAnchored(player)) event.setCancelled(true);
    }

    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (!isColorfallWorld(event.getEntity().getWorld())) return;
        if (event.getEntity() instanceof ArmorStand) {
            event.setCancelled(true);
            return;
        }
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (player.getWorld().equals(plugin.getLobbyWorld()) && event.getCause() == DamageCause.VOID) {
            event.setCancelled(true);
            Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline() || !player.getWorld().equals(plugin.getLobbyWorld())) return;
                    player.teleport(plugin.getLobbyWorld().getSpawnLocation());
                    Players.reset(player);
                });
            return;
        }
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        if (game == null) {
            event.setCancelled(true);
            return;
        }
        final GamePlayer gp = game.getGamePlayer(player);
        // Ok, this isn't pretty. But..
        // It seems that when a player is teleported, any fall damage he is due to take is inflicted immediately. Even when falling into the void.
        // This peculiarity leads to the player dying twice, once by falling out of the world and then by taking fall damage.
        // So, to avoid double deaths I check if the player last died less than 500 ms ago.
        if ((gp.getLastDeath() > 0 && System.currentTimeMillis() - gp.getLastDeath() <= 500) || gp.diedThisRound()) {
            event.setCancelled(true);
            return;
        }
        final boolean didFallOut = event.getCause() == DamageCause.VOID
            || (event.getCause() == DamageCause.FALL && !game.getGameMap().isBlockWithinCuboid(player.getLocation().getBlock()));
        if (didFallOut) {
            event.setCancelled(true);
            Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline() || ColorfallGame.in(player.getWorld()) != game || gp.diedThisRound()) return;
                    player.setHealth(20);
                    player.setVelocity(new Vector().zero());
                    Location location = gp.getSpawnLocation();
                    if (location == null) location = player.getWorld().getSpawnLocation();
                    player.teleport(location);
                    player.setHealth(20.0);
                    if (game.getState() == GameState.STARTED && gp.isPlayer()) {
                        player.setGameMode(GameMode.SPECTATOR);
                        gp.died();
                    }
                });
        } else {
            player.setHealth(20);
            if (event.getCause() != DamageCause.ENTITY_ATTACK && event.getCause() != DamageCause.PROJECTILE) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        if (!isColorfallWorld(event.getEntity().getWorld())) return;
        event.setFoodLevel(20);
        Bukkit.getScheduler().runTask(plugin, () -> {
                if (isColorfallWorld(event.getEntity().getWorld())) {
                    event.getEntity().setSaturation(20.0f);
                }
            });
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (isColorfallWorld(event.getBlock().getWorld()) && event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        final Player player = event.getPlayer();
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        if (game == null) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        switch (event.getAction()) {
        case RIGHT_CLICK_BLOCK:
        case RIGHT_CLICK_AIR:
            if (game.onPlayerRightClick(player, player.getInventory().getItemInMainHand(), event.getClickedBlock())) {
                event.setCancelled(true);
            }
        default: return;
        }
    }
    @EventHandler(ignoreCancelled = true)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        final Player player = event.getPlayer();
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        if (game == null) return;
        if (event.getHand() == EquipmentSlot.HAND && game.tryUseItemInHand(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerInteractAtEntity(PlayerInteractAtEntityEvent event) {
        final Player player = event.getPlayer();
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        if (game == null) return;
        if (event.getHand() == EquipmentSlot.HAND && game.tryUseItemInHand(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPistonExtend(BlockPistonExtendEvent event) {
        final ColorfallGame game = ColorfallGame.in(event.getBlock().getWorld());
        if (game == null) return;
        if (game.isDisallowPistons()) event.setCancelled(true);
    }

    @EventHandler
    public void onLeavesDecay(LeavesDecayEvent event) {
        if (!isColorfallWorld(event.getBlock().getWorld())) return;
        event.setCancelled(true);
    }

    @EventHandler
    public void onAsyncPlayerSpawnLocation(final AsyncPlayerSpawnLocationEvent event) {
        final UUID uuid = event.getConnection().getProfile().getId();
        final Location original = event.getSpawnLocation();
        try {
            final Location location = Bukkit.getScheduler().callSyncMethod(plugin, () -> {
                    final ColorfallGame game = ColorfallGame.in(original.getWorld());
                    return game != null ? game.getJoinSpawnOverride(uuid) : null;
                }).get();
            if (location != null) event.setSpawnLocation(location);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (final CancellationException | IllegalPluginAccessException exception) {
            // The plugin was disabled while the player was joining.
        } catch (final ExecutionException exception) {
            throw new IllegalStateException("Could not resolve spawn location for " + uuid, exception.getCause());
        }
    }

    @EventHandler
    public void onProjectileHit(ProjectileHitEvent event) {
        final ColorfallGame game = ColorfallGame.in(event.getEntity().getWorld());
        if (game == null) return;
        if (!(event.getEntity() instanceof Snowball proj)) return;
        if (!(event.getHitEntity() instanceof Player victim)) return;
        event.setCancelled(true);
        if (game.getRoundState() != RoundState.RUNNING) return;
        if (game.isAnchored(victim)) {
            proj.remove();
            victim.playSound(victim.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1f);
            return;
        }
        Vector velo = proj.getVelocity().normalize().setY(0);
        if (velo.length() < 0.01) return;
        velo = velo.setY(0.25).normalize();
        victim.setVelocity(velo.multiply(3.0));
        victim.getWorld().spawnParticle(Particle.ITEM_SNOWBALL, proj.getLocation(), 48, 0.2, 0.2, 0.2, 0.0);
        victim.getWorld().playSound(proj.getLocation(), Sound.BLOCK_SNOW_BREAK, SoundCategory.MASTER, 2.0f, 1.0f);
        if (proj.getShooter() instanceof Player launcher) {
            launcher.playSound(launcher.getLocation(), Sound.ENTITY_ARROW_HIT_PLAYER, SoundCategory.MASTER, 1.0f, 1.0f);
            victim.sendMessage(text(launcher.getName() + " hit you with a snowball", RED));
        }
    }

    @EventHandler
    private void onBlockExplode(BlockExplodeEvent event) {
        if (!isColorfallWorld(event.getBlock().getWorld())) return;
        event.blockList().clear();
        event.setCancelled(true);
    }

    @EventHandler
    private void onHangingBreak(HangingBreakEvent event) {
        if (!isColorfallWorld(event.getEntity().getWorld())) return;
        event.setCancelled(true);
    }

    @EventHandler
    private void onPlayerArmorStandManipulate(PlayerArmorStandManipulateEvent event) {
        if (!isColorfallWorld(event.getRightClicked().getWorld())) return;
        event.setCancelled(true);
    }

    @EventHandler
    protected void onPlayerHud(PlayerHudEvent event) {
        final ColorfallGame game = ColorfallGame.in(event.getPlayer().getWorld());
        if (game != null) {
            game.onPlayerHud(event);
            return;
        }
        if (!event.getPlayer().getWorld().equals(plugin.getLobbyWorld())) return;
        final List<Component> lines = new ArrayList<>();
        lines.add(plugin.TITLE);
        if (plugin.saveState.event) {
            lines.addAll(Highscore.sidebar(plugin.highscore, TrophyCategory.MEDAL));
        }
        event.sidebar(PlayerHudPriority.HIGHEST, lines);
    }

    /**
     * Prevent falling block spawning.
     */
    @EventHandler(ignoreCancelled = false, priority = EventPriority.LOWEST)
    private void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (!isColorfallWorld(event.getBlock().getWorld())) return;
        event.setCancelled(true);
    }

    @EventHandler
    private void onEntitySpawn(EntitySpawnEvent event) {
        if (!isColorfallWorld(event.getEntity().getWorld())) return;
        if (event.getEntity().getType() == EntityType.FALLING_BLOCK) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    private void onPlayerTPA(PlayerTPAEvent event) {
        final ColorfallGame game = ColorfallGame.in(event.getTarget().getWorld());
        if (game == null) return;
        event.setCancelled(true);
    }
}
