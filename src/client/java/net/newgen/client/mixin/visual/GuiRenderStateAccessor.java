package net.newgen.client.mixin.visual;

import net.minecraft.client.gui.render.state.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Menu Blur: whether this frame already has its one blur (Integer.MAX_VALUE = not yet), so a second is never asked for. */
@Mixin(GuiRenderState.class)
public interface GuiRenderStateAccessor {
	@Accessor("firstStratumAfterBlur")
	int newgen$firstStratumAfterBlur();
}
