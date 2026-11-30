package net.newgen.client.mixin.visual;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.newgen.client.mods.visual.ChunkBordersMod;
import net.newgen.client.mods.visual.HitboxMod;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * F3+B (Hitboxes) and F3+G (Chunk Borders): while our mod is on, the press toggles our overlay instead of vanilla's.
 * Vanilla's boxes and borders are not drawn while our mods are on (EntityHitboxDebugRendererMixin,
 * ChunkBorderRendererMixin), so this is the only toggle that changes anything visible. It also works where vanilla
 * skips these keys because the server reduces debug info. The feedback line is vanilla's own ("Hitboxes: shown"),
 * with vanilla's translations. handleDebugKeys only runs while F3 is held, once per key press.
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerF3Mixin {
	@Shadow @Final private Minecraft minecraft;

	@Shadow
	private void debugFeedbackTranslated(String key, Object... args) {
		throw new AssertionError();
	}

	@Inject(method = "handleDebugKeys", at = @At("HEAD"), cancellable = true)
	private void newgen$ourF3Toggles(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
		if (minecraft.player == null) return;
		if (HitboxMod.I.enabled && minecraft.options.keyDebugShowHitboxes.matches(event)) {
			debugFeedbackTranslated(HitboxMod.I.pressF3B() ? "debug.show_hitboxes.on" : "debug.show_hitboxes.off");
			cir.setReturnValue(true);
		} else if (ChunkBordersMod.I.enabled && minecraft.options.keyDebugShowChunkBorders.matches(event)) {
			debugFeedbackTranslated(ChunkBordersMod.I.pressF3G() ? "debug.chunk_boundaries.on" : "debug.chunk_boundaries.off");
			cir.setReturnValue(true);
		}
	}
}
