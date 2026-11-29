package net.newgen.client.mixin.utility;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.newgen.client.core.HiddenClientCommands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hides other mods' client command roots that we don't want players to see (OneConfig's
 * {@code /oneconfig} and {@code /ocfg}) from the vanilla chat suggestions and tab-complete.
 *
 * <p>Vanilla {@code CommandSuggestions} reads its tree from {@link ClientPacketListener#getCommands()}.
 * Fabric copies client commands into that tree only for suggestions; it runs them from its own
 * dispatcher ({@code ClientCommandInternals.activeDispatcher}), so a command typed in full still works.
 * Nothing in OneConfig is touched: this only edits the vanilla suggestion tree.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientCommandsHideMixin {
    @Inject(method = "getCommands", at = @At("RETURN"), require = 0)
    private void newgen$hideCommandRoots(CallbackInfoReturnable<CommandDispatcher<ClientSuggestionProvider>> cir) {
        HiddenClientCommands.prune(cir.getReturnValue());
    }
}
