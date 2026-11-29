package net.newgen.client.gui;

/**
 * The Mods menu's layout decisions that depend on text width: the header tabs, the footer of an options page and
 * the chips of a multi-select row. Pure arithmetic on widths (no game classes), so a unit test can lay them out at
 * every GUI scale and language and check that nothing runs past the panel or over another control.
 */
final class MenuLayout {
	private MenuLayout() {
	}

	/** Gap between header tabs; an icon-only tab is this wide (a 10 unit icon with 5 either side). */
	static final int TAB_GAP = 4, ICON_TAB = 20;

	/** A labelled tab: its label, 8 either side, and its icon (10 + 5) when it has one. */
	static int tabW(int labelW, boolean icon) {
		return labelW + 16 + (icon ? 15 : 0);
	}

	/**
	 * Where the header tabs go between start (right of the logo mark) and end (left of the profile button).
	 * The first of these that fits wins, so a tab never disappears: the wordmark and every label; no wordmark;
	 * the tabs with an icon shown as the icon alone (the first tab, the current view, keeps its label); every tab
	 * icon-only. wordmark says whether the "NewGen" word is drawn, icon[i] whether tab i shows only its icon.
	 */
	record Tabs(boolean wordmark, boolean[] icon, int[] x, int[] w) {
		int right() {
			return x[x.length - 1] + w[w.length - 1];
		}
	}

	static Tabs tabs(int start, int wordmarkW, int end, int[] labelW, boolean[] hasIcon) {
		int n = labelW.length;
		Tabs last = null;
		for (int step = 0; step < 4; step++) {
			boolean word = step == 0;
			int x = start + (word ? wordmarkW + 14 : 4);
			boolean[] icon = new boolean[n];
			int[] xs = new int[n], ws = new int[n];
			for (int i = 0; i < n; i++) {
				icon[i] = step == 3 || step == 2 && hasIcon[i] && i > 0;
				xs[i] = x;
				ws[i] = icon[i] ? ICON_TAB : tabW(labelW[i], hasIcon[i]);
				x += ws[i] + TAB_GAP;
			}
			last = new Tabs(word, icon, xs, ws);
			if (last.right() <= end) return last;
		}
		return last;
	}

	/**
	 * Whether "Reset to defaults" and "Edit in HUD editor" (editW 0 when the page has none) fit side by side, with
	 * gap between them, in a footer from left to right. When they do not (a big GUI scale, Vietnamese), the page
	 * shows them as icon buttons in its title row instead.
	 */
	static boolean footerFits(int left, int right, int resetW, int editW, int gap) {
		return resetW + (editW > 0 ? gap + editW : 0) <= right - left;
	}

	/** The labelled footer buttons: the label with 10 either side, and the icon (10 + 5) when it has one. */
	static int footW(int labelW, boolean icon) {
		return labelW + 20 + (icon ? 15 : 0);
	}

	/**
	 * The chips of a multi-select or order row, each {x, dy, w} (dy from the row's top). They sit right-aligned on
	 * the label's line when they fit between labelEnd and right; otherwise they wrap onto lines of their own under
	 * the label, from x to right, lineH apart, the first firstDy below the row's top. A chip wider than a whole line
	 * is cut to the line (its label is shortened when drawn). No chip ever starts left of x or ends right of right.
	 */
	static int[][] chips(int[] w, int x, int right, int labelEnd, int gap, int inlineDy, int firstDy, int lineH) {
		int n = w.length, total = 0;
		for (int i = 0; i < n; i++) total += w[i] + (i > 0 ? gap : 0);
		int[][] out = new int[n][];
		if (total <= right - labelEnd) {
			int cx = right - total;
			for (int i = 0; i < n; i++) {
				out[i] = new int[]{cx, inlineDy, w[i]};
				cx += w[i] + gap;
			}
			return out;
		}
		int cx = x, dy = firstDy;
		for (int i = 0; i < n; i++) {
			int cw = Math.min(w[i], right - x);
			if (cx > x && cx + cw > right) {
				cx = x;
				dy += lineH;
			}
			out[i] = new int[]{cx, dy, cw};
			cx += cw + gap;
		}
		return out;
	}

	/** The height a chip row needs: rowH when its chips are on the label's line, else down to its last line of chips. */
	static int chipsHeight(int[][] chips, int rowH, int firstDy, int lineH) {
		int dy = 0;
		for (int[] c : chips) dy = Math.max(dy, c[1]);
		return dy < firstDy ? rowH : dy + lineH;
	}

	/**
	 * Text folded for search: accents dropped, "đ" read as "d", lower case, so "dong" finds "Đồng". It runs a Unicode
	 * normalisation and a regex, so the menu keeps the folded text of every mod and option instead of folding them
	 * again each frame.
	 */
	static String fold(String text) {
		boolean ascii = true;
		for (int i = 0; i < text.length() && ascii; i++) ascii = text.charAt(i) < 0x80;
		// Plain ASCII has no accents to drop: the same result without the normalisation and the regex.
		if (ascii) return text.toLowerCase(java.util.Locale.ROOT);
		return java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
				.replace('đ', 'd').replace('Đ', 'd').toLowerCase(java.util.Locale.ROOT);
	}

	/** Folded single characters below U+2000 (Latin, Vietnamese), made once each: search highlighting folds per character. */
	private static final String[] FOLDED_CHARS = new String[0x2000];

	static String foldChar(char c) {
		if (c >= FOLDED_CHARS.length) return fold(String.valueOf(c));
		String f = FOLDED_CHARS[c];
		if (f == null) FOLDED_CHARS[c] = f = fold(String.valueOf(c));
		return f;
	}

	private static final java.util.Map<String, String> SETTING_KEYS = new java.util.concurrent.ConcurrentHashMap<>();

	/** The lang key of an option's label ("Text colour" -> newgen_client.setting.text_colour), made once per label. */
	static String settingKey(String name) {
		return SETTING_KEYS.computeIfAbsent(name, n -> "newgen_client.setting." + n.toLowerCase().replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", ""));
	}
}
