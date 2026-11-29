package net.newgen.client.mods.visual;

import net.minecraft.client.gui.GuiGraphics;
import net.newgen.client.mixin.visual.GuiRenderStateAccessor;
import net.newgen.client.core.Mod;
import net.newgen.client.core.Setting;

/**
 * Menu Blur. Vanilla 1.21.11 reads its "Menu Background Blur" option in two places: GameRenderer.render puts it in the
 * global uniform the blur shader uses as its radius, and Screen.renderBlurredBackground only blurs at all when it is 1
 * or more. Both reads go through radius() (GameRendererMixin, ScreenBlurMixin); before, only the first did, so with the
 * vanilla option at 0 this mod did nothing. Optionally also blurs behind inventories, chests, signs and books, which
 * vanilla never blurs (ContainerDimMixin).
 */
public class MenuBlurMod extends Mod {
	public static final MenuBlurMod I = new MenuBlurMod();
	public final Setting.Num strength = num("strength", "Blur strength (0 = none)", 8, 0, 20, 1);
	public final Setting.Bool inGame = bool("in_game", "Blur behind inventories and chests", true);

	private MenuBlurMod() {
		super("menu_blur", "Menu Blur", "Strength of the blur behind menus");
	}

	/** The blur radius to use instead of vanilla's option value. */
	public int radius(int vanilla) {
		return enabled ? (int) strength.get() : vanilla;
	}

	/** Called where vanilla draws the dark layer of in-game screens (inventories, chests, signs, books). */
	public void blurInGameScreen(GuiGraphics g) {
		if (!enabled || !inGame.value || strength.get() < 1) return;
		// Vanilla allows one blur per frame and throws on a second (e.g. a popup over a screen that blurred itself).
		if (((GuiRenderStateAccessor) g.guiRenderState).newgen$firstStratumAfterBlur() != Integer.MAX_VALUE) return;
		g.blurBeforeThisStratum();
	}
}
