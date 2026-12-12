package io.github.feydk.colorfall;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import static net.kyori.adventure.text.Component.space;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.Component.textOfChildren;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class RoundVote {
    private final int round;
    private final Map<UUID, SpecialRound> votes = new HashMap<>();
    private final List<SpecialRound> choices;

    RoundVote(final int round, final SpecialRound previous) {
        this.round = round;
        final List<SpecialRound> pool = new ArrayList<>(List.of(SpecialRound.values()));
        pool.remove(previous);
        Collections.shuffle(pool);
        choices = List.copyOf(pool.subList(0, 3));
    }

    void invite(final Player player) {
        player.sendMessage(text("Vote for round " + round + "! [Click to vote]", GOLD)
                           .clickEvent(ClickEvent.runCommand("/colorfall vote")));
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.6f, 1.5f);
    }

    void open(final Player player) {
        final List<ActionButton> buttons = new ArrayList<>();
        for (final SpecialRound rule : choices) {
            final boolean selected = votes.get(player.getUniqueId()) == rule;
            buttons.add(ActionButton.builder(textOfChildren(rule.icon.component, space(), text(rule.title, selected ? GREEN : WHITE)))
                        .tooltip(text(rule.description))
                        .action(action(player.getUniqueId(), rule))
                        .build());
        }
        buttons.add(ActionButton.builder(text("Abstain", GRAY)).action(action(player.getUniqueId(), null)).build());
        player.showDialog(Dialog.create(factory -> factory.empty()
                                         .base(DialogBase.builder(text("Vote for round " + round, GOLD)).build())
                                         .type(DialogType.multiAction(buttons).columns(1).build())));
    }

    private DialogAction action(final UUID voter, final SpecialRound choice) {
        return DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player player) || !player.getUniqueId().equals(voter)) return;
                final ColorfallGame game = ColorfallGame.in(player.getWorld());
                if (game == null || game.voteFor(player) != this) {
                    player.sendMessage(text("Voting has closed.", RED));
                    return;
                }
                if (choice == null) {
                    votes.remove(voter);
                    player.sendMessage(text("You abstained.", GRAY));
                } else {
                    votes.put(voter, choice);
                    player.sendMessage(text("You voted for " + choice.title + ".", GREEN));
                }
            }, ClickCallback.Options.builder().uses(1).build());
    }

    SpecialRound winner() {
        final List<SpecialRound> leaders = new ArrayList<>();
        int best = 0;
        for (final SpecialRound rule : choices) {
            final int count = Collections.frequency(votes.values(), rule);
            if (count < best) continue;
            if (count > best) leaders.clear();
            leaders.add(rule);
            best = count;
        }
        return leaders.get(ThreadLocalRandom.current().nextInt(leaders.size()));
    }
}
