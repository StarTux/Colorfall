package io.github.feydk.colorfall;

import com.cavetale.mytems.Mytems;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
enum SpecialRound {
    MEMORY(Mytems.DICE_ROLL, "Memory Round", "Memorize the colors before the floor turns gray!"),
    LOW_GRAVITY(Mytems.EAGLE, "Low Gravity", "Jump higher and fall slowly until the floor drops."),
    SNOWBALL_FRENZY(Mytems.SNOWFLAKE, "Snowball Frenzy", "Throw unlimited snowballs until the floor drops!");

    final Mytems icon;
    final String title;
    final String description;
}
