package net.newgen.client.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

/** Slider values: snapped to the step without float noise, shown with the step's decimals, set from a knob place. */
class SliderMathTest {
	@Test
	void snapLeavesNoFloatNoise() {
		Setting.Num scale = new Setting.Num("scale", "Scale", 1.0, 0.5, 3.0, 0.1);
		scale.set(1.1);
		assertEquals(1.1, scale.get()); // was 1.1000000000000001 (0.5 + 6 * 0.1)
		scale.set(scale.get() + 0.1);
		assertEquals(1.2, scale.get());
		assertEquals("1.2", scale.text());
	}

	@Test
	void finerStepsShowTheirDecimals() {
		Setting.Num speed = new Setting.Num("return_speed", "Return speed", 0.15, 0.01, 1.0, 0.01);
		assertEquals("0.15", speed.text()); // was "0.2": neighbouring values all looked the same
		Setting.Num theme = new Setting.Num("accent_speed", "Animation speed", 1, 0.25, 4, 0.25);
		theme.set(1.25);
		assertEquals("1.25", theme.text());
		Setting.Num whole = new Setting.Num("w", "W", 0, 0, 300, 1);
		whole.set(149.6);
		assertEquals("150", whole.text());
	}

	@Test
	void fractionMapsToTheRangeAndClamps() {
		Setting.Num n = new Setting.Num("n", "N", 0, 0, 300, 1);
		n.setFraction(0.5);
		assertEquals(150, n.get());
		n.setFraction(-2);
		assertEquals(0, n.get());
		n.setFraction(7);
		assertEquals(300, n.get());
		assertEquals(1.0, n.fraction());
		Setting.Num neg = new Setting.Num("h", "Height", 0, -1, 1, 0.05);
		neg.setFraction(0.75);
		assertEquals(0.5, neg.get());
		assertEquals("0.50", neg.text());
	}

	@Test
	void defaultsStayUnchangedAfterARoundTrip() {
		Setting.Num n = new Setting.Num("n", "N", 0.7, 0.5, 1.0, 0.05);
		n.def = n.toJson();
		n.set(0.9);
		n.set(0.7);
		assertFalse(n.changed());
	}

	@Test
	void rangeSnapsAndKeepsOrder() {
		Setting.Range r = new Setting.Range("r", "R", 0.3, 0.1, 0, 1, 0.1);
		assertEquals(0.1, r.lo);
		assertEquals(0.3, r.hi);
		assertEquals("0.3", r.text(r.hi));
	}

	@Test
	void decimalsOfSteps() {
		assertEquals(0, Setting.decimals(1));
		assertEquals(1, Setting.decimals(0.1));
		assertEquals(2, Setting.decimals(0.05));
		assertEquals(1, Setting.decimals(0.5));
		assertEquals(2, Setting.decimals(0.25));
	}
}
