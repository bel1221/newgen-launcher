package net.newgen.client.mods.visual;

import net.newgen.client.core.Mod;
import net.newgen.client.core.Setting;

/**
 * Clean View: hides your own effect particles, lightning bolts and the wither's armour glow, scales the nausea /
 * portal wobble, and (once the Overlays mod, see core.Merged) lowers or hides the fire, pumpkin, powder snow and
 * water screen overlays. Hooks: GameRendererMixin (wobble), GuiMixin and ScreenEffectRendererMixin (overlays).
 */
public class CleanViewMod extends Mod {
	public static final CleanViewMod I = new CleanViewMod();
	public final Setting.Bool ownParticles = bool("own_particles", "Hide your own effect particles", true);
	public final Setting.Bool lightning = bool("lightning", "Hide lightning bolts", false);
	public final Setting.Bool witherAura = bool("wither_aura", "Hide the wither armour glow", false);
	/** Replaces Clean View's old "No nausea" switch (0 %) and the Overlays mod's distortion slider. */
	public final Setting.Num distortion = num("distortion", "Nausea and portal wobble %", 0, 0, 100, 5);
	/** The head and neck of the horse, donkey, mule or camel you ride, hidden in first person (EntityRenderDispatcherMixin marks it). */
	public final Setting.Bool headlessMount = bool("headless_mount", "Headless horse", false);
	// The former Overlays mod: its switch and its options, ids as they were.
	public final Setting.Bool overlays = bool("overlays", "Screen overlays", false);
	public final Setting.Bool hideFire = bool("hide_fire", "Hide fire overlay", false);
	public final Setting.Num lowerFire = num("lower_fire", "Lower fire overlay by", 0.3, 0, 0.6, 0.1);
	public final Setting.Bool hidePumpkin = bool("hide_pumpkin", "Hide pumpkin overlay", true);
	public final Setting.Bool hidePowderSnow = bool("hide_powder_snow", "Hide powder snow frost", false);
	public final Setting.Bool hideWater = bool("hide_water", "Hide water overlay", false);
	public final Setting.Num pumpkinOpacity = num("pumpkin_opacity", "Pumpkin overlay opacity %", 100, 0, 100, 5);

	private CleanViewMod() {
		super("clean_view", "Clean View", "Hides visual noise: your own effect particles, lightning, wither glow, nausea, screen overlays");
		section("overlays", overlays, hideFire, lowerFire, hidePumpkin, hidePowderSnow, hideWater, pumpkinOpacity);
	}

	/** Headless horse applies. */
	public boolean headless() {
		return enabled && headlessMount.value;
	}

	/** The screen overlay options apply. */
	public boolean overlaysOn() {
		return enabled && overlays.value;
	}
}
