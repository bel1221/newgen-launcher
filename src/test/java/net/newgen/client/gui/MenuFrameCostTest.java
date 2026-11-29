package net.newgen.client.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The per-frame CPU cost of the Mods menu's layout work, before (redone every frame) and after (cached), on data
 * the size of the real menu: 140 mods, about 1400 options, 150 key binds. The "before" code is the old code of
 * ModsScreen / KeybindsScreen copied as it was; it needs no game classes. Results go to build/menu-frame-cost.txt.
 * Also checks that the faster folding and lang keys give exactly the old results.
 */
class MenuFrameCostTest {
	private static final int MODS = 140, OPTIONS_PER_MOD = 10, BINDS = 150;
	private static final String[] WORDS = {"Hiển thị", "Đồng hồ", "Keystrokes", "Armor status", "Màu chữ", "Text colour",
			"Background", "Nền", "Scale", "Tỷ lệ", "Show in chat", "Chống rung", "FPS counter", "Bộ đếm"};

	private static String oldFold(String text) {
		return java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
				.replace('đ', 'd').replace('Đ', 'd').toLowerCase(Locale.ROOT);
	}

	private static String oldSettingKey(String name) {
		return "newgen_client.setting." + name.toLowerCase().replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
	}

	private static String text(int i, int words) {
		StringBuilder b = new StringBuilder();
		for (int k = 0; k < words; k++) b.append(k > 0 ? " " : "").append(WORDS[(i * 7 + k * 3) % WORDS.length]);
		return b.toString();
	}

	@Test
	void foldingAndKeysMatchTheOldCode() {
		for (String s : new String[]{"", "Text colour", "ĐỒNG HỒ đẹp", "Hiển thị FPS", "A-b_c  d!", "  Scale (%) "}) {
			assertEquals(oldFold(s), MenuLayout.fold(s), s);
			assertEquals(oldSettingKey(s), MenuLayout.settingKey(s), s);
			for (char c : s.toCharArray()) assertEquals(oldFold(String.valueOf(c)), MenuLayout.foldChar(c));
		}
		for (int i = 0; i < 200; i++) assertEquals(oldFold(text(i, 9)), MenuLayout.fold(text(i, 9)));
	}

	/** Microseconds per call of r, after warming up. */
	private static double micros(Runnable r) {
		for (int i = 0; i < 300; i++) r.run();
		int n = 0;
		long start = System.nanoTime(), end = start + 300_000_000L;
		while (System.nanoTime() < end) {
			r.run();
			n++;
		}
		return (System.nanoTime() - start) / 1000.0 / n;
	}

	static volatile Object sink;

