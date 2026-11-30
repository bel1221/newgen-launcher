package net.newgen.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.Identifier;
import net.newgen.client.core.HudMod;
import net.newgen.client.core.Mods;
import net.newgen.client.gui.HubScreen;
import net.newgen.client.gui.NewgenTitleScreen;
import net.newgen.client.mods.CoordinatesMod;
import net.newgen.client.mods.CpsMod;
import net.newgen.client.mods.FpsMod;
import org.lwjgl.glfw.GLFW;

/** Entry point: registers the mods, the menu key and the HUD drawing. */
public class NewgenClient implements ClientModInitializer {
	public static final String ID = "newgen_client";

	/** Opens the Newgen Mods menu. Rebindable in Options > Controls > Key Binds. */
	public static final KeyMapping OPEN_MODS = new KeyMapping(
			"key.newgen_client.open_mods", GLFW.GLFW_KEY_RIGHT_SHIFT,
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main")));

	@Override
	public void onInitializeClient() {
		// Release check (-Dnewgen.mixinAudit=true): force-load every mixin target so a broken injector fails
		// here, in a test launch, instead of mid-game on a player's PC. Then quit.
		if (Boolean.getBoolean("newgen.mixinAudit")) {
			org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit();
			System.out.println("[newgen] MIXIN AUDIT DONE");
			Runtime.getRuntime().halt(0);
		}
		// To add a mod: write a class in the "mods" package and register it here.
		Mods.register(new CpsMod());
		Mods.register(new FpsMod());
		Mods.register(new CoordinatesMod());
		net.newgen.client.mods.ThemeMod theme = new net.newgen.client.mods.ThemeMod();
		Mods.register("Visual", theme);
		// Legacy animations: a curated page over Animatium (a separate bundled mod), only when it is installed.
		net.newgen.client.mods.visual.AnimatiumMod animatium = net.newgen.client.mods.visual.AnimatiumMod.available()
				? new net.newgen.client.mods.visual.AnimatiumMod() : null;
		if (animatium != null) Mods.register("Visual", animatium);
		net.newgen.client.mods.hud.HudMods.register();
		net.newgen.client.mods.visual.VisualMods.register();
		net.newgen.client.mods.controls.ControlsMods.register();
		net.newgen.client.mods.utility.UtilityMods.register();
		Mods.load();
		net.newgen.client.core.Profiles.load();
		// First launch: the bundled default's game keys, once every mod's keys exist and options.txt was read.
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(
				mc -> net.newgen.client.core.Profiles.applyFirstRunKeys());
		// Cached menu labels are dropped after every resource reload.
		net.fabricmc.fabric.api.resource.v1.ResourceLoader.get(net.minecraft.server.packs.PackType.CLIENT_RESOURCES).registerReloader(
				Identifier.fromNamespaceAndPath(ID, "menu_labels"),
				(net.minecraft.server.packs.resources.ResourceManagerReloadListener) resources -> net.newgen.client.gui.ModsScreen.clearLabels());

		KeyBindingHelper.registerKeyBinding(OPEN_MODS);
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			HudMod.ticks++;
			theme.tick();
			Mods.tickToggleKeys(mc);
			if (animatium != null) animatium.tick();
			while (OPEN_MODS.consumeClick()) {
				if (mc.screen == null) mc.setScreen(new HubScreen());
			}
		});

		// NewGen's title screen replaces the vanilla one whenever that is shown, also when another screen goes "back" to it.
		ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
			if (screen instanceof TitleScreen) mc.setScreen(new NewgenTitleScreen());
			net.newgen.client.gui.LoadingCard.attach(mc, screen, width, height);
			net.newgen.client.gui.ErrorCard.attach(mc, screen, width, height);
			net.newgen.client.gui.PauseRestyle.attach(mc, screen, width, height);
			// The palette and accent animation update every frame on our screens (the tick alone would step at 20 a second).
			if (screen.getClass().getName().startsWith("net.newgen.")) ScreenEvents.beforeRender(screen).register((s, g, mx, my, d) -> theme.frame());
		});

		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "hud"), (graphics, delta) -> {
			Minecraft mc = Minecraft.getInstance();
			// The Right Shift screen draws the elements itself, on top of its blur.
			if (mc.options.hideGui || mc.screen instanceof HubScreen) return;
			for (HudMod hud : Mods.huds()) hud.render(graphics, mc);
		});
	}
}
