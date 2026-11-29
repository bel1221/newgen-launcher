package net.newgen.client.mixin.visual;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.player.Player;
import net.newgen.client.mods.hud.PingMod;
import net.newgen.client.mods.visual.AttachedTags;
import net.newgen.client.mods.visual.NametagMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Nametag and Ping on nametags for server-drawn name tags: a text display that rides a player or floats just above their
 * head (AttachedTags) gets the Nametag height, scale, background, text colour, shadow and F1 hiding, and the ping beside
 * its bottom line. Every hook is cosmetic, so require = 0: a miss leaves vanilla text displays as they are. Rounded
 * corners are not applied here (vanilla draws this background as one custom quad).
 */
@Mixin(DisplayRenderer.TextDisplayRenderer.class)
public class TextDisplayRendererMixin {
	// Render thread only: set at the start of submitInner, cleared at its end.
	@Unique private static boolean newgen$styled;

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Display$TextDisplay;Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;F)V",
			at = @At("TAIL"), require = 0)
	private void newgen$owner(Display.TextDisplay display, TextDisplayEntityRenderState state, float partialTick, CallbackInfo ci) {
		AttachedTags.State s = (AttachedTags.State) (Object) state;
		NametagMod n = NametagMod.I;
		if (n.enabled && n.serverTags.value || PingMod.onNametags()) {
			Player owner = AttachedTags.owner(display);
			s.newgen$set(owner, owner != null && AttachedTags.base);
		} else {
			s.newgen$set(null, false);
		}
	}

	@Inject(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			at = @At("HEAD"), cancellable = true, require = 0)
	private void newgen$begin(TextDisplayEntityRenderState state, PoseStack pose, SubmitNodeCollector out, int light, float partialTick, CallbackInfo ci) {
		NametagMod n = NametagMod.I;
		newgen$styled = n.styles(((AttachedTags.State) (Object) state).newgen$owner());
		if (!newgen$styled) return;
		if (n.hidden()) {
			newgen$styled = false;
			ci.cancel();
			return;
		}
		// DisplayRenderer.submit pushes and pops the pose around submitInner.
		float h = (float) n.height.get(), sc = (float) n.scale.get();
		if (h != 0) pose.translate(0, h, 0);
		if (sc != 1) pose.scale(sc, sc, sc);
	}

	// Slot 13 is the background colour (the default-background and explicit-colour paths both store it there). The value
	// written back is what the first load, the background quad and the draw order all read.
	@ModifyVariable(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			at = @At(value = "LOAD", ordinal = 0), index = 13, require = 0)
	private int newgen$background(int color) {
		if (!newgen$styled || color >>> 24 == 0) return color;
		NametagMod n = NametagMod.I;
		if (n.customBackground.value) return n.backgroundColor.current();
		int a = (int) (n.background.get() * 255);
		return a <= 0 ? 0 : Math.min(a, 255) << 24 | color & 0xFFFFFF;
	}

	@ModifyArg(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitText(Lcom/mojang/blaze3d/vertex/PoseStack;FFLnet/minecraft/util/FormattedCharSequence;ZLnet/minecraft/client/gui/Font$DisplayMode;IIII)V"),
			index = 4, require = 0)
	private boolean newgen$shadow(boolean shadow) {
		return shadow || newgen$styled && NametagMod.I.shadow.value.equals("Shadow");
	}

	@ModifyArg(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitText(Lcom/mojang/blaze3d/vertex/PoseStack;FFLnet/minecraft/util/FormattedCharSequence;ZLnet/minecraft/client/gui/Font$DisplayMode;IIII)V"),
			index = 7, require = 0)
	private int newgen$textColor(int color) {
		return newgen$styled ? NametagMod.I.text(color) : color;
	}

	/** Ping beside the bottom line, in the text's own frame (lines at y = 0, 10, ...; the widest line spans x = 0..width). */
	@Inject(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			at = @At("TAIL"), require = 0)
	private void newgen$ping(TextDisplayEntityRenderState state, PoseStack pose, SubmitNodeCollector out, int light, float partialTick, CallbackInfo ci) {
		boolean styled = newgen$styled;
		newgen$styled = false;
		AttachedTags.State s = (AttachedTags.State) (Object) state;
		Player owner = s.newgen$owner();
		if (owner == null || !s.newgen$base()) return;
		PingMod.Tag tag = PingMod.tag(owner);
		Display.TextDisplay.CachedInfo info = state.cachedInfo;
		if (tag == null || info == null || state.textRenderState == null || info.lines().isEmpty()) return;
		int lines = info.lines().size();
		int width = info.width();
		int last = info.lines().get(lines - 1).width();
		// Centre alignment (what name tag plugins use): the bottom line spans (width -/+ last) / 2.
		float x = PingMod.before() ? (width - last) / 2f - 3 - tag.width : (width + last) / 2f + 3;
		float y = (lines - 1) * 10;
		byte flags = state.textRenderState.flags();
		int color = (byte) state.textRenderState.textOpacity().get(partialTick) << 24 | 0xFFFFFF;
		boolean shadow = (flags & 1) != 0 || styled && NametagMod.I.shadow.value.equals("Shadow");
		out.order(1).submitText(pose, x, y, tag.text, shadow,
				(flags & 2) != 0 ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.POLYGON_OFFSET, light, color, 0, 0);
	}
}
