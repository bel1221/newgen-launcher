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
}
