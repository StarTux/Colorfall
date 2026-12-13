package io.github.feydk.colorfall;

import com.cavetale.mytems.Mytems;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.Arrays;
import java.util.List;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.DARK_AQUA;
import static net.kyori.adventure.text.format.NamedTextColor.GRAY;
import static net.kyori.adventure.text.format.NamedTextColor.RED;
import static net.kyori.adventure.text.format.TextDecoration.ITALIC;

@Getter
@RequiredArgsConstructor
public enum Powerup {
    HEART("Heart"),
    MAGNET("Magnet"),
    ANCHOR("Anchor"),
    FEATHER("Feather"),
    ENDER_PEARL("EnderPearl"),
    SPECIAL_DYE("SpecialDye"),
    SPECIAL_CLOCK("SpecialClock"),
    SNOWBALLS("Snowballs"),
    RANDOMIZER("Randomizer");

    private final String key;

    public static Powerup fromKey(final String key) {
        for (Powerup powerup : values()) {
            if (powerup.key.equals(key)) return powerup;
        }
        return null;
    }

    public static List<String> keys() {
        return Arrays.stream(values()).map(Powerup::getKey).toList();
    }

    public ItemStack create(final GameMap map) {
        return switch (this) {
        case HEART -> decorate(ItemStack.of(Material.HEART_OF_THE_SEA), Mytems.HEART, text("Extra Life", RED),
                               List.of(text("Right-click to gain one life.", GRAY)));
        case MAGNET -> decorate(ItemStack.of(Material.IRON_NUGGET), Mytems.MAGNET, text("Magnet"),
                                List.of(text("Right-click to pull players", DARK_AQUA),
                                        text("within 8 blocks toward you.", DARK_AQUA)));
        case ANCHOR -> decorate(ItemStack.of(Material.IRON_INGOT), Mytems.FLAME_SHIELD, text("Anchor"),
                                List.of(text("Right-click to resist knockback", DARK_AQUA),
                                        text("and magnets for 5 seconds.", DARK_AQUA)));
        case FEATHER -> decorate(ItemStack.of(Material.FEATHER), Mytems.EAGLE, text("Feather"),
                                 List.of(text("Right-click in midair to jump", DARK_AQUA),
                                         text("up and forward, even while falling.", DARK_AQUA)));
        case ENDER_PEARL -> ItemStack.of(Material.ENDER_PEARL);
        case SNOWBALLS -> ItemStack.of(Material.SNOWBALL);
        case SPECIAL_DYE -> createDye(map);
        case SPECIAL_CLOCK -> decorate(ItemStack.of(Material.CLOCK), Mytems.COLORFALL_HOURGLASS, text("Stop time"),
                                       List.of(text("Use the clock to extend", DARK_AQUA),
                                               text("the round by 5 seconds.", DARK_AQUA)));
        case RANDOMIZER -> decorate(ItemStack.of(Material.EMERALD), Mytems.DICE_ROLL, text("Randomizer"),
                                    List.of(text("Use this to shuffle", DARK_AQUA),
                                            text("the map colors.", DARK_AQUA)));
        };
    }

    private static ItemStack createDye(final GameMap map) {
        final BlockData data = map.getRandomFromColorPool();
        final Color color = data != null ? Color.fromBlockData(data) : Color.BLACK;
        final Mytems brush = Mytems.valueOf(color.name() + "_PAINTBRUSH");
        return decorate(ItemStack.of(color.getDyeMaterial()), brush, text(color.niceName, color.toTextColor()),
                        List.of(text("Turn a colored block", GRAY),
                                text("into this color.", GRAY),
                                text("The block will reset", GRAY),
                                text("when the round is over.", GRAY)));
    }

    private static ItemStack decorate(final ItemStack stack, final Mytems model, final Component name, final List<Component> lore) {
        stack.setData(DataComponentTypes.ITEM_MODEL, model.getNamespacedKey());
        stack.setData(DataComponentTypes.CUSTOM_NAME, name.decoration(ITALIC, false));
        stack.setData(DataComponentTypes.LORE,
                      ItemLore.lore(lore.stream().map(line -> line.decoration(ITALIC, false)).toList()));
        return stack;
    }
}
