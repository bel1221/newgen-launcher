package net.newgen.client.mixin.visual;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.newgen.client.mods.visual.LightingMod;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * Lighting. Fullbright: instead of the light map pass (a GPU shader since 1.21.5), the 16x16 light map is cleared to
 * white, so every light level samples full brightness. Gamma boost: the brightness option read above 100%.
 */
@Mixin(LightTexture.class)
public class LightTextureMixin {
	@Shadow @Final private GpuTexture texture;
	@Shadow private boolean updateLightTexture;

	/** This instance's texture has been cleared white and no vanilla pass has run since. Per instance: a new
	 * LightTexture (and so a new texture) starts false. */
	@Unique private boolean newgen$cleared;

	/**
	 * The method starts with "if (!this.updateLightTexture) return;", and vanilla tick() sets that flag every tick
	 * (20 times a second). In fullbright this read reports false so vanilla returns at once; the texture is cleared to
	 * white only the first time (only the vanilla pass below, skipped while fullbright is on, otherwise writes it), so
	 * later ticks do nothing. Turning fullbright off resets the flag and lets the vanilla pass redraw it. No allocation.
	 */
	@ModifyExpressionValue(method = "updateLightTexture",
			at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/LightTexture;updateLightTexture:Z", opcode = Opcodes.GETFIELD, ordinal = 0),
			require = 0)
	private boolean newgen$fullbright(boolean due) {
		LightingMod mod = LightingMod.I;
		mod.syncShading(Minecraft.getInstance());
		if (!mod.fullbright()) {
			newgen$cleared = false;
			return due;
		}
		if (due) {
			updateLightTexture = false;
			if (!newgen$cleared) {
				newgen$cleared = true;
				RenderSystem.getDevice().createCommandEncoder().clearColorTexture(texture, 0xFFFFFFFF);
			}
		}
		return false;
	}

	// The slice starts at the brightness ("gamma") option, so this is the float read from that option and no other.
	@ModifyExpressionValue(method = "updateLightTexture",
			slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;gamma()Lnet/minecraft/client/OptionInstance;")),
			at = @At(value = "INVOKE", target = "Ljava/lang/Double;floatValue()F", ordinal = 0, remap = false))
	private float newgen$brightness(float original) {
		return LightingMod.I.gamma() ? (float) LightingMod.I.brightness.get() : original;
	}
}
