package io.github.feydk.colorfall;

import com.cavetale.core.command.AbstractCommand;
import org.bukkit.entity.Player;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.RED;

public final class ColorfallCommand extends AbstractCommand<ColorfallPlugin> {
    protected ColorfallCommand(final ColorfallPlugin plugin) {
        super(plugin, "colorfall");
    }

    @Override
    protected void onEnable() {
        rootNode.description("Colorfall command");
        rootNode.addChild("vote")
            .description("Vote for the next special round")
            .playerCaller(this::vote);
    }

    private boolean vote(final Player player, final String[] args) {
        if (args.length != 0) return false;
        final ColorfallGame game = ColorfallGame.in(player.getWorld());
        final RoundVote vote = game != null ? game.voteFor(player) : null;
        if (vote == null) {
            player.sendMessage(text("Only spectators can vote during an open ballot.", RED));
        } else {
            vote.open(player);
        }
        return true;
    }
}
