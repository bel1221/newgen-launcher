package net.newgen.client.mods.utility;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.newgen.client.core.Mod;
import net.newgen.client.core.Setting;
import org.lwjgl.glfw.GLFW;

// Wave 3 utility 1
/** Inventory screens: own GUI scale, click outside to close, background dim. Hooks: InventoryScaleMixin,
 * ContainerDimMixin, AbstractContainerScreenMixin. Also (once the Keep Cursor mod, see core.Merged) keeps the mouse
 * where it was when one inventory screen closes and the next opens soon after. */
public class InventoryTweaksMod extends Mod {
	public static InventoryTweaksMod INSTANCE;

	private final Setting.Choice scale = choice("gui_scale", "Inventory GUI scale", "Unchanged", "Unchanged", "Auto", "1", "2", "3", "4", "5", "6");
	final Setting.Bool clickOutside = bool("click_outside", "Click outside to close", false);
	private final Setting.Num dim = num("dim", "Background opacity (%)", 75, 0, 100, 5);
	// The former Keep Cursor mod: its switch and its options, ids as they were.
	private final Setting.Bool keepCursor = bool("keep_cursor", "Keep cursor between screens", false);
	private final Setting.Num timeout = num("timeout", "Keep cursor for (seconds)", 2.0, 0.5, 10.0, 0.5);
	private final Setting.Bool chestsOnly = bool("chests_only", "Containers only (not own inventory)", false);

	private double savedX, savedY;
	private long savedAt;

	/** True while the window runs at the inventory scale. */
	private boolean scaled;

	public InventoryTweaksMod() {
		super("inventory_tweaks", "Inventory Tweaks", "GUI scale, click-outside closing and background for inventories");
		INSTANCE = this;
		section("keep_cursor", keepCursor, timeout, chestsOnly);
		ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
			if (!(screen instanceof AbstractContainerScreen<?>)) return;
			if (chestsOnly.value && (screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen)) return;
			ScreenEvents.remove(screen).register(s -> {
				savedX = mc.mouseHandler.xpos();
				savedY = mc.mouseHandler.ypos();
				savedAt = System.currentTimeMillis();
			});
			// savedAt is cleared after use, so a window resize (which also re-inits the screen) does nothing.
			if (enabled && keepCursor.value && savedAt != 0 && System.currentTimeMillis() - savedAt <= timeout.get() * 1000) {
				GLFW.glfwSetCursorPos(mc.getWindow().handle(), savedX, savedY);
			}
			savedAt = 0;
		});
	}

	private static boolean wantsScale(Screen screen) {
		InventoryTweaksMod m = INSTANCE;
		return m != null && m.enabled && !m.scale.value.equals("Unchanged") && screen instanceof AbstractContainerScreen<?>;
	}

	/** The GUI scale resizeDisplay should use, given the one vanilla picked. */
	public static int guiScale(Minecraft mc, int vanilla) {
		if (!wantsScale(mc.screen)) return vanilla;
		int asked = INSTANCE.scale.value.equals("Auto") ? 0 : Integer.parseInt(INSTANCE.scale.value);
		return mc.getWindow().calculateScale(asked, mc.isEnforceUnicode());
	}

	/** After a screen opens or closes: switch the window to or from the inventory scale. */
	public static void afterSetScreen(Minecraft mc) {
		InventoryTweaksMod m = INSTANCE;
		if (m == null) return;
		boolean want = wantsScale(mc.screen);
		if (want == m.scaled) return; // one container to the next keeps the scale it already has
		m.scaled = want;
		mc.resizeDisplay();
	}

	public static boolean clickOutside() {
		return INSTANCE != null && INSTANCE.enabled && INSTANCE.clickOutside.value;
	}

	/** Background dim colours (top, bottom) for container screens, or null for vanilla. */
	public static int[] dim() {
		InventoryTweaksMod m = INSTANCE;
		if (m == null || !m.enabled || m.dim.get() == 75) return null;
		double f = m.dim.get() / 75.0; // 75 % is vanilla's look
		int top = (int) Math.min(255, Math.round(0xC0 * f)), bottom = (int) Math.min(255, Math.round(0xD0 * f));
		return new int[] {top << 24 | 0x101010, bottom << 24 | 0x101010};
	}
}