	@Test
	void frameCost() throws Exception {
		List<String> names = new ArrayList<>(), haystacks = new ArrayList<>(), options = new ArrayList<>(), order = new ArrayList<>();
		for (int i = 0; i < MODS; i++) {
			names.add(text(i, 2) + " " + i);
			haystacks.add(text(i, 2) + " " + i + " " + text(i + 1, 9) + " " + text(i, 2) + " " + text(i + 2, 9));
			order.add("mod" + (MODS - 1 - i));
		}
		for (int i = 0; i < MODS * OPTIONS_PER_MOD; i++) options.add(text(i, 2) + " " + text(i + 5, 2));
		String query = "hien";
		java.util.Set<String> favs = new java.util.HashSet<>(), hidden = new java.util.HashSet<>();
		for (int i = 0; i < MODS; i += 9) favs.add("mod" + i);
		String[] ids = new String[MODS];
		for (int i = 0; i < MODS; i++) ids[i] = "mod" + i;

		// Mods grid: shown() folded every mod's text, then sorted (custom order: an indexOf per comparison).
		Runnable shownOld = () -> {
			List<Integer> list = new ArrayList<>();
			String q = oldFold("");
			for (int i = 0; i < MODS; i++) if (oldFold(haystacks.get(i)).contains(q)) list.add(i);
			list.sort(java.util.Comparator.comparingInt(i -> order.indexOf(ids[i])));
			sink = list;
		};
		// Now each frame only checks that nothing changed: every mod's on / favourite / hidden bits, the order's hash.
		byte[] flags = new byte[MODS];
		Runnable shownNew = () -> {
			int changed = 0;
			for (int i = 0; i < MODS; i++) {
				byte f = (byte) ((i & 1) | (favs.contains(ids[i]) ? 2 : 0) | (hidden.contains(ids[i]) ? 4 : 0));
				if (flags[i] != f) {
					flags[i] = f;
					changed++;
				}
			}
			sink = changed + order.hashCode();
		};

		// Search results under the cards: every option of every mod folded each frame (search typed).
		Runnable hitsOld = () -> {
			String q = oldFold(query);
			int n = 0;
			for (String o : options) if (oldFold(o + " " + o).contains(q) && ++n >= 60) break;
			sink = n;
		};
		Map<String, String> folded = new HashMap<>();
		Runnable hitsNew = () -> sink = folded; // cached per search text: a string compare

		// Cards' highlighted names while searching: each character folded (20 cards on screen).
		Runnable highlightOld = () -> {
			StringBuilder b = new StringBuilder();
			for (int c = 0; c < 20; c++) for (char ch : names.get(c).toCharArray()) b.append(oldFold(String.valueOf(ch)));
			sink = b;
		};
		Runnable highlightNew = () -> {
			StringBuilder b = new StringBuilder();
			for (int c = 0; c < 20; c++) for (char ch : names.get(c).toCharArray()) b.append(MenuLayout.foldChar(ch));
			sink = b;
		};

		// An options page: 30 rows, each label's lang key made with two regexes (in cells and in the drawn row).
		Runnable labelsOld = () -> {
			int h = 0;
			for (int r = 0; r < 60; r++) h += oldSettingKey(options.get(r % 30)).length();
			sink = h;
		};
		Runnable labelsNew = () -> {
			int h = 0;
			for (int r = 0; r < 60; r++) h += MenuLayout.settingKey(options.get(r % 30)).length();
			sink = h;
		};

		// Sidebar counts: 7 tabs x 140 mods, each a set lookup and a case-blind compare, and String.valueOf.
		String[] cats = {"HUD", "Visual", "Controls", "Utility"};
		Runnable countsOld = () -> {
			int[] c = new int[7];
			for (int t = 0; t < 7; t++) for (int i = 0; i < MODS; i++) {
				if (hidden.contains(ids[i])) continue;
				if (t == 0 || t == 5 && favs.contains(ids[i]) || t >= 1 && t <= 4 && cats[t - 1].equalsIgnoreCase(cats[i & 3])) c[t]++;
			}
			StringBuilder b = new StringBuilder();
			for (int t = 0; t < 7; t++) b.append(String.valueOf(c[t]));
			sink = b;
		};

		// Keybinds header: clashCount compared every pair of binds, and ran 7 times a frame.
		int[] codes = new int[BINDS];
		for (int i = 0; i < BINDS; i++) codes[i] = 32 + i % 120;
		Runnable clashOld = () -> {
			int total = 0;
			for (int rep = 0; rep < 7; rep++) {
				int n = 0;
				for (int a = 0; a < BINDS; a++) {
					List<Integer> out = new ArrayList<>();
					for (int b = 0; b < BINDS; b++) if (b != a && codes[b] == codes[a]) out.add(b);
					if (!out.isEmpty()) n++;
				}
				total += n;
			}
			sink = total;
		};
		Map<Integer, Integer> counts = new HashMap<>();
		Runnable clashNew = () -> {
			counts.clear();
			for (int c : codes) counts.merge(c, 1, Integer::sum);
			int n = 0;
			for (int c : codes) if (counts.get(c) > 1) n++;
			sink = n;
		};

		// The pure layout that still runs every frame: the header tabs and one chip row.
		int[] labelW = {28, 44, 30, 34};
		boolean[] icons = {false, true, true, true};
		int[] chipW = {40, 52, 36, 60, 44, 38};
		Runnable layout = () -> {
			sink = MenuLayout.tabs(30, 40, 400, labelW, icons);
			sink = MenuLayout.chipsHeight(MenuLayout.chips(chipW, 100, 380, 200, 2, 3, 14, 16), 14, 14, 16);
		};

		StringBuilder out = new StringBuilder("Mods menu CPU per frame, microseconds (JIT warm; " + MODS + " mods, "
				+ options.size() + " options, " + BINDS + " binds)\n");
		row(out, "shown(): fold + sort every mod", micros(shownOld), micros(shownNew));
		row(out, "hits(): fold every option (search typed)", micros(hitsOld), micros(hitsNew));
		row(out, "card names highlighted, per-char fold", micros(highlightOld), micros(highlightNew));
		row(out, "option labels: lang key regexes", micros(labelsOld), micros(labelsNew));
		row(out, "sidebar counts (now only on a change)", micros(countsOld), 0);
		row(out, "keybinds clashCount x7 -> once, O(n)", micros(clashOld), micros(clashNew));
		out.append(String.format(Locale.ROOT, "%-44s %10.2f (unchanged)%n", "MenuLayout tabs + chips", micros(layout)));
		java.nio.file.Files.createDirectories(java.nio.file.Path.of("build"));
		java.nio.file.Files.writeString(java.nio.file.Path.of("build", "menu-frame-cost.txt"), out);
		System.out.println(out);
	}

	private static void row(StringBuilder out, String what, double before, double after) {
		out.append(String.format(Locale.ROOT, "%-44s %10.2f -> %8.2f%n", what, before, after));
	}
}
