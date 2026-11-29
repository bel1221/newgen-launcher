package net.newgen.client.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.newgen.client.core.Setting;
import org.junit.jupiter.api.Test;

/** Pressing a slider's knob (without moving) leaves its value as it was. */
class SliderGrabTest {
	@Test
	void pressOnTheKnobKeepsTheValue() {
		Setting.Num n = new Setting.Num("return_speed", "Return speed", 0.15, 0.01, 1.0, 0.01);
		// A 60-unit track: the knob runs from 4 inside one end to 4 inside the other (x0 = track + 4, w = 60 - 8).
		int track = 100, tw = 60;
		double x0 = track + 4, w = tw - 8;
		// The knob is drawn at a whole unit; press exactly there, and one unit either side (still on the knob).
		int knob = track + 4 + (int) Math.round(n.fraction() * (tw - 8));
		for (int mx = knob - 1; mx <= knob + 1; mx++) {
			double grab = SliderMath.grab(mx, x0, w, n.fraction());
			n.setFraction(SliderMath.fraction(mx - grab, x0, w)); // what a drag at the press point would set
			assertEquals(0.15, n.get(), 1e-12);
		}
	}

	@Test
	void fractionClampsToTheTrack() {
		assertEquals(0, SliderMath.fraction(-50, 0, 52));
		assertEquals(1, SliderMath.fraction(500, 0, 52));
		assertEquals(0.5, SliderMath.fraction(26, 0, 52));
		assertEquals(0, SliderMath.fraction(10, 0, 0));
	}
}
