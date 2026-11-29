package net.newgen.client.mixin.utility;

import java.io.File;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.ClickEvent;
import net.newgen.client.mods.utility.ScreenshotMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Screenshot: the "[Copy image]" chat button is a custom click event with our own id. Vanilla would send any custom
 * click to the server; ours is handled here on the client (the picture goes to the clipboard) and never sent.
 */
@Mixin(Screen.class)
public abstract class ScreenClickMixin {
	@Inject(method = "defaultHandleGameClickEvent", at = @At("HEAD"), cancellable = true)
	private static void newgen$copyImage(ClickEvent event, Minecraft mc, Screen screen, CallbackInfo ci) {
		if (event instanceof ClickEvent.Custom custom && custom.id().equals(ScreenshotMod.COPY_IMAGE)) {
			// Only files in screenshots/: a server could send a chat line with this click and any path in it.
			custom.payload().flatMap(tag -> tag.asString()).map(File::new).filter(ScreenshotMod::inScreenshots)
					.ifPresent(file -> ScreenshotMod.copyImage(file, true));
			ci.cancel();
		}
	}
}
