package io.github.feydk.colorfall;

import com.cavetale.mytems.Mytems;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
enum SpecialRound {
    DISCO_FEVER(Mytems.RAINBOW_XYLOPHONE, "Disco Fever", "Colors shuffle every two seconds until the final three!"),
    BLACKOUT(Mytems.BLIND_EYE, "Blackout", "Find your color in the dark without glowing outlines."),
    NEED_FOR_SPEED(Mytems.LIGHTNING, "Need for Speed", "Everyone gets Speed III until the floor drops!"),
    JACKPOT(Mytems.RAINBOW_KITTY_COIN, "Jackpot", "Five Golden Blocks and double powerup drops!"),
    MEMORY(Mytems.DICE_ROLL, "Memory Round", "Remember the glowing blocks. Right-click gray tiles to check them!"),
    LOW_GRAVITY(Mytems.EAGLE, "Low Gravity", "Jump higher and fall slowly until the floor drops."),
    SNOWBALL_FRENZY(Mytems.SNOWFLAKE, "Snowball Frenzy", "Throw unlimited snowballs until the floor drops!");

    final Mytems icon;
    final String title;
    final String description;
}
