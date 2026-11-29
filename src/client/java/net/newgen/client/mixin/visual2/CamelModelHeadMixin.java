package net.newgen.client.mixin.visual2;

import net.minecraft.client.model.animal.camel.CamelModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.CamelRenderState;
import net.newgen.client.mods.visual.MountHeadState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clean View, headless horse: the head and long neck of the camel you ride (and its saddle layer's) are not drawn. */
@Mixin(CamelModel.class)
public class CamelModelHeadMixin {
	@Shadow @Final protected ModelPart head;

	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/CamelRenderState;)V", at = @At("TAIL"), require = 0)
	private void newgen$headless(CamelRenderState state, CallbackInfo ci) {
		head.visible = !(state instanceof MountHeadState s && s.newgen$headless());
	}
}
