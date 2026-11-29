package net.newgen.client.gui;

/** Slider maths shared by the menu's sliders, kept apart from the screen so it can be tested. */
final class SliderMath {
	private SliderMath() {
	}

	/** The place on a track (0..1) of a mouse x, for a track whose knob runs from x0 over w units. */
	static double fraction(double mouseX, double x0, double w) {
		return w <= 0 ? 0 : Math.max(0, Math.min(1, (mouseX - x0) / w));
	}

	/**
	 * How far from the knob's exact (unrounded) centre a press at mouseX is. Dragging with this offset gives back
	 * the knob's current fraction at the press point, so grabbing the knob never changes the value.
	 */
	static double grab(double mouseX, double x0, double w, double fraction) {
		return mouseX - (x0 + fraction * w);
	}
}
