package net.newgen.client.mixin.visual;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.newgen.client.mods.visual.LightingMod;
import net.newgen.client.mods.visual.ParticleChangerMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Particle Changer: hides the particles of blocks being mined and broken.
 * Lighting (fullbright, flat shading): every block face as bright as the top one. Sodium's LevelSlice.getShade
 * forwards to this method, so its chunk meshes follow too.
 */
@Mixin(ClientLevel.class)
public class ClientLevelMixin {
	@Inject(method = {"addDestroyBlockEffect", "addBreakingBlockEffect"}, at = @At("HEAD"), cancellable = true)
	private void newgen$hideBlockParticles(CallbackInfo ci) {
		if (ParticleChangerMod.I.enabled && ParticleChangerMod.I.hideBlockBreak.value) ci.cancel();
	}

	@ModifyReturnValue(method = "getShade", at = @At("RETURN"), require = 0)
	private float newgen$flatFaces(float original) {
		return LightingMod.I.flatShading() ? 1.0f : original;
	}
}
