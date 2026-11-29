package net.newgen.client.mixin.visual2;

import net.minecraft.client.model.animal.equine.AbstractEquineModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.EquineRenderState;
import net.newgen.client.mods.visual.MountHeadState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clean View, headless horse: the head, neck, mane and bridle ("head_parts") of the horse you ride are not drawn.
 * Covers horses, donkeys, mules, skeleton and zombie horses and their saddle/armour layers (all AbstractEquineModel).
 * Set on every pose, both ways, because one model instance draws every horse of that kind.
 */
@Mixin(AbstractEquineModel.class)
public class EquineModelHeadMixin {
	@Shadow @Final protected ModelPart headParts;

	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/EquineRenderState;)V", at = @At("TAIL"), require = 0)
	private void newgen$headless(EquineRenderState state, CallbackInfo ci) {
		headParts.visible = !(state instanceof MountHeadState s && s.newgen$headless());
	}
}
