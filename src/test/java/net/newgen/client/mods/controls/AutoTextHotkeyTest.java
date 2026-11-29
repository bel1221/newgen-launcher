package net.newgen.client.mods.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AutoTextHotkeyTest {
	/** Runs the hotkey edge logic over a sequence of ticks and counts the sends. */
	private static int sends(boolean[] down, boolean[] screen) {
		boolean was = false;
		int n = 0;
		for (int t = 0; t < down.length; t++) {
			if (AutoTextHotkeyMod.fires(down[t], was, screen[t])) n++;
			was = AutoTextHotkeyMod.armed(down[t], screen[t]);
		}
		return n;
	}

	@Test
	void pressInGameSendsOnce() {
		assertEquals(1, sends(new boolean[] {false, true, true, true, false}, new boolean[5]));
	}

	@Test
	void keyStillHeldWhenAScreenClosesDoesNotSend() {
		// Enter sent a chat line (screen open), the chat closed while Enter was still down.
		assertEquals(0, sends(new boolean[] {true, true, true, false}, new boolean[] {true, false, false, false}));
	}

	@Test
	void releaseThenPressAfterTheScreenClosesSends() {
		assertEquals(1, sends(new boolean[] {true, true, false, true}, new boolean[] {true, false, false, false}));
	}

	@Test
	void neverSendsWhileAScreenIsOpen() {
		assertEquals(0, sends(new boolean[] {false, true, false, true}, new boolean[] {true, true, true, true}));
	}
}
