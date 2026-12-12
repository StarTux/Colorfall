package io.github.feydk.colorfall;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.inventory.ItemStack;

public final class Round {
    private long durationTicks;
    private boolean pvp;
    private boolean randomize;
    private final Map<Powerup, Double> powerups = new EnumMap<>(Powerup.class);
    private double pvpChance;
    private double randomizeChance;

    public void setDuration(long ticks) {
        durationTicks = ticks;
    }

    public void setPvp(boolean pvp) {
        this.pvp = pvp;
    }

    public void setRandomize(boolean randomize) {
        this.randomize = randomize;
    }

    void addPowerup(final Powerup powerup, final double percentage) {
        powerups.put(powerup, percentage);
    }

    public long getDuration() {
        return durationTicks;
    }

    public boolean getPvp() {
        return pvp;
    }

    public boolean getRandomize() {
        return randomize;
    }

    public void setPvpChance(double chance) {
        pvpChance = chance;
    }

    public void setRandomizeChance(double chance) {
        randomizeChance = chance;
    }

    public double getPvpChance() {
        return pvpChance;
    }

    public double getRandomizeChance() {
        return randomizeChance;
    }

    public Round copy() {
        final Round r = new Round();
        r.durationTicks = this.durationTicks;
        r.powerups.putAll(this.powerups);
        r.pvpChance = this.pvpChance;
        r.randomizeChance = this.randomizeChance;
        return r;
    }

    ItemStack randomPowerup(final GameMap map) {
        final List<Powerup> choices = powerups.keySet().stream().filter(key -> powerups.get(key) > 0).toList();
        if (choices.isEmpty()) return Powerup.FEATHER.create(map);
        return choices.get(ThreadLocalRandom.current().nextInt(choices.size())).create(map);
    }

    public List<ItemStack> getDistributedPowerups(final GameMap map) {
        final List<ItemStack> items = new ArrayList<>();
        for (Map.Entry<Powerup, Double> entry : powerups.entrySet()) {
            if (Math.random() * 100.0 < entry.getValue()) {
                items.add(entry.getKey().create(map));
            }
        }
        return items;
    }
}
