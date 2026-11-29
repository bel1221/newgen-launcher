package net.newgen.client.mixin.visual;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.screens.Screen;
import net.newgen.client.mods.visual.MenuBlurMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Menu Blur: vanilla only blurs a menu when its blur option is 1 or more; this reads our strength instead. */
@Mixin(Screen.class)
public class ScreenBlurMixin {
	@ModifyExpressionValue(method = "renderBlurredBackground", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;getMenuBackgroundBlurriness()I"))
	private int newgen$menuBlurGate(int original) {
		return MenuBlurMod.I.radius(original);
	}
}
