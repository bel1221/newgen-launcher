package net.newgen.client.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Lays the Mods menu out the way ModsScreen.init() sizes its panel, at GUI scales 1-4 on 1280 x 720 and
 * 1920 x 1080, in English and Vietnamese (the longest labels), and checks that nothing runs past the panel.
 * Text is measured with Inter SemiBold at the size the font files give the game (10, 11 for titles), with a margin
 * for the game's own glyph rounding.
 */
class MenuLayoutTest {
	private static final int[][] WINDOWS = {{1280, 720}, {1920, 1080}};
	/** English, Vietnamese: Mods, Options (the game's own word, "..." removed), Theme, Keybinds. */
	private static final String[][] TABS = {{"Mods", "Options", "Theme", "Keybinds"}, {"Mod", "Tuỳ chọn", "Giao diện", "Phím"}};
	private static final boolean[] HAS_ICON = {false, true, true, true};
	private static Font caps, title;
	private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

	@BeforeAll
	static void fonts() throws Exception {
		Font semibold = Font.createFont(Font.TRUETYPE_FONT, Path.of("src/main/resources/assets/newgen_client/font/inter-semibold.ttf").toFile());
		caps = semibold.deriveFont(10f);
		title = semibold.deriveFont(11f);
	}

	static int width(String s, Font f) {
		return (int) Math.ceil(f.getStringBounds(s, FRC).getWidth() * 1.03) + 1;
	}

	/** The panel at one window size and GUI scale, as ModsScreen.init() makes it. */
	record Panel(int width, int height, boolean tight, int pad, int px, int py, int pw, int ph) {
		static Panel at(int windowW, int windowH, int scale) {
			int w = (int) Math.ceil(windowW / (double) scale), h = (int) Math.ceil(windowH / (double) scale);
			boolean tight = h < 280 || w < 400;
			int pad = tight ? 8 : 12, pw = Math.max(240, Math.min(560, w - 40)), ph = Math.max(120, Math.min(340, h - 32 - 12));
			return new Panel(w, h, tight, pad, (w - pw) / 2, Math.max(36, (h - ph) / 2), pw, ph);
		}

		/** The game offers a GUI scale only while the window stays at least 320 x 240 units (GUI 4 on 1280 x 720 is not offered). */
		static boolean allowed(int windowW, int windowH, int scale) {
			return windowW / scale >= 320 && windowH / scale >= 240;
		}

		int right() {
			return px + pw - pad;
		}

		int profilesX() {
			return right() - 14 * 2 - 4 - 14 - 4;
		}

		/** Left of the options area: right of the 92 wide category column. */
		int contentX() {
			return px + pad + 92 + pad;
		}

		int barY() {
			return py + (tight ? 28 : 32) + pad;
		}

		int viewTop() {
			return barY() + 14 + (tight ? 18 : 24);
		}
	}

	/** English, Vietnamese: Reset to defaults, Edit in HUD editor. */
	private static final String[][] FOOT = {{"Reset to defaults", "Edit in HUD editor"}, {"Khôi phục mặc định", "Sửa trong trình chỉnh HUD"}};

	@Test
	void footerFitsOrMovesIntoTheTitleRow() {
		for (int[] win : WINDOWS) {
			for (int scale = 1; scale <= 4; scale++) {
				if (!Panel.allowed(win[0], win[1], scale)) continue;
				Panel p = Panel.at(win[0], win[1], scale);
				for (String[] labels : FOOT) {
					String at = win[0] + "x" + win[1] + " GUI " + scale + " " + labels[0];
					int resetW = MenuLayout.footW(width(labels[0], caps), false), editW = MenuLayout.footW(width(labels[1], caps), true);
					boolean compact = p.tight || !MenuLayout.footerFits(p.contentX(), p.right(), resetW, editW, 8);
					int bottom = p.py + p.ph - p.pad, viewBottom = compact ? bottom : bottom - 14 - 8;
					if (!compact) {
						// The labelled footer: both buttons inside the options area, above the panel's padding.
						assertTrue(p.contentX() + resetW + 8 + editW <= p.right(), at);
						assertTrue(bottom - 14 >= viewBottom + 8, at);
					} else {
						// Icons in the title row: back (14), gap, mod icon (14), at least 40 of name, then Reset, Edit, switch.
						int resetX = p.right() - 20 - 8 - 14 - 4 - 14;
						assertTrue(resetX - 8 >= p.contentX() + 14 + 6 + 18 + 40, at + ": no room for the name");
					}
					// The options area keeps room for a section title and at least two rows under a HUD preview.
					int preview = (p.tight ? 36 : 48) + 12, rowsH = viewBottom - p.viewTop() - preview;
					assertTrue(rowsH >= 20 + 2 * 24, at + ": options area " + rowsH);
					System.out.printf("footer %s: compact=%s view=%d rows-under-preview=%d (footer %d of %d)%n", at, compact,
							viewBottom - p.viewTop(), rowsH, resetW + 8 + editW, p.right() - p.contentX());
				}
			}
		}
	}

	@Test
	void everyHeaderTabFitsAtEveryScale() {
		for (int[] win : WINDOWS) {
			for (int scale = 1; scale <= 4; scale++) {
				if (!Panel.allowed(win[0], win[1], scale)) continue;
				Panel p = Panel.at(win[0], win[1], scale);
				for (String[] labels : TABS) {
					int[] w = new int[labels.length];
					for (int i = 0; i < w.length; i++) w[i] = width(labels[i], caps);
					int start = p.px + p.pad + 18, end = p.profilesX() - 4;
					MenuLayout.Tabs t = MenuLayout.tabs(start, width("NewGen", title), end, w, HAS_ICON);
					String at = win[0] + "x" + win[1] + " GUI " + scale + " " + labels[0];
					assertEquals(4, t.x().length, at);
					assertTrue(t.x()[0] >= start, at);
					for (int i = 0; i < 4; i++) {
						assertTrue(t.w()[i] >= MenuLayout.ICON_TAB, at + " tab " + i);
						if (i > 0) assertTrue(t.x()[i] >= t.x()[i - 1] + t.w()[i - 1], at + " tabs overlap");
					}
					assertTrue(t.right() <= end, at + ": tabs end at " + t.right() + ", profile button at " + (end + 4));
					System.out.printf("tabs %s: wordmark=%s icons=%s right=%d end=%d%n", at, t.wordmark(), java.util.Arrays.toString(t.icon()), t.right(), end);
				}
			}
		}
	}
}
