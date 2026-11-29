package net.newgen.client.mixin.visual2;

import net.minecraft.client.renderer.entity.state.CamelRenderState;
import net.minecraft.client.renderer.entity.state.EquineRenderState;
import net.newgen.client.mods.visual.MountHeadState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Clean View, headless horse: a flag on the render state of each horse, donkey, mule, skeleton/zombie horse and camel. */
@Mixin({EquineRenderState.class, CamelRenderState.class})
public class MountRenderStateMixin implements MountHeadState {
	@Unique private boolean newgen$headless;

	@Override
	public boolean newgen$headless() {
		return newgen$headless;
	}

	@Override
	public void newgen$setHeadless(boolean headless) {
		newgen$headless = headless;
	}
}
