package net.newgen.client.core;

import static net.newgen.client.core.MergedTest.bool;
import static net.newgen.client.core.MergedTest.get;
import static net.newgen.client.core.MergedTest.roundTrip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.Supplier;

import net.newgen.client.mods.visual.CleanViewMod;
import net.newgen.client.mods.visual.GlintColorizerMod;
import org.junit.jupiter.api.Test;

/** The merges that changed mixins (groups 3 and 4): old configs load with the same behaviour. */
class MergedMixinGroupsTest {
	/** A fresh instance of a mod whose constructor is private (the singletons). */
	static <T> Supplier<T> fresh(Class<T> type) {
		return () -> {
			try {
				var c = type.getDeclaredConstructor();
				c.setAccessible(true);
				return c.newInstance();
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		};
	}

	static double num(Mod m, String id) {
		return ((Setting.Num) get(m, id)).get();
	}

	// ---- 3. Glint Colorizer <- Shiny Pots ----

	@Test
	void shinyPotsOnColorizerOff() {
		GlintColorizerMod g = roundTrip("{\"glint_colorizer\":{\"enabled\":false,\"settings\":{\"color\":\"#FF00FF00\"}},"
				+ "\"shiny_pots\":{\"enabled\":true,\"settings\":{\"custom_glint\":false,\"glint_color\":\"#FF112233\"}}}", fresh(GlintColorizerMod.class));
		assertTrue(g.enabled);
		assertTrue(g.potions.value);
		assertFalse(bool(g, "recolour"), "the glint was not recoloured before");
		assertEquals(0xFF00FF00, ((Setting.Color) get(g, "color")).value);
	}

	@Test
	void shinyPotsCustomColourColorizerOff() {
		GlintColorizerMod g = roundTrip("{\"glint_colorizer\":{\"enabled\":false},"
				+ "\"shiny_pots\":{\"enabled\":true,\"settings\":{\"custom_glint\":true,\"glint_color\":\"#FF112233\"}}}", fresh(GlintColorizerMod.class));
		assertTrue(g.enabled);
		assertTrue(g.potions.value);
		assertTrue(bool(g, "recolour"));
		assertEquals(0xFF112233, ((Setting.Color) get(g, "color")).value, "Shiny Pots' glint colour carries over");
	}

	@Test
	void colorizerOnShinyPotsOff() {
		GlintColorizerMod g = roundTrip("{\"glint_colorizer\":{\"enabled\":true,\"settings\":{\"color\":\"#FF00FF00\",\"strength\":150}},"
				+ "\"shiny_pots\":{\"enabled\":false,\"settings\":{\"custom_glint\":true,\"glint_color\":\"#FF112233\"}}}", fresh(GlintColorizerMod.class));
		assertTrue(g.enabled);
		assertFalse(g.potions.value);
		assertTrue(bool(g, "recolour"));
		assertEquals(0xFF00FF00, ((Setting.Color) get(g, "color")).value);
		assertEquals(150, num(g, "strength"), 1e-9);
	}

	@Test
	void glintBothOn() {
		GlintColorizerMod g = roundTrip("{\"glint_colorizer\":{\"enabled\":true,\"settings\":{\"color\":\"#FF00FF00\"}},"
				+ "\"shiny_pots\":{\"enabled\":true,\"settings\":{\"custom_glint\":true,\"glint_color\":\"#FF112233\"}}}", fresh(GlintColorizerMod.class));
		assertTrue(g.enabled);
		assertTrue(g.potions.value);
		assertTrue(bool(g, "recolour"));
		assertEquals(0xFF00FF00, ((Setting.Color) get(g, "color")).value, "Glint Colorizer's own colour wins");
	}

	@Test
	void glintBothOff() {
		GlintColorizerMod g = roundTrip("{\"glint_colorizer\":{\"enabled\":false},\"shiny_pots\":{\"enabled\":false}}", fresh(GlintColorizerMod.class));
		assertFalse(g.enabled);
		assertFalse(g.potions.value);
		assertTrue(bool(g, "recolour"), "turning Glint Colorizer on later recolours as it always did");
	}

	// ---- 4. Clean View <- Overlays ----

	static final String OVERLAY_ON = "\"overlay\":{\"enabled\":true,\"settings\":{\"hide_fire\":true,\"lower_fire\":0.5,\"hide_pumpkin\":false,"
			+ "\"hide_powder_snow\":true,\"hide_water\":true,\"pumpkin_opacity\":40,\"distortion\":35}}";

	@Test
	void overlayOnCleanViewOff() {
		CleanViewMod v = roundTrip("{\"clean_view\":{\"enabled\":false,\"settings\":{\"own_particles\":true,\"lightning\":true,\"nausea\":true}}," + OVERLAY_ON + "}", fresh(CleanViewMod.class));
		assertTrue(v.enabled);
		assertTrue(v.overlaysOn());
		assertTrue(v.hideFire.value);
		assertEquals(0.5, v.lowerFire.get(), 1e-9);
		assertFalse(v.hidePumpkin.value);
		assertTrue(v.hidePowderSnow.value);
		assertTrue(v.hideWater.value);
		assertEquals(40, v.pumpkinOpacity.get(), 1e-9);
		assertEquals(35, v.distortion.get(), 1e-9, "Overlays' wobble value, Clean View's nausea was not active");
		assertFalse(v.ownParticles.value, "Clean View was off: its hides stay off");
		assertFalse(v.lightning.value);
		assertFalse(v.witherAura.value);
	}

	@Test
	void cleanViewOnOverlayOff() {
		CleanViewMod v = roundTrip("{\"clean_view\":{\"enabled\":true,\"settings\":{\"own_particles\":false,\"lightning\":true,\"nausea\":true}},"
				+ "\"overlay\":{\"enabled\":false,\"settings\":{\"distortion\":35,\"hide_pumpkin\":true}}}", fresh(CleanViewMod.class));
		assertTrue(v.enabled);
		assertFalse(v.overlaysOn());
		assertEquals(0, v.distortion.get(), 1e-9, "No nausea -> no wobble");
		assertFalse(v.ownParticles.value);
		assertTrue(v.lightning.value);
	}

	@Test
	void cleanViewOnWithoutNauseaOverlayOff() {
		CleanViewMod v = roundTrip("{\"clean_view\":{\"enabled\":true,\"settings\":{\"nausea\":false}},"
				+ "\"overlay\":{\"enabled\":false,\"settings\":{\"distortion\":35}}}", fresh(CleanViewMod.class));
		assertEquals(100, v.distortion.get(), 1e-9, "the wobble was untouched");
		assertFalse(v.overlaysOn());
	}

	@Test
	void cleanViewBothOn() {
		CleanViewMod v = roundTrip("{\"clean_view\":{\"enabled\":true,\"settings\":{\"nausea\":true,\"lightning\":true}}," + OVERLAY_ON + "}", fresh(CleanViewMod.class));
		assertTrue(v.overlaysOn());
		assertEquals(0, v.distortion.get(), 1e-9, "Clean View's no-nausea zeroed the wobble whatever Overlays scaled it to");
		assertTrue(v.lightning.value);
		assertTrue(v.hideWater.value);
	}

	@Test
	void cleanViewBothOnNauseaOff() {
		CleanViewMod v = roundTrip("{\"clean_view\":{\"enabled\":true,\"settings\":{\"nausea\":false}}," + OVERLAY_ON + "}", fresh(CleanViewMod.class));
		assertEquals(35, v.distortion.get(), 1e-9);
	}

	@Test
	void cleanViewBothOff() {
		CleanViewMod v = roundTrip("{\"clean_view\":{\"enabled\":false},\"overlay\":{\"enabled\":false}}", fresh(CleanViewMod.class));
		assertFalse(v.enabled);
		assertFalse(v.overlays.value);
		assertEquals(0, v.distortion.get(), 1e-9, "turning Clean View on later stops the wobble, as \"No nausea\" (on by default) did");
		v = roundTrip("{\"clean_view\":{\"enabled\":false,\"settings\":{\"nausea\":false}},\"overlay\":{\"enabled\":false}}", fresh(CleanViewMod.class));
		assertEquals(100, v.distortion.get(), 1e-9);
	}
}
