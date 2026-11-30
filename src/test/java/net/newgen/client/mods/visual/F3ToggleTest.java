package net.newgen.client.mods.visual;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * F3+B / F3+G show-hide state. The same press path runs in singleplayer, on normal servers and on servers that reduce
 * debug info (the mixin takes the press over from vanilla in all three), so one press must flip exactly once.
 */
class F3ToggleTest {
	@Test
	void defaultShownUntilPressed() {
		F3Toggle t = new F3Toggle();
		assertTrue(t.visible(false), "option off: shown at launch");
		assertFalse(t.press(false), "first F3+B hides");
		assertFalse(t.visible(false));
		assertTrue(t.press(false), "second F3+B shows again");
	}

	@Test
	void hiddenUntilPressedOption() {
		F3Toggle t = new F3Toggle();
		assertFalse(t.visible(true), "option on: hidden at launch");
		assertTrue(t.press(true), "first F3+B shows");
		assertFalse(t.press(true), "second F3+B hides");
	}

	@Test
	void onePressFlipsOnce() {
		F3Toggle t = new F3Toggle();
		boolean before = t.visible(false);
		boolean after = t.press(false);
		assertEquals(!before, after, "one press = one visible change (no double toggle back to the start)");
	}

	@Test
	void changingTheOptionMidSessionInvertsWithoutAPress() {
		F3Toggle t = new F3Toggle();
		t.press(false); // hidden
		assertTrue(t.visible(true), "the same press count reads as shown under the other option");
	}

	@Test
	void freshStateNeverStartsHiddenByDefault() {
		// Nothing persisted: every launch starts from a new toggle, whatever vanilla's saved F3+B state is.
		assertTrue(new F3Toggle().visible(false));
	}
}
