package net.newgen.client.mods.visual;

import net.minecraft.client.Minecraft;
import net.newgen.client.core.Mod;
import net.newgen.client.core.Setting;

/**
 * Lighting. Fullbright: the light map texture is filled white, so every block and entity is lit as at light level 15
 * whatever the block and sky light (like night vision, with no tint), and optionally the smooth-lighting shadows
 * (ambient occlusion) and the darker sides of blocks are removed too. Gamma boost: the old mode, the brightness slider
 * pushed past 100%. Hooks: LightTextureMixin (light map), MinecraftMixin (AO switch), ClientLevelMixin (face shade).
 */
public class LightingMod extends Mod {
	public static final LightingMod I = new LightingMod();
	public static final String FULLBRIGHT = "Fullbright", GAMMA = "Gamma boost";
	public final Setting.Choice mode = choice("mode", "Mode", FULLBRIGHT, FULLBRIGHT, GAMMA);
	public final Setting.Num brightness = num("brightness", "Brightness boost", 10, 1, 15, 1);
	public final Setting.Bool flat = bool("flat_shading", "Remove block shading", true);

	/** The flat-shading state the loaded chunks were last built with. */
	private boolean builtFlat;

	private LightingMod() {
		super("lighting", "Lighting", "Fullbright: everything fully lit, with no block shading");
		mode.radio = true;
	}

	public boolean fullbright() {
		return enabled && FULLBRIGHT.equals(mode.value);
	}

	public boolean gamma() {
		return enabled && GAMMA.equals(mode.value);
	}

	/** Smooth lighting (ambient occlusion) off and every block face as bright as the top. Read by chunk-build threads. */
	public boolean flatShading() {
		return enabled && flat.value && FULLBRIGHT.equals(mode.value);
	}

	/**
	 * Each frame (from the light map update): when flat shading flips with a world loaded, the chunks are rebuilt once
	 * so the change shows (Sodium rebuilds on allChanged too). No world: the next load builds them as they should be.
	 */
	public void syncShading(Minecraft mc) {
		boolean now = flatShading();
		if (now == builtFlat) return;
		builtFlat = now;
		if (mc.level != null && mc.levelRenderer != null) mc.levelRenderer.allChanged();
	}
}
