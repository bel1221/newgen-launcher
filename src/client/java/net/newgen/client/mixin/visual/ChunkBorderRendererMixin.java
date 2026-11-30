package net.newgen.client.mixin.visual;

import net.minecraft.client.renderer.debug.ChunkBorderRenderer;
import net.newgen.client.mods.visual.ChunkBordersMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chunk Borders: while the mod is on it replaces the vanilla F3+G borders, so the two never draw on top of each other. */
@Mixin(ChunkBorderRenderer.class)
public class ChunkBorderRendererMixin {
	@Inject(method = "emitGizmos", at = @At("HEAD"), cancellable = true)
	private void newgen$replaceVanillaChunkBorders(CallbackInfo ci) {
		if (ChunkBordersMod.I.enabled) ci.cancel();
	}
}
