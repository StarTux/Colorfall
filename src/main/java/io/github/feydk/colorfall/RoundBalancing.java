package io.github.feydk.colorfall;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

record RoundBalancing(int round, SpecialRound specialRound) {
    // Lose one second every three rounds, reaching seven seconds in round 25.
    int durationTicks() {
        return 20 * Math.max(7, 15 - (round - 1) / 3);
    }

    // Round zero is the initial floor shown during the countdown.
    static double safeFraction(final int round, final boolean event) {
        return (event ? 0.25 : 0.50) * Math.pow(0.9, round);
    }

    // Interpolate percentages from round 1 to round 25, then hold steady.
    private double scale(final int first, final int last) {
        final double progress = Math.clamp((round - 1) / 24.0, 0.0, 1.0);
        return first + (last - first) * progress;
    }

    boolean allowsRandomizer() {
        return specialRound != SpecialRound.MEMORY && specialRound != SpecialRound.DISCO_FEVER;
    }

    boolean rollShuffle() {
        return allowsRandomizer() && ThreadLocalRandom.current().nextDouble(100) < scale(10, 50);
    }

    double dropPercent(final Powerup powerup) {
        return switch (powerup) {
        case HEART -> 0; // Golden Blocks only
        case ENDER_PEARL, FEATHER, ANCHOR -> 10;
        case SPECIAL_DYE -> scale(20, 5);
        case SPECIAL_CLOCK -> scale(8, 2);
        case SNOWBALLS -> scale(5, 35);
        case MAGNET -> scale(3, 15);
        case RANDOMIZER -> scale(3, 15);
        };
    }

    // Each player contributes one independent roll per item to the arena.
    List<Powerup> rollDrops() {
        final List<Powerup> drops = new ArrayList<>();
        for (final Powerup powerup : Powerup.values()) {
            if (ThreadLocalRandom.current().nextDouble(100) >= dropPercent(powerup)) continue;
            drops.add(powerup);
            if (specialRound == SpecialRound.JACKPOT) drops.add(powerup);
        }
        return drops;
    }

    Powerup goldenReward(final GamePlayer gp) {
        if (!gp.isHeartAwarded() && ThreadLocalRandom.current().nextInt(100) < 5) {
            gp.setHeartAwarded(true);
            return Powerup.HEART;
        }
        // Otherwise award one regular item weighted by its drop rate.
        final Powerup[] choices = Powerup.values();
        double total = 0;
        for (final Powerup powerup : choices) total += dropPercent(powerup);
        double roll = ThreadLocalRandom.current().nextDouble(total);
        for (final Powerup powerup : choices) {
            roll -= dropPercent(powerup);
            if (roll < 0) return powerup;
        }
        return choices[choices.length - 1];
    }
}
