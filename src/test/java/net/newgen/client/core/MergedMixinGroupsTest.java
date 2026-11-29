package net.newgen.client.core;

import static net.newgen.client.core.MergedTest.bool;
import static net.newgen.client.core.MergedTest.get;
import static net.newgen.client.core.MergedTest.roundTrip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.Supplier;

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
	}
}
