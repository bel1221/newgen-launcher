package net.newgen.client.mixin.visual2;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import net.newgen.client.mods.visual.NoBobbingMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** No Bobbing (camera and hand apart). Clean View's nausea / portal wobble is in GameRendererMixin. */
@Mixin(GameRenderer.class)
public class GameRendererViewMixin {
	@WrapWithCondition(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"))
	private boolean newgen$cameraBob(GameRenderer self, PoseStack pose, float partialTick) {
		return !(NoBobbingMod.I.enabled && NoBobbingMod.I.camera.value);
	}

	@WrapWithCondition(method = "renderItemInHand", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"))
	private boolean newgen$handBob(GameRenderer self, PoseStack pose, float partialTick) {
		return !(NoBobbingMod.I.enabled && NoBobbingMod.I.hand.value);
	}
}
