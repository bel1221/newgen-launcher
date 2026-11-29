package net.newgen.client.mixin.visual;

import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
import net.newgen.client.mods.visual.HitboxMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hitboxes: while the mod is on it replaces the vanilla F3+B boxes, so the two never draw on top of each other. */
@Mixin(EntityHitboxDebugRenderer.class)
public class EntityHitboxDebugRendererMixin {
	@Inject(method = "emitGizmos", at = @At("HEAD"), cancellable = true)
	private void newgen$replaceVanillaHitboxes(CallbackInfo ci) {
		if (HitboxMod.I.enabled) ci.cancel();
	}
}
