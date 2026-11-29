package net.newgen.client.gui;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.newgen.client.NewgenClient;
import net.newgen.client.core.Mod;
import net.newgen.client.core.Mods;
import net.newgen.client.core.Setting;
import org.lwjgl.glfw.GLFW;

/**
 * The "Newgen Mods" menu: one centred glass panel over the game (or the panorama from the title screen).
 * <pre>
 * [icon] NewGen   [Mods] [Options]                         [x]
 * ------------------------------------------------------------
 * | All      74 |  [All] [On] [Off]   [search............]  |
 * | HUD      30 |  +--------+ +--------+ +--------+          |
 * | Visual   20 |  |  icon  | |  icon  | |  icon  |          |
 * | Controls  6 |  |  name  | |  name  | |  name  |          |
 * | Utility  18 |  |Options*| |Options*| |Options*|          |
 * |             |  |Enabled | |Disabled| |Enabled |          |
 * |[Edit HUD]   |  +--------+ +--------+ +--------+          |
 * </pre>
 * The categories on the left filter the grid, the chips filter by state, the search by name. A card's Options strip
 * (or its icon) opens the mod's options in the same area; its last strip turns it on (blue) or off (neutral).
 * Everything is drawn by hand; the x/y helpers are shared by drawing and clicking so the two never disagree.
 */
public class ModsScreen extends Screen {
	/** Quick colours: a click on a colour swatch steps through these. */
	private static final int[] PALETTE = {
			0xFFFFFF, 0xAAAAAA, 0x000000, 0xFF5555, 0xFFAA00, 0xFFFF55,
			0x55FF55, 0x55FFFF, 0x5599FF, 0xAA55FF, 0xFF77CC};
	/** The categories (Mod.category values) and their icons. */
	private static final String[] TABS = {"All", "HUD", "Visual", "Controls", "Utility", "Favourites", "Hidden"};
	private static final int[] TAB_ICONS = {Ui.I_GRID, Ui.I_LAYOUT, Ui.I_EYE, Ui.I_MOUSE, Ui.I_SLIDERS, Ui.I_STAR, Ui.I_HIDDEN};
	/** The last two sidebar rows are not categories: starred mods, and the mods put away (they leave every other tab). */
	private static final int FAVOURITES = 5, HIDDEN = 6, CATEGORIES = 5;
	/** Card order: A to Z, recently changed first, or the player's own order (drag a card onto another). */
	private static final String[] SORTS = {"sort.az", "sort.recent", "sort.custom"};
	private static int sort = 2;
	/** The state chips over the grid. */
	private static final String[] STATES = {"state.all", "state.on", "state.off"};

	/** The one spacing scale of this menu: every gap, padding and margin is one of these. */
	private static final int SP_XS = 4, SP_S = 8, SP_M = 12, SP_L = 16, SP_XL = 24;
	/** Room above a section title that follows other rows. */
	private static final int SECTION_GAP = SP_L;
	private static final int TOAST_H = 32, SIDE_W = 92, SIDE_ROW = 18, GAP = SP_S, HEAD_H = 16;
	/** An option row: a 22-unit slot (room between switches), its contents laid out in the middle 20 (ROW_IN). */
	private static final int ROW_H = 24, ROW_IN = 20;
	/** A card: icon and name (TOP_H), then the Options strip and the Enabled/Disabled strip (STRIP each). */
	private static final int TOP_H = 38, STRIP = 14, CARD_H = 56, RESULT_H = 16;
	private static final int PILL_W = 20, SWATCH = 10, HEX_W = 80, BUTTON_H = 14, COLUMN_GAP = SP_XL;
	/** FAINT is for dividing lines and the scroll track, STRIP_BG under a card's Options strip. */
	private static final int FAINT = 0x18FFFFFF, STRIP_BG = 0x14000000;

	private static int tab;           // static: coming back from the Right Shift screen lands on the same category
	private static int state;         // 0 all, 1 on, 2 off

	private final Screen parent;      // where Esc goes; null = back into the game
	private int px, py, pw, ph;       // panel position and size
	/**
	 * Panel padding and header height: 12 and 32 on the spacing scale, 8 and 28 when the GUI has little room
	 * (under 280 x 400 units: GUI scale 3-4 on 1280 x 720, 4 on 1920 x 1080), so the options area keeps its rows.
	 */
	private int pad = SP_M, header = 32;
	private boolean tight;
	private int columns;
	private String search = "";
	private int gridScroll, rowScroll; // pixels scrolled in each view
	private int rowsHeight;           // height of all option rows, set by cells()
	private Mod selected;             // null = card grid, otherwise the mod whose options are shown
	private int focus = -1;           // card that has the keyboard focus in the grid (Tab), -1 = none
	private int rowFocus = -1;        // option row with the keyboard focus in the options view
	private Mod rowMod;               // the mod rowFocus belongs to
	private Setting.Num dragging;     // slider being dragged, if any
	private int dragX, dragW;         // where that slider is
	private double dragGrab;          // how far from the knob's centre it was grabbed (0 = the knob jumped to the mouse)
	/**
	 * Ctrl+A: the field whose whole text is selected, the setting being typed into or SEARCH. Tied to its field, so a
	 * selection never carries over to another one; selectAll() is true only while that field is the one typed into.
	 */
	private Object selOwner;
	private static final Object SEARCH = new Object();

	private boolean selectAll() {
		return selOwner != null && selOwner == (typing != null ? typing : selected == null ? SEARCH : null);
	}
	private Setting.Key listening;    // key setting waiting for a key press, if any
	private Setting typing;           // text or colour setting being typed into, if any
	private String hex = "";          // the hex digits typed so far, while typing is a colour
	private int gridGoal, rowGoal;    // where the smooth scroll is heading (gridScroll / rowScroll are what is shown)
	private Mod menuMod;              // card whose right-click menu is open, if any
	private int menuX, menuY;
	private Mod pressMod;             // card pressed and not yet released (a click opens it, a drag in Custom order moves it)
	private double pressX, pressY;
	private boolean cardDragging;
	private String tip;               // tooltip for what is under the mouse this frame
	private boolean swallowSpace;
	private int barScroll;            // the scroll bar: last offset seen, and when it last moved
	private long barAt;

	/** Where the player was, restored on reopening: search (for 5 minutes), scroll positions and the open mod page. */
	private static String lastSearch = "";
	private static long lastSearchAt;
	private static int lastGridScroll, lastRowScroll;
	private static String lastSelected;

	public ModsScreen(Screen parent) {
		super(Component.literal("Newgen Mods"));
		this.parent = parent;
		if (System.currentTimeMillis() - lastSearchAt < 5 * 60_000L) search = lastSearch;
		gridScroll = gridGoal = lastGridScroll;
		for (Mod mod : Mods.ALL) {
			if (mod.id.equals(lastSelected)) {
				selected = mod;
				rowScroll = rowGoal = lastRowScroll;
			}
		}
	}

	/** Opens straight on one mod's options (the HUD editor's "Settings"). */
	public ModsScreen(Screen parent, Mod open) {
		this(parent);
		this.selected = open;
		Mods.seen.add(open.id);
	}

	@Override
	protected void init() {
		// Vanilla's tutorial toast ("Move with W, A, S and D") sits where our panels are; it goes. Other toasts stay.
		Ui.hideTutorialToasts();
		// 20 units of margin at every scale; the top stays below the 32 high toast column (tutorial hints) so the close
		// button is never under a toast.
		// Never below a usable minimum: on a tiny window or a huge GUI scale the panel overflows rather than turning negative.
		tight = height < 280 || width < 400;
		pad = tight ? SP_S : SP_M;
		header = tight ? 28 : 32;
		pw = Math.max(240, Math.min(560, width - 40));
		ph = Math.max(120, Math.min(340, height - TOAST_H - 12));
		px = (width - pw) / 2;
		py = Math.max(TOAST_H + 4, (height - ph) / 2);
		columns = Math.max(1, (contentRight() - contentX() + GAP) / (96 + GAP));
	}

	// ---- layout helpers ----

	private int right() {
		return px + pw - pad;
	}

	/** Left edge of the grid / options area: right of the category column, or the full panel on the Theme tab. */
	private int contentX() {
		return themeView() ? px + pad : px + pad + SIDE_W + pad;
	}

	/** The Theme card lives on its own header tab, not in the grid: it is always on and only has settings. */
	private static boolean isTheme(Mod mod) {
		return mod != null && mod.id.equals("theme");
	}

	private boolean themeView() {
		return isTheme(selected);
	}

	private static Mod themeMod() {
		for (Mod mod : Mods.ALL) if (isTheme(mod)) return mod;
		return null;
	}

	/** Right edge of the scrolling content; leaves room for the scroll bar. */
	private int contentRight() {
		return right() - SP_S; // room for the scroll bar (3 wide at the right edge)
	}

	private int headY() {
		return py + (header - BUTTON_H) / 2;
	}

	/** Top of the row under the header: the chips and search, or the back button, name and switch. */
	private int barY() {
		return py + header + pad;
	}

	private int viewTop() {
		// Grid: one gap under the chips. Options: the description line (at +5, 7 high) and a gap under it.
		return barY() + BUTTON_H + (selected == null ? SP_M : tight ? 18 : SP_XL);
	}

	private int footY() {
		return py + ph - pad - BUTTON_H;
	}

	private int viewBottom() {
		return selected == null || compactFoot() ? py + ph - pad : footY() - SP_S;
	}

	private boolean inView(double my) {
		return my >= viewTop() && my < viewBottom();
	}

	private int cardW() {
		return (contentRight() - contentX() - GAP * (columns - 1)) / columns;
	}

	private int cardX(int i) {
		return contentX() + (i % columns) * (cardW() + GAP);
	}

	private int cardY(int i) {
		return viewTop() - gridScroll + (i / columns) * (CARD_H + GAP);
	}

	/** Sidebar rows: 16 high, squeezed (down to 11) when a small window leaves less room above All on / All off. */
	private int sideRow() {
		return Math.max(11, Math.min(SIDE_ROW, (bulkTop() - SP_S - barY()) / TABS.length - sideGap()));
	}

	/** The header tabs: Mods (this screen), Options (the game's own options), Theme (our look and sounds), Keybinds. */
	private static final int[] TAB_GLYPHS = {Ui.I_GRID, Ui.I_GEAR, Ui.I_PALETTE, Ui.I_KEYBOARD};
	private static final boolean[] TAB_HAS_ICON = {false, true, true, true};

	private static String[] tabLabels() {
		return new String[]{Ui.tr("mods"), optionsLabel(), Ui.tr("theme"), Ui.tr("keys")};
	}

	/**
	 * Where the tabs go, between the mark and the profile button. The "NewGen" word goes first when it is narrow
	 * (big GUI scale, long labels), then labels give way to icons; no tab is ever left out.
	 */
	private MenuLayout.Tabs tabs() {
		String[] labels = tabLabels();
		int[] widths = new int[labels.length];
		for (int i = 0; i < labels.length; i++) widths[i] = Ui.width(labels[i], Ui.CAPS);
		return MenuLayout.tabs(px + pad + 18, Ui.width("NewGen", Ui.TITLE), profilesX() - 4, widths, TAB_HAS_ICON);
	}

	/** Between two sidebar rows: 4, or 2 when the GUI has little room. */
	private int sideGap() {
		return tight ? 2 : SP_XS;
	}

	private int sideRowY(int i) {
		return barY() + i * (sideRow() + sideGap());
	}

	private int stateW(int i) {
		return Ui.width(Ui.tr(STATES[i]), Ui.CAPS) + 14;
	}

	private int stateX(int i) {
		int x = contentX();
		for (int k = 0; k < i; k++) x += stateW(k) + SP_XS;
		return x;
	}

	private int sortW() {
		return Ui.width(Ui.tr(SORTS[sort]), Ui.CAPS) + 30;
	}

	private int sortX() {
		return stateX(STATES.length) + SP_XS;
	}

	private int searchX() {
		return sortX() + sortW() + SP_S;
	}

	/** The sidebar's foot: Edit HUD layout (in a world), and above it All on / All off for the current tab. */
	private int editY() {
		return py + ph - pad - SP_XS - BUTTON_H;
	}

	private int bulkY() {
		return minecraft.level != null ? editY() - BUTTON_H - 4 : editY();
	}

	/** All on / All off: side by side when both labels fit half the column (EN), else one above the other (VI). */
	private boolean bulkStacked() {
		return Math.max(Ui.width(Ui.tr("mods.all_on"), Ui.CAPS), Ui.width(Ui.tr("mods.all_off"), Ui.CAPS)) + 12 > (SIDE_W - 12) / 2;
	}

	/** {x, y, w} of All on (i = 0) and All off (i = 1). */
	private int[] bulkRect(int i) {
		int sx = px + pad;
		if (bulkStacked()) return new int[]{sx + 4, bulkY() - (1 - i) * (BUTTON_H + 4), SIDE_W - 8};
		int w = (SIDE_W - 12) / 2;
		return new int[]{sx + 4 + i * (w + 4), bulkY(), w};
	}

	private int bulkTop() {
		return bulkRect(0)[1];
	}

	/** A mod's name and description in the game's language (newgen_client.mod.<id>.name / .description), else as written. */
	private static String modName(Mod mod) {
		return translated("newgen_client.mod." + mod.id + ".name", mod.name);
	}

	private static String modDescription(Mod mod) {
		return translated("newgen_client.mod." + mod.id + ".description", mod.description);
	}

	/** Translated labels, cached per language (the lookups ran per row every frame); a language change clears it. */
	private static final java.util.Map<String, String> LABELS = new java.util.HashMap<>();
	private static String labelsLanguage;

	/** Called after every resource reload (F3+T, a pack change): translations may have changed in the same language. */
	public static void clearLabels() {
		LABELS.clear();
		HAYSTACK.clear();
		SETTING_HAYSTACK.clear();
		labelsVersion++;
	}

	/** Bumped whenever the labels (and the search text folded from them) are dropped: cached lists rebuild. */
	private static int labelsVersion;

	/** Drops the cached labels when the game's language changed. */
	private static void checkLanguage() {
		String lang = net.minecraft.client.Minecraft.getInstance().getLanguageManager().getSelected();
		if (!lang.equals(labelsLanguage)) {
			clearLabels();
			labelsLanguage = lang;
		}
	}

	private static String translated(String key, String fallback) {
		checkLanguage();
		return LABELS.computeIfAbsent(key + "0000" + fallback, k -> net.minecraft.client.resources.language.I18n.exists(key)
				? net.minecraft.client.resources.language.I18n.get(key) : fallback);
	}

	/** An option's label in the game's language when the lang files have it (newgen_client.setting.<label>), else as written. */
	private static String settingLabel(String name) {
		String key = MenuLayout.settingKey(name); // made once per label (two regexes ran per row each frame)
		return translated(key, name);
	}

	/** A choice's value in the game's language when the lang files have it (newgen_client.choice.<value>), else as written. */
	private static String choiceLabel(String value) {
		String key = "newgen_client.choice." + value.toLowerCase().replace(' ', '_').replace("'", "");
		return translated(key, value);
	}

	/** The game's own word for its options, so the title screen and this menu spell it the same. */
	private static String optionsLabel() {
		return net.minecraft.client.resources.language.I18n.get("menu.options").replace("...", "").trim();
	}

	/** Width of the footer's "Reset to defaults" and "Edit in HUD editor" (with its icon). */
	private static int resetW() {
		return MenuLayout.footW(Ui.width(Ui.tr("reset"), Ui.CAPS), false);
	}

	private static int editW() {
		return MenuLayout.footW(Ui.width(Ui.tr("card.edit_hud"), Ui.CAPS), true);
	}

	/**
	 * Reset and Edit in HUD editor as icon buttons in the page's title row instead of a footer: when the GUI has
	 * little room (the options keep the footer's height) or their labels do not fit side by side (GUI 3, Vietnamese).
	 */
	private boolean compactFoot() {
		return tight || !MenuLayout.footerFits(contentX(), right(), resetW(), canEditHud() ? editW() : 0, SP_S);
	}

	/** In the compact title row: x of Reset (i = 0) and Edit in HUD editor (i = 1), left of the mod's switch. */
	private int headActionX(int i) {
		int end = themeView() ? right() : right() - PILL_W - SP_S;
		int editX = end - BUTTON_H;
		return i == 1 ? editX : canEditHud() ? editX - SP_XS - BUTTON_H : end - BUTTON_H;
	}

	/** Width of the box used by choice, key and text options in a column that is w wide. */
	private static int fieldW(int w) {
		return Math.min(110, w / 2);
	}

	/** A number with six values or fewer (and no typing box) is shown as a stepper instead of a slider. */
	private static boolean stepper(Setting.Num num) {
		return !num.box && (num.max - num.min) / num.step <= 5.0001;
	}

	/** The slider's track: its control width less room for the value (as wide as the longest value it can show). */
	private static int trackW(int w, Setting.Num num) {
		int vw = Math.max(Ui.width(num.text(num.min), Ui.CAPS), Ui.width(num.text(num.max), Ui.CAPS));
		return Math.max(16, sliderW(w) + 30 - vw - 6);
	}

	/** Where a slider's knob centre is: from 4 inside one end of its track to 4 inside the other. */
	private static int knobX(int trackX, int trackW, double fraction) {
		return trackX + 4 + (int) Math.round(fraction * (trackW - 8));
	}

	private static int sliderW(int w) {
		return Math.min(80, w / 3);
	}

	private int limit(int scroll, int contentHeight) {
		return Math.max(0, Math.min(scroll, contentHeight - (viewBottom() - viewTop())));
	}

	private static boolean inTab(Mod mod, int t) {
		boolean hidden = Mods.hidden.contains(mod.id);
		if (t == HIDDEN) return hidden;
		if (hidden) return false;
		if (t == FAVOURITES) return Mods.favourites.contains(mod.id);
		return t == 0 || TABS[t].equalsIgnoreCase(mod.category);
	}

	private static int tabIcon(Mod mod) {
		for (int t = 1; t < CATEGORIES; t++) if (TABS[t].equalsIgnoreCase(mod.category)) return TAB_ICONS[t];
		return Ui.I_GRID;
	}

	/** The mods of the current category and state that match the search text. */
	private List<Mod> shown() {
		// Built again only when what it depends on changed: it folded (Unicode normalisation + regex) every mod's
		// name and description and sorted (the custom order with a list search per comparison) on every frame.
		checkLanguage();
		String lang = labelsLanguage;
		boolean same = shownList != null && shownTab == tab && shownState == state && shownSort == sort
				&& search.equals(shownSearch) && java.util.Objects.equals(lang, shownLang) && shownLabels == labelsVersion
				&& shownFlags == modsFlags();
		int sortStamp = sort == 1 ? Mods.changedAt.hashCode() : sort == 2 ? Mods.order.hashCode() : 0;
		if (same && sortStamp == shownSortStamp) return shownList;
		List<Mod> list = new ArrayList<>();
		String query = Ui.fold(search);
		for (Mod mod : Mods.ALL) {
			if (isTheme(mod) || !inTab(mod, tab) || state == 1 && !mod.enabled || state == 2 && mod.enabled) continue;
			if (haystack(mod).contains(query)) list.add(mod);
		}
		if (sort == 0) list.sort(java.util.Comparator.comparing(m -> modName(m).toLowerCase()));
		else if (sort == 1) list.sort(java.util.Comparator.comparingLong(m -> -Mods.changedAt.getOrDefault(m.id, 0L)));
		else list.sort(java.util.Comparator.comparingInt(Mods::orderOf));
		shownList = java.util.Collections.unmodifiableList(list);
		shownTab = tab;
		shownState = state;
		shownSort = sort;
		shownSearch = search;
		shownLang = lang;
		shownLabels = labelsVersion;
		shownSortStamp = sortStamp;
		shownFlags = modsFlags();
		return shownList;
	}

	private List<Mod> shownList;
	private int shownTab, shownState, shownSort, shownSortStamp, shownLabels, shownFlags;
	private String shownSearch, shownLang;

	/** Each mod's on, favourite and hidden state, as last seen; flagsVersion goes up when any of them changed. */
	private byte[] modFlags = new byte[0];
	private int flagsVersion;

	/** The version of the mods' on / favourite / hidden state: cached lists and counts rebuild when it moves. */
	private int modsFlags() {
		int n = Mods.ALL.size();
		if (modFlags.length != n) {
			modFlags = new byte[n];
			java.util.Arrays.fill(modFlags, (byte) -1);
		}
		for (int i = 0; i < n; i++) {
			Mod mod = Mods.ALL.get(i);
			byte f = (byte) ((mod.enabled ? 1 : 0) | (Mods.favourites.contains(mod.id) ? 2 : 0) | (Mods.hidden.contains(mod.id) ? 4 : 0));
			if (modFlags[i] != f) {
				modFlags[i] = f;
				flagsVersion++;
			}
		}
		return flagsVersion;
	}

	/** The mods each sidebar tab holds, counted again only when a mod changed state. */
	private final int[] tabCounts = new int[TABS.length];
	private int countsFlags = -1;

	private int[] tabCounts() {
		int v = modsFlags();
		if (v != countsFlags) {
			countsFlags = v;
			java.util.Arrays.fill(tabCounts, 0);
			for (Mod mod : Mods.ALL) {
				if (isTheme(mod)) continue;
				for (int t = 0; t < TABS.length; t++) if (inTab(mod, t)) tabCounts[t]++;
			}
		}
		return tabCounts;
	}

	/** Small counts as text, made once each (String.valueOf ran for every count drawn each frame). */
	private static final String[] NUMBERS = new String[1000];

	private static String number(int n) {
		if (n < 0 || n >= NUMBERS.length) return String.valueOf(n);
		String s = NUMBERS[n];
		if (s == null) NUMBERS[n] = s = String.valueOf(n);
		return s;
	}

	/** A mod's searchable text, folded once per language. */
	private static final java.util.Map<Mod, String> HAYSTACK = new java.util.HashMap<>();

	private static String haystack(Mod mod) {
		String h = HAYSTACK.get(mod);
		if (h == null) HAYSTACK.put(mod, h = Ui.fold(mod.name + " " + mod.description + " " + modName(mod) + " " + modDescription(mod)));
		return h;
	}

	/** An option's searchable text, folded once per language. */
	private static final java.util.Map<Setting, String> SETTING_HAYSTACK = new java.util.HashMap<>();

	private static String haystack(Setting s) {
		String h = SETTING_HAYSTACK.get(s);
		if (h == null) SETTING_HAYSTACK.put(s, h = Ui.fold(s.name + " " + settingLabel(s.name)));
		return h;
	}

	/** One option found by the search: which mod it belongs to. */
	private record Hit(Mod mod, Setting setting) {
	}

	/** Options of every mod (Theme too) whose label matches the search; shown under the cards. */
	private List<Hit> hits() {
		// Options never change while the game runs: the results depend only on the search text and the language.
		checkLanguage();
		if (hitsList != null && search.equals(hitsSearch) && hitsLabels == labelsVersion) return hitsList;
		List<Hit> out = new ArrayList<>();
		if (!search.isBlank()) {
			String query = Ui.fold(search);
			search:
			for (Mod mod : Mods.ALL) {
				for (Setting s : mod.settings) {
					if (s instanceof Setting.Hidden) continue;
					if (haystack(s).contains(query)) out.add(new Hit(mod, s));
					if (out.size() >= 60) break search;
				}
			}
		}
		hitsList = java.util.Collections.unmodifiableList(out);
		hitsSearch = search;
		hitsLabels = labelsVersion;
		return hitsList;
	}

	private List<Hit> hitsList;
	private String hitsSearch;
	private int hitsLabels;

	/** Top of the option results: under the last row of cards. */
	private int hitsTop(int cards) {
		int gridH = cards == 0 ? 0 : (cards + columns - 1) / columns * (CARD_H + GAP);
		return viewTop() - gridScroll + gridH;
	}

	/** Opens a mod's options with one option in view and focused (a search result). */
	private void open(Mod mod, Setting focusOn) {
		selected = mod;
		Mods.seen.add(mod.id);
		rowScroll = rowGoal = 0;
		selOwner = null;
		if (focusOn == null) return;
		unfold(focusOn); // an option inside a folded section opens it
		for (Cell c : cells()) {
			if (c.setting != focusOn) continue;
			rowGoal = Math.max(0, c.y - viewTop() - ROW_H * 2);
			rowScroll = rowGoal;
		}
		rowMod = mod;
		rowFocus = rows().indexOf(focusOn);
	}

	/** After any change from the menu: remember when the mod changed (Recently changed sort) and save. */
	private void saveChange(Mod mod) {
		if (mod != null) Mods.touch(mod);
		Mods.save();
	}

	/** Undo for a change to some mods: their saved entries from before, put back. */
	private static Runnable undoFor(List<Mod> mods) {
		List<com.google.gson.JsonObject> before = new ArrayList<>();
		for (Mod m : mods) before.add(Mods.write(m));
		return () -> {
			for (int i = 0; i < mods.size(); i++) Mods.read(mods.get(i), before.get(i));
			Mods.save();
		};
	}

	/**
	 * One thing in the options view, at its place on screen: an option (setting), a section title (heading), or a
	 * fold (heading and its fold action as setting; count = the options it holds).
	 */
	private record Cell(Setting setting, String heading, int x, int y, int w, int count, int h) {
	}

	/**
	 * The cells of the page shown, laid out again only when the page, its scroll, the panel, a fold, the language or
	 * an order row changed (it measured every label and chip, and was built up to twice, every frame).
	 */
	private List<Cell> cells() {
		checkLanguage();
		int orders = 0;
		for (Setting s : selected.settings) if (s instanceof Setting.Order o) orders = orders * 31 + o.items.hashCode();
		boolean preview = hudPreview() != null;
		if (cellsList == null || cellsMod != selected || cellsScroll != rowScroll || cellsLeft != contentX() || cellsRight != contentRight()
				|| cellsTop != viewTop() || cellsTight != tight || cellsPreview != preview || cellsFolds != foldsVersion
				|| cellsLabels != labelsVersion || cellsOrders != orders || cellsW != width || cellsH != height) {
			cellsList = java.util.Collections.unmodifiableList(buildCells());
			cellsHeight = rowsHeight;
			cellsRows = null;
			cellsMod = selected;
			cellsScroll = rowScroll;
			cellsLeft = contentX();
			cellsRight = contentRight();
			cellsTop = viewTop();
			cellsTight = tight;
			cellsPreview = preview;
			cellsFolds = foldsVersion;
			cellsLabels = labelsVersion;
			cellsOrders = orders;
			cellsW = width;
			cellsH = height;
		}
		rowsHeight = cellsHeight;
		return cellsList;
	}

	private List<Cell> cellsList;
	private List<Setting> cellsRows;
	private Mod cellsMod;
	private int cellsScroll, cellsLeft, cellsRight, cellsTop, cellsFolds, cellsLabels, cellsOrders, cellsHeight, cellsW, cellsH;
	private boolean cellsTight, cellsPreview;
	/** Goes up whenever a fold opens or closes (OPEN_FOLDS changes only through toggle and unfold). */
	private static int foldsVersion;

	/**
	 * Where every option of the selected mod goes. A mod with many options gets the sections General and Colour,
	 * and two columns when the area is wide enough.
	 */
	private List<Cell> buildCells() {
		List<Cell> out = new ArrayList<>();
		int left = contentX(), full = contentRight() - left, top = viewTop() - rowScroll, y = top;
		if (themeView()) y += PREVIEW_H; // the palette cards come first
		if (hudPreview() != null) y += hudPreviewH() + SP_M; // a HUD mod: its element, live, first
		// The page: the mod's own options first (General / Colour when there are many), then its Advanced options
		// (folded), then the HUD style every element shares (folded), with the rarely used style options in a
		// further fold. Folding is remembered per mod; nothing is removed and no setting id changes.
		List<Setting> own = new ArrayList<>(), colours = new ArrayList<>(), advanced = new ArrayList<>(),
				style = new ArrayList<>(), more = new ArrayList<>();
		// Parts that were mods of their own (Setting.section): each its switch, then a fold with its options.
		java.util.Map<String, List<Setting>> parts = new java.util.LinkedHashMap<>();
		for (Setting s : selected.settings) {
			if (s instanceof Setting.Hidden) continue;
			switch (group(s)) {
				case STYLE -> style.add(s);
				case MORE_STYLE -> more.add(s);
				case ADVANCED -> advanced.add(s);
				case SECTION -> parts.computeIfAbsent(s.section, k -> new ArrayList<>()).add(s);
				default -> (s instanceof Setting.Color ? colours : own).add(s);
			}
		}
		boolean sections = own.size() + colours.size() > 6;
		if (!sections) {
			own.addAll(colours); // a short page keeps its options in their own order, without headings
			own.sort(java.util.Comparator.comparingInt(selected.settings::indexOf));
			colours.clear();
		}
		int cols = full >= 300 ? 2 : 1;
		if (sections && !own.isEmpty()) y = heading(out, null, "section.general", 0, left, y, full);
		y = place(out, own, left, y, full, sections ? cols : 1);
		if (!colours.isEmpty()) y = heading(out, null, "section.colour", 0, left, y, full);
		// The Colour section is one column: its rows carry a label, a swatch and a code, and need the width.
		y = place(out, colours, left, y, full, 1);
		for (var part : parts.entrySet()) {
			List<Setting> inner = new ArrayList<>(part.getValue());
			Setting toggle = null;
			for (Setting s : inner) if (s.id.equals(part.getKey())) toggle = s;
			if (toggle != null) {
				inner.remove(toggle);
				if (!out.isEmpty()) y += SECTION_GAP;
				y = place(out, List.of(toggle), left, y, full, 1);
			}
			if (inner.isEmpty()) continue;
			Setting.Action fold = sectionFold(part.getKey());
			y = heading(out, fold, "section." + part.getKey(), inner.size(), left, y, full);
			if (isOpen(fold)) y = place(out, inner, left, y, full, cols);
		}
		if (!advanced.isEmpty()) {
			y = heading(out, foldAdvanced, "section.advanced", advanced.size(), left, y, full);
			if (isOpen(foldAdvanced)) y = place(out, advanced, left, y, full, cols);
		}
		if (!style.isEmpty() || !more.isEmpty()) {
			y = heading(out, foldStyle, "section.style", style.size() + more.size(), left, y, full);
			if (isOpen(foldStyle)) {
				y = place(out, style, left, y, full, cols);
				if (!more.isEmpty()) {
					y = heading(out, foldMore, "section.more_style", more.size(), left, y, full);
					if (isOpen(foldMore)) y = place(out, more, left, y, full, cols);
				}
			}
		}
		rowsHeight = y - top;
		return out;
	}

	/** A section title (fold null) or a fold that opens and closes its section; returns the y under it. */
	private int heading(List<Cell> out, Setting.Action fold, String key, int count, int left, int y, int w) {
		if (!out.isEmpty()) y += SECTION_GAP; // a section after another gets room above its title
		out.add(new Cell(fold, Ui.tr(key), left, y, w, count, HEAD_H));
		return y + HEAD_H + SP_XS;
	}

	/**
	 * Lays rows out in cols columns (left to right, then down); returns the y under the last row. A row of chips
	 * (multi-select, order) takes a line of its own across the full width, and its chips wrap under its label when
	 * they do not fit beside it, so they never run over the next column.
	 */
	private int place(List<Cell> out, List<Setting> part, int left, int y, int full, int cols) {
		if (part.isEmpty()) return y;
		int c = part.size() < 2 ? 1 : cols, cw = (full - (c - 1) * COLUMN_GAP) / c, col = 0, inset = (ROW_H - ROW_IN) / 2;
		for (Setting s : part) {
			if (chipRow(s)) {
				if (col > 0) y += ROW_H;
				col = 0;
				int h = MenuLayout.chipsHeight(chipRects(s, left, full), ROW_IN, ROW_IN, CHIP_LINE);
				out.add(new Cell(s, null, left, y + inset, full, 0, h));
				y += h + 2 * inset;
				continue;
			}
			out.add(new Cell(s, null, left + col * (cw + COLUMN_GAP), y + inset, cw, 0, ROW_IN));
			if (++col == c) {
				col = 0;
				y += ROW_H;
			}
		}
		return col > 0 ? y + ROW_H : y;
	}

	/** A line of wrapped chips: a chip and the gap under it. */
	private static final int CHIP_LINE = BUTTON_H + SP_XS;

	private static boolean chipRow(Setting s) {
		return s instanceof Setting.Multi || s instanceof Setting.Order;
	}

	private static List<String> chipValues(Setting s) {
		return s instanceof Setting.Multi m ? List.of(m.options) : ((Setting.Order) s).items;
	}

	/**
	 * Where a chip row's chips go, each {x, dy, w}: on the label's line when they fit after it (room is kept for the
	 * changed dot, so a click never moves them), else on lines under it.
	 */
	private static int[][] chipRects(Setting s, int x, int w) {
		List<String> values = chipValues(s);
		int[] widths = new int[values.size()];
		for (int i = 0; i < widths.length; i++) widths[i] = Ui.width(choiceLabel(values.get(i)), Ui.CAPS) + 12;
		int labelEnd = x + 10 + Ui.width(settingLabel(s.name), Ui.UI) + SP_S;
		return MenuLayout.chips(widths, x, x + w, labelEnd, SP_XS, 3, ROW_IN, CHIP_LINE);
	}

	// ---- the folds of an options page ----

	private static final int OWN = 0, ADVANCED = 1, STYLE = 2, MORE_STYLE = 3, SECTION = 4;
	/** Open folds, as "mod id#fold": kept for the session, so a page comes back as it was left. Folded by default. */
	private static final java.util.Set<String> OPEN_FOLDS = new java.util.HashSet<>();
	// The folds are rows like options (Tab / arrows reach them, Enter or a click opens them); they store nothing.
	private final Setting.Action foldAdvanced = new Setting.Action("advanced", "Advanced", "", () -> {});
	private final Setting.Action foldStyle = new Setting.Action("style", "Style", "", () -> {});
	private final Setting.Action foldMore = new Setting.Action("more_style", "More style", "", () -> {});

	/** The fold of each section (Setting.section), made once per section id so focus and Enter find the same row. */
	private final java.util.Map<String, Setting.Action> sectionFolds = new java.util.HashMap<>();

	private Setting.Action sectionFold(String section) {
		return sectionFolds.computeIfAbsent(section, id -> new Setting.Action("section_" + id, id, "", () -> {}));
	}

	private boolean isFold(Setting s) {
		return s == foldAdvanced || s == foldStyle || s == foldMore || (s instanceof Setting.Action a && sectionFolds.containsValue(a));
	}

	private boolean isOpen(Setting.Action fold) {
		return OPEN_FOLDS.contains(selected.id + "#" + fold.id);
	}

	private void toggle(Setting.Action fold) {
		String k = selected.id + "#" + fold.id;
		if (!OPEN_FOLDS.remove(k)) OPEN_FOLDS.add(k);
		foldsVersion++;
		Ui.sound("press");
	}

	/** Which part of the selected mod's page an option is on. */
	private int group(Setting s) {
		// The mod's HUD elements: itself when it is one, and its indicator (no array: this runs for every row each frame).
		int g = styleGroup(selected instanceof net.newgen.client.core.HudMod hm ? hm : null, s);
		if (g < 0) g = styleGroup(selected.hud, s);
		return g >= 0 ? g : s.section != null ? SECTION : s.advanced ? ADVANCED : OWN;
	}

	/** STYLE or MORE_STYLE when s is one of h's shared style options (or its Apply to all / Copy from), else -1. */
	static int styleGroup(net.newgen.client.core.HudMod h, Setting s) {
		if (h == null) return -1;
		// The look every element shares, most used first: scale, text, background, border; Apply to all / Copy from.
		if (s == h.scale || s == h.textColor || s == h.textShadow || s == h.background || s == h.bgColor || s == h.border || s == h.borderColor)
			return STYLE;
		if (s == h.labelText || h.style.contains(s)) return MORE_STYLE;
		if (s instanceof Setting.Action && (s.id.endsWith("apply_all") || s.id.endsWith("copy_from"))) return STYLE;
		return -1;
	}

	/** Opens the folds an option is in (a search result inside one). */
	private void unfold(Setting s) {
		int g = group(s);
		if (g == ADVANCED) OPEN_FOLDS.add(selected.id + "#" + foldAdvanced.id);
		if (g == STYLE || g == MORE_STYLE) OPEN_FOLDS.add(selected.id + "#" + foldStyle.id);
		if (g == MORE_STYLE) OPEN_FOLDS.add(selected.id + "#" + foldMore.id);
		if (g == SECTION && !s.id.equals(s.section)) OPEN_FOLDS.add(selected.id + "#" + sectionFold(s.section).id);
		foldsVersion++;
	}

	/** A fold's arrow: right when closed, down when open (5 units, drawn with fills: no glyph needed). */
	private static void caret(GuiGraphics g, int x, int y, boolean open, int color) {
		if (open) {
			g.fill(x, y + 1, x + 5, y + 2, color);
			g.fill(x + 1, y + 2, x + 4, y + 3, color);
			g.fill(x + 2, y + 3, x + 3, y + 4, color);
		} else {
			g.fill(x + 1, y, x + 2, y + 5, color);
			g.fill(x + 2, y + 1, x + 3, y + 4, color);
			g.fill(x + 3, y + 2, x + 4, y + 3, color);
		}
	}

	private static String keyName(Setting.Key key) {
		if (key.isMouse()) return InputConstants.Type.MOUSE.getOrCreate(key.value - Setting.Key.MOUSE).getDisplayName().getString();
		return key.value < 0 ? Ui.tr("key.none") : InputConstants.Type.KEYSYM.getOrCreate(key.value).getDisplayName().getString();
	}

	// ---- drawing ----

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		// The game's own blur (strength follows Options > Accessibility > Menu Background Blur), no dark overlay.
		if (minecraft.level == null && !VideoBackground.render(g, width, height)) renderPanorama(g, delta);
		renderBlurredBackground(g);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		Ui.panel(g, px, py, pw, ph);
		g.fill(px + 1, py + header, px + pw - 1, py + header + 1, FAINT);

		// Header: icon and name, the two tabs, the close button.
		Ui.icon(g, px + pad, py + (header - 14) / 2, 14);
		if (tabs().wordmark()) Ui.text(g, "NewGen", px + pad + 18, py + (header - 7) / 2, Ui.TEXT, Ui.TITLE);
		tip = null;
		// Mods, Options, Theme, Keybinds: always all four; a narrow header drops the word, then shows icons alone.
		MenuLayout.Tabs tabs = tabs();
		String[] labels = tabLabels();
		for (int i = 0; i < labels.length; i++) {
			boolean over = Ui.inside(mouseX, mouseY, tabs.x()[i], headY(), tabs.w()[i], BUTTON_H);
			boolean current = i == 0 ? !themeView() : i == 2 && themeView();
			int glyph = i == 0 && !tabs.icon()[i] ? -1 : TAB_GLYPHS[i];
			Ui.button(g, tabs.x()[i], headY(), tabs.w()[i], BUTTON_H, tabs.icon()[i] ? "" : labels[i], glyph, over ? 1f : 0f,
					current ? Ui.SELECTED : Ui.DARK, Ui.CAPS);
			if (over && tabs.icon()[i]) tip = labels[i];
		}
		// Profiles and the notifications bell sit left of the close button.
		Ui.button(g, profilesX(), headY(), BUTTON_H, BUTTON_H, "", Ui.I_USER, Ui.inside(mouseX, mouseY, profilesX(), headY(), BUTTON_H, BUTTON_H) ? 1f : 0f, Ui.DARK, Ui.CAPS);
		if (Ui.inside(mouseX, mouseY, profilesX(), headY(), BUTTON_H, BUTTON_H)) tip = Ui.tr("profiles");
		Overlay.bell(g, bellX(), headY(), BUTTON_H, mouseX, mouseY);
		if (Ui.inside(mouseX, mouseY, bellX(), headY(), BUTTON_H, BUTTON_H)) tip = Ui.tr("notes");
		Ui.button(g, right() - BUTTON_H, headY(), BUTTON_H, BUTTON_H, "", Ui.I_CLOSE,
				Ui.inside(mouseX, mouseY, right() - BUTTON_H, headY(), BUTTON_H, BUTTON_H) ? 1f : 0f, Ui.DARK, Ui.CAPS);

		// Left column: the categories with their counts, and Edit HUD layout at its foot (not on the Theme tab).
		int sx = px + pad;
		if (!themeView()) {
		Ui.round(g, sx, barY() - 2, SIDE_W, py + ph - pad - (barY() - 2), Ui.R_MD, Ui.CARD);
		int[] counts = tabCounts(); // counted again only when a mod changes state (it was one pass per tab each frame)
		for (int t = 0; t < TABS.length; t++) {
			int y = sideRowY(t);
			boolean on = selected == null && t == tab, over = Ui.inside(mouseX, mouseY, sx + 2, y, SIDE_W - 4, sideRow());
			if (on || over) Ui.round(g, sx + 2, y, SIDE_W - 4, sideRow(), Ui.R_SM, on ? Ui.SELECTED : Ui.HOVER);
			if (on) Ui.round(g, sx + 2, y + 4, 2, sideRow() - 8, 1, Ui.ACCENT); // the accent as a small mark
			Ui.glyph(g, TAB_ICONS[t], sx + 7, y + (sideRow() - 8) / 2, 8, on ? Ui.TEXT : Ui.DIM);
			Ui.text(g, Ui.tr("tab." + TABS[t].toLowerCase()), sx + 20, y + (sideRow() - 6) / 2, on ? Ui.TEXT : Ui.SOFT, Ui.CAPS);
			String n = number(counts[t]);
			Ui.text(g, n, sx + SIDE_W - 7 - Ui.width(n, Ui.UI), y + (sideRow() - 6) / 2, Ui.DIM, Ui.UI);
		}
		// All on / All off for the tab shown (asks first, then offers Undo).
		if (selected == null) {
			int[] on = bulkRect(0), off = bulkRect(1);
			button(g, on[0], on[1], on[2], Ui.tr("mods.all_on"), mouseX, mouseY, Ui.DARK);
			button(g, off[0], off[1], off[2], Ui.tr("mods.all_off"), mouseX, mouseY, Ui.DARK);
		}
		// Without a world there is no HUD to arrange.
		if (minecraft.level != null) {
			int by = editY();
			String edit = Ui.tr("hud.edit");
			Ui.button(g, sx + 4, by, SIDE_W - 8, BUTTON_H, edit, Ui.I_LAYOUT,
					Ui.inside(mouseX, mouseY, sx + 4, by, SIDE_W - 8, BUTTON_H) ? 1f : 0f, Ui.DARK, Ui.CAPS);
		}
		}

		boolean hot = inView(mouseY);
		int content;
		if (selected == null) {
			for (int i = 0; i < STATES.length; i++) {
				String label = Ui.tr(STATES[i]);
				Ui.button(g, stateX(i), barY(), stateW(i), BUTTON_H, label, Ui.inside(mouseX, mouseY, stateX(i), barY(), stateW(i), BUTTON_H),
						i == state ? Ui.SELECTED : Ui.DARK, Ui.CAPS);
			}
			Ui.button(g, sortX(), barY(), sortW(), BUTTON_H, Ui.tr(SORTS[sort]), Ui.I_SORT,
					Ui.inside(mouseX, mouseY, sortX(), barY(), sortW(), BUTTON_H) ? 1f : 0f, Ui.DARK, Ui.CAPS);
			if (Ui.inside(mouseX, mouseY, sortX(), barY(), sortW(), BUTTON_H)) tip = Ui.tr("sort.tip");
			int fx = searchX(), fw = right() - fx;
			if (fw >= 40) {
				field(g, fx, barY(), fw, !search.isEmpty());
				Ui.glyph(g, Ui.I_SEARCH, fx + 5, barY() + 3, 8, Ui.DIM);
				if (search.isEmpty()) Ui.text(g, Ui.fit(Ui.tr("search.all"), fw - 24, Ui.UI, false), fx + 17, barY() + 3, Ui.DIM, Ui.UI);
				else {
					String shown = Ui.fit(selectAll() && typing == null ? search : search + "_", fw - 24, Ui.UI, true);
					if (selectAll() && typing == null) Ui.selection(g, fx + 17, barY() + 3, Ui.width(shown, Ui.UI));
					Ui.text(g, shown, fx + 17, barY() + 3, Ui.TEXT, Ui.UI);
				}
			}

			List<Mod> list = shown();
			List<Hit> hits = hits();
			content = (list.size() + columns - 1) / columns * (CARD_H + GAP) - GAP;
			if (!hits.isEmpty()) content = Math.max(0, content + GAP) + HEAD_H + hits.size() * RESULT_H;
			gridGoal = limit(gridGoal, content);
			gridScroll = limit(Overlay.approach(gridScroll, gridGoal), content);
			if (viewBottom() > viewTop()) g.enableScissor(contentX(), viewTop(), right(), viewBottom());
			for (int i = 0; i < list.size(); i++) {
				int y = cardY(i);
				if (y + CARD_H > viewTop() && y < viewBottom()) card(g, list.get(i), cardX(i), y, hot ? mouseX : -1, mouseY);
				if (i == focus && y + CARD_H > viewTop() && y < viewBottom()) Ui.ring(g, cardX(i) - 1, y - 1, cardW() + 2, CARD_H + 2, Ui.R_MD + 1, Ui.ACCENT);
			}
			if (!hits.isEmpty()) {
				// Options of every mod that match: "Mod  ›  Option", a click opens that mod with the option in view.
				int hy = hitsTop(list.size()), x0 = contentX(), x1 = contentRight();
				String head = Ui.tr("search.options") + "  " + hits.size();
				Ui.text(g, head, x0, hy + 4, Ui.TEXT, Ui.CAPS);
				g.fill(x0 + Ui.width(head, Ui.CAPS) + 6, hy + 7, x1, hy + 8, FAINT);
				hy += HEAD_H;
				for (Hit h : hits) {
					if (hy + RESULT_H > viewTop() && hy < viewBottom()) {
						boolean over = hot && Ui.inside(mouseX, mouseY, x0, hy, x1 - x0, RESULT_H);
						if (over) Ui.round(g, x0, hy, x1 - x0, RESULT_H, Ui.R_SM, Ui.HOVER);
						String mod = modName(h.mod);
						Ui.highlighted(g, Ui.fit(mod, (x1 - x0) / 2, Ui.UI, false), x0 + 5, hy + 4, Ui.DIM, Ui.UI, search);
						int ox = x0 + 5 + Math.min(Ui.width(mod, Ui.UI), (x1 - x0) / 2) + 6;
						Ui.text(g, "›", ox, hy + 4, Ui.DIM, Ui.UI);
						Ui.highlighted(g, Ui.fit(settingLabel(h.setting.name), x1 - ox - 16, Ui.UI, false), ox + 9, hy + 4, Ui.TEXT, Ui.UI, search);
					}
					hy += RESULT_H;
				}
			}
			if (viewBottom() > viewTop()) {
				Overlay.fades(g, contentX(), viewTop(), right(), viewBottom(), gridScroll, content - (viewBottom() - viewTop()));
				g.disableScissor();
			}
			if (list.isEmpty() && hits.isEmpty()) {
				// An empty result says what to do next.
				Ui.centered(g, search.isEmpty() ? Ui.tr("mods.none") : Ui.trf("mods.none_query", search), (contentX() + right()) / 2, viewTop() + 12, Ui.SOFT, Ui.UI);
				Ui.centered(g, Ui.tr(search.isEmpty() ? "mods.none.tab" : "mods.none.hint"), (contentX() + right()) / 2, viewTop() + 26, Ui.DIM, Ui.UI);
			}
		} else {
			// The options of one mod: back, its name and its switch; its description under them.
			int bx = contentX(), by = barY();
			if (!themeView()) Ui.button(g, bx, by, BUTTON_H, BUTTON_H, "", Ui.I_BACK, Ui.inside(mouseX, mouseY, bx, by, BUTTON_H, BUTTON_H) ? 1f : 0f, Ui.DARK, Ui.CAPS);
			// The mod's icon leads its name in the header.
			int iconX = themeView() ? bx : bx + BUTTON_H + 6;
			boolean hasIcon = Ui.modIcon(g, selected.id, iconX, by, 14, Ui.TEXT);
			int nameX = iconX + (hasIcon ? 18 : 2), toggleX = right() - PILL_W;
			boolean compact = compactFoot();
			int nameEnd = compact ? headActionX(0) - SP_S : themeView() ? right() : toggleX - SP_S;
			Ui.text(g, Ui.fit(modName(selected), nameEnd - nameX, Ui.TITLE, false), nameX, by + 3, Ui.TEXT, Ui.TITLE);
			if (compact) {
				// Reset and Edit in HUD editor as icons left of the switch; their names show as tooltips.
				boolean overReset = Ui.inside(mouseX, mouseY, headActionX(0), by, BUTTON_H, BUTTON_H);
				Ui.button(g, headActionX(0), by, BUTTON_H, BUTTON_H, "", Ui.I_RESET, overReset ? 1f : 0f, Ui.DARK, Ui.CAPS);
				if (overReset) tip = Ui.tr("reset");
				if (canEditHud()) {
					boolean overEdit = Ui.inside(mouseX, mouseY, headActionX(1), by, BUTTON_H, BUTTON_H);
					Ui.button(g, headActionX(1), by, BUTTON_H, BUTTON_H, "", Ui.I_LAYOUT, overEdit ? 1f : 0f, Ui.DARK, Ui.CAPS);
					if (overEdit) tip = Ui.tr("card.edit_hud");
				}
			}
			if (!themeView()) Ui.toggle(g, toggleX, by + 2, selected.enabled, Ui.inside(mouseX, mouseY, toggleX - 4, by, PILL_W + 4, BUTTON_H));
			Ui.text(g, Ui.fit(modDescription(selected), right() - bx, Ui.UI, false), bx, by + BUTTON_H + 5, Ui.DIM, Ui.UI);

			List<Cell> cells = cells();
			content = rowsHeight;
			List<Setting> focusRows = rows(); // once per layout (it was rebuilt every frame)
			rowGoal = limit(rowGoal, content);
			int next = limit(Overlay.approach(rowScroll, rowGoal), content);
			if (rowScroll != next) {
				rowScroll = next;
				cells = cells();
			}
			if (viewBottom() > viewTop()) g.enableScissor(contentX() - 4, viewTop(), right(), viewBottom());
			if (themeView()) previews(g, contentX(), viewTop() - rowScroll, hot ? mouseX : -1, mouseY);
			if (hudPreview() != null) hudStrip(g, contentX(), viewTop() - rowScroll);
			for (Cell cell : cells) {
				if (cell.y + cell.h <= viewTop() || cell.y >= viewBottom()) continue;

				boolean focused = cell.setting != null && rowMod == selected && rowFocus >= 0 && rowFocus < focusRows.size() && focusRows.get(rowFocus) == cell.setting;
				if (cell.heading == null) {
					row(g, cell, hot ? mouseX : -1, mouseY);
					if (focused) Ui.ring(g, cell.x - 3, cell.y + 1, cell.w + 6, cell.h - 2, Ui.R_SM, Ui.ACCENT);
				} else if (cell.setting instanceof Setting.Action fold) {
					// A fold: arrow, title, how many options it holds, a rule; the whole line opens and closes it.
					boolean open = isOpen(fold), over = hot && Ui.inside(mouseX, mouseY, cell.x - 3, cell.y, cell.w + 6, HEAD_H);
					if (over) Ui.round(g, cell.x - 3, cell.y, cell.w + 6, HEAD_H, Ui.R_SM, Ui.HOVER);
					boolean sub = fold == foldMore;
					int tx = cell.x + (sub ? SP_M : 0);
					caret(g, tx, cell.y + 5, open, over ? Ui.TEXT : Ui.DIM);
					tx += 9;
					Ui.text(g, cell.heading, tx, cell.y + 4, sub ? Ui.SOFT : Ui.TEXT, Ui.CAPS);
					tx += Ui.width(cell.heading, Ui.CAPS) + 6;
					String n = number(cell.count);
					Ui.text(g, n, tx, cell.y + 4, Ui.DIM, Ui.UI);
					g.fill(tx + Ui.width(n, Ui.UI) + 6, cell.y + 7, cell.x + cell.w, cell.y + 8, FAINT);
					if (over) tip = Ui.tr(open ? "section.fold.hide" : "section.fold.show");
					if (focused) Ui.ring(g, cell.x - 3, cell.y, cell.w + 6, HEAD_H, Ui.R_SM, Ui.ACCENT);
				} else {
					Ui.text(g, cell.heading, cell.x, cell.y + 4, Ui.TEXT, Ui.CAPS);
					g.fill(cell.x + Ui.width(cell.heading, Ui.CAPS) + 6, cell.y + 7, cell.x + cell.w, cell.y + 8, FAINT);
				}
			}
			if (viewBottom() > viewTop()) {
				Overlay.fades(g, contentX() - 4, viewTop(), right(), viewBottom(), rowScroll, content - (viewBottom() - viewTop()));
				g.disableScissor();
			}
			if (selected.settings.isEmpty()) Ui.centered(g, Ui.tr("options.none"), (contentX() + right()) / 2, viewTop() + 8, Ui.DIM, Ui.UI);
			if (!compact) {
				button(g, contentX(), footY(), resetW(), Ui.tr("reset"), mouseX, mouseY, Ui.DARK);
				if (canEditHud()) {
					int ex = contentX() + resetW() + SP_S;
					Ui.button(g, ex, footY(), editW(), BUTTON_H, Ui.tr("card.edit_hud"), Ui.I_LAYOUT,
							Ui.inside(mouseX, mouseY, ex, footY(), editW(), BUTTON_H) ? 1f : 0f, Ui.DARK, Ui.CAPS);
				}
			}
		}

		int viewH = viewBottom() - viewTop(), max = content - viewH;
		if (max > 0) {
			int scroll = selected == null ? gridScroll : rowScroll, h = Math.max(8, viewH * viewH / content);
			int y = viewTop() + (viewH - h) * scroll / max;
			// Shown while scrolling (fading 600 ms after it stops) or while the mouse is near it.
			long now = System.currentTimeMillis();
			if (scroll != barScroll) {
				barScroll = scroll;
				barAt = now;
			}
			boolean near = Ui.inside(mouseX, mouseY, right() - 12, viewTop(), 16, viewH);
			float k = near ? 1f : Math.max(0f, Math.min(1f, 1 - (now - barAt - 600) / 300f));
			if (k > 0) {
				Ui.round(g, right() - 3, viewTop(), 3, viewH, 1, Math.round(0x18 * k) << 24 | 0xFFFFFF);
				Ui.round(g, right() - 3, y, 3, h, 1, Math.round(0x80 * k) << 24 | 0xFFFFFF);
			}
		}
		if (menuMod != null) cardMenu(g, mouseX, mouseY);
		Overlay.tooltip(g, Overlay.confirming() || menuMod != null ? null : tip, mouseX, mouseY, width, height);
		Overlay.renderToasts(g, width, height, mouseX, mouseY);
		Overlay.renderNotes(g, mouseX, mouseY);
		Overlay.renderConfirm(g, width, height, mouseX, mouseY);
	}

	private int bellX() {
		return right() - BUTTON_H * 2 - 4;
	}

	private int profilesX() {
		return bellX() - BUTTON_H - 4;
	}

	// ---- a card's right-click menu ----

	private List<String> menuItems() {
		List<String> items = new ArrayList<>();
		if (minecraft.level != null && (menuMod instanceof net.newgen.client.core.HudMod || menuMod.hud != null)) items.add("card.edit_hud");
		items.add("card.copy_id");
		items.add(Mods.favourites.contains(menuMod.id) ? "card.unfavourite" : "card.favourite");
		items.add(Mods.hidden.contains(menuMod.id) ? "card.unhide" : "card.hide");
		return items;
	}

	private static final int MENU_W = 130, MENU_ROW = 14;

	private int menuLeft() {
		return Math.min(menuX, width - MENU_W - 2);
	}

	private int menuTop() {
		return Math.min(menuY, height - menuItems().size() * MENU_ROW - 6);
	}

	private void cardMenu(GuiGraphics g, int mouseX, int mouseY) {
		g.nextStratum();
		List<String> items = menuItems();
		int x = menuLeft(), y = menuTop(), h = items.size() * MENU_ROW + 4;
		Ui.round(g, x, y, MENU_W, h, Ui.R_SM, Ui.GLASS);
		Ui.round(g, x, y, MENU_W, h, Ui.R_SM, 0x60000000);
		Ui.ring(g, x, y, MENU_W, h, Ui.R_SM, Ui.LINE);
		for (int i = 0; i < items.size(); i++) {
			int ry = y + 2 + i * MENU_ROW;
			if (Ui.inside(mouseX, mouseY, x + 2, ry, MENU_W - 4, MENU_ROW)) Ui.round(g, x + 2, ry, MENU_W - 4, MENU_ROW, Ui.R_SM, Ui.HOVER);
			String item = items.get(i);
			int icon = switch (item) {
				case "card.edit_hud" -> Ui.I_LAYOUT;
				case "card.copy_id" -> Ui.I_COPY;
				case "card.favourite" -> Ui.I_STAR;
				case "card.unfavourite" -> Ui.I_STAR_ON;
				default -> Ui.I_HIDDEN;
			};
			Ui.glyph(g, icon, x + 7, ry + 3, 8, Ui.SOFT);
			Ui.text(g, Ui.tr(item), x + 20, ry + 4, Ui.TEXT, Ui.UI);
		}
	}

	// ---- Theme: the palettes as small live cards ----

	private static final int PREVIEW_H = 52;

	private Setting setting(String id) {
		for (Setting s : selected.settings) if (s.id.equals(id)) return s;
		return null;
	}

	/** The palettes plus Custom: name and its accent, panel and button colours. */
	private List<Object[]> previewPalettes() {
		List<Object[]> out = new ArrayList<>();
		for (Ui.Palette p : Ui.PALETTES) out.add(new Object[]{p.name(), p.accent(), p.glass(), p.dark()});
		if (setting("custom_accent") instanceof Setting.Color a && setting("custom_glass") instanceof Setting.Color gl
				&& setting("custom_buttons") instanceof Setting.Color b)
			out.add(new Object[]{net.newgen.client.mods.ThemeMod.CUSTOM, a.current(), gl.value, b.value});
		return out;
	}

	private int previewW(int n) {
		return (contentRight() - contentX() - (n - 1) * GAP) / n;
	}

	/** The palette card under the mouse, or null. */
	private String previewAt(double mx, double my) {
		List<Object[]> list = previewPalettes();
		int w = previewW(list.size()), top = viewTop() - rowScroll;
		for (int i = 0; i < list.size(); i++)
			if (Ui.inside(mx, my, contentX() + i * (w + GAP), top, w, PREVIEW_H - 8)) return (String) list.get(i)[0];
		return null;
	}

	/** Each card is the palette in miniature: its panel glass with a button and an on switch in its accent. */
	private void previews(GuiGraphics g, int x0, int y, int mouseX, int mouseY) {
		List<Object[]> list = previewPalettes();
		Setting chosen = setting("palette");
		String current = chosen instanceof Setting.Choice c ? c.value : "";
		int w = previewW(list.size()), h = PREVIEW_H - 8;
		for (int i = 0; i < list.size(); i++) {
			Object[] p = list.get(i);
			int x = x0 + i * (w + GAP), accent = (int) p[1];
			boolean on = p[0].equals(current), over = Ui.inside(mouseX, mouseY, x, y, w, h);
			Ui.round(g, x, y, w, h, Ui.R_MD, (int) p[2]);
			if (over) Ui.round(g, x, y, w, h, Ui.R_MD, Ui.HOVER);
			Ui.round(g, x + 6, y + 6, Math.max(8, w - 36), 9, Ui.R_SM, (int) p[3]);
			// the switch, on, in that accent
			int sx = x + w - 24;
			Ui.round(g, sx, y + 6, 18, 9, 4, accent);
			Ui.round(g, sx + 10, y + 7, 7, 7, 3, Ui.INK);
			Ui.round(g, x + 6, y + 20, 3, 8, 1, accent);
			Ui.text(g, Ui.fit(choiceLabel((String) p[0]), w - 18, Ui.CAPS, false), x + 12, y + 21, Ui.TEXT, Ui.CAPS);
			Ui.ring(g, x, y, w, h, Ui.R_MD, on ? 0xE6FFFFFF : Ui.LINE);
			if (over) tip = Ui.tr("theme.preview.tip");
		}
	}

	// ---- HUD mod pages: the element itself, live, at the top ----

	private static final int HUD_PREVIEW_H = 48;

	/** The preview strip's height: 48, or 36 when the GUI has little room, so the options under it keep their rows. */
	private int hudPreviewH() {
		return tight ? 36 : HUD_PREVIEW_H;
	}

	/** The element a HUD mod's page previews (in a world only: the element reads the player), or null. */
	private net.newgen.client.core.HudMod hudPreview() {
		if (selected == null || themeView() || minecraft.level == null) return null;
		return selected instanceof net.newgen.client.core.HudMod h ? h : selected.hud;
	}

	/** Draws the element centred in a strip, shrunk to fit; every option change shows at once. */
	private void hudStrip(GuiGraphics g, int x0, int y) {
		net.newgen.client.core.HudMod h = hudPreview();
		int w = contentRight() - x0, sh = hudPreviewH() - 8;
		Ui.round(g, x0, y, w, sh, Ui.R_MD, 0x30000000);
		Ui.ring(g, x0, y, w, sh, Ui.R_MD, Ui.LINE);
		Ui.text(g, Ui.tr("hud.preview"), x0 + 6, y + 4, Ui.DIM, Ui.CAPS);
		boolean was = net.newgen.client.core.HudMod.editing;
		net.newgen.client.core.HudMod.editing = true; // an element with nothing to show draws its name
		try {
			float s = h.height <= 0 ? 1f : Math.min(1f, Math.min((sh - 10) / (float) h.height, (w - 20) / (float) Math.max(1, h.width)));
			g.pose().pushMatrix();
			g.pose().translate(x0 + w / 2f, y + sh / 2f + 2);
			g.pose().scale(s, s);
			// render() places the element at its HUD position (left, top, from the last frame): move that to the centre.
			g.pose().translate(-h.width / 2f - h.left, -h.height / 2f - h.top);
			h.render(g, minecraft);
			g.pose().popMatrix();
		} finally {
			net.newgen.client.core.HudMod.editing = was;
		}
	}

	/** A HUD mod's page (in a world) has "Edit in HUD editor" next to Reset. */
	private boolean canEditHud() {
		return selected != null && !themeView() && minecraft.level != null && (selected instanceof net.newgen.client.core.HudMod || selected.hud != null);
	}

	/** Opens the HUD editor with the mod's element selected (turned on first, or it would not be there). */
	private void editInHud(Mod mod) {
		menuMod = null;
		net.newgen.client.core.HudMod hud = mod instanceof net.newgen.client.core.HudMod h ? h : mod.hud;
		mod.enabled = true;
		if (mod.showHud != null) mod.showHud.value = true;
		saveChange(mod);
		minecraft.setScreen(new HubScreen(hud));
	}

	private void menuClick(double mx, double my) {
		List<String> items = menuItems();
		int x = menuLeft(), y = menuTop();
		Mod mod = menuMod;
		menuMod = null;
		for (int i = 0; i < items.size(); i++) {
			if (!Ui.inside(mx, my, x + 2, y + 2 + i * MENU_ROW, MENU_W - 4, MENU_ROW)) continue;
			switch (items.get(i)) {
				case "card.edit_hud" -> editInHud(mod);
				case "card.copy_id" -> {
					minecraft.keyboardHandler.setClipboard(mod.id);
					Overlay.toast(Ui.tr("toast.copied") + " " + mod.id, null);
				}
				case "card.favourite", "card.unfavourite" -> {
					if (!Mods.favourites.remove(mod.id)) Mods.favourites.add(mod.id);
					saveChange(selected);
				}
				default -> {
					boolean hide = !Mods.hidden.contains(mod.id);
					if (hide) Mods.hidden.add(mod.id);
					else Mods.hidden.remove(mod.id);
					saveChange(selected);
					Overlay.toast(Ui.trf(hide ? "toast.hidden" : "toast.unhidden", modName(mod)), () -> {
						if (hide) Mods.hidden.remove(mod.id);
						else Mods.hidden.add(mod.id);
						saveChange(selected);
					});
				}
			}
		}
	}

	/** All on / All off for every mod in the current tab and state filter: confirm, then an Undo toast. */
	private void bulk(boolean on) {
		List<Mod> mods = new ArrayList<>();
		for (Mod m : shown()) if (m.enabled != on) mods.add(m);
		if (mods.isEmpty()) return;
		String tabName = Ui.tr("tab." + TABS[tab].toLowerCase());
		Overlay.confirm(Ui.trf(on ? "confirm.all_on" : "confirm.all_off", mods.size(), tabName),
				Ui.tr(on ? "mods.all_on" : "mods.all_off"), () -> {
					Runnable undo = undoFor(mods);
					for (Mod m : mods) {
						m.enabled = on;
						Mods.touch(m);
					}
					saveChange(selected);
					Overlay.toast(Ui.trf(on ? "toast.all_on" : "toast.all_off", mods.size()), undo);
				});
	}

	/** One option back to its default, with Undo. */
	private void resetOne(Setting s) {
		com.google.gson.JsonElement before = s.save();
		Mod mod = selected;
		s.reset();
		saveChange(mod);
		Overlay.toast(Ui.trf("toast.reset_one", settingLabel(s.name)), () -> {
			s.load(before);
			saveChange(selected);
		});
	}

	/** The tooltip text of an option, when the lang files have one: newgen_client.tip.<mod id>.<option id>. */
	private static String tipOf(Mod mod, Setting s) {
		String key = "newgen_client.tip." + mod.id + "." + s.id;
		return net.minecraft.client.resources.language.I18n.exists(key) ? net.minecraft.client.resources.language.I18n.get(key) : null;
	}

	/** A card: the category icon and the name, then an Options strip with a gear, then the Enabled / Disabled strip. */
	/** Where a card's switch sits (centred under the name) and its star (top right). */
	private int switchX(int x) {
		return x + (cardW() - PILL_W) / 2;
	}

	private boolean onSwitch(double mx, double my, int x, int y) {
		return Ui.inside(mx, my, switchX(x) - 4, y + 38, PILL_W + 8, 16);
	}

	private boolean onStar(double mx, double my, int x, int y) {
		return Ui.inside(mx, my, x + cardW() - 15, y + 2, 13, 13);
	}

	/**
	 * A card: the mod's icon and name and its switch; a click anywhere else opens its options, right click its menu.
	 * A star (top right) when starred or hovered; a "New" tag (top left) until its options are first opened.
	 */
	private void card(GuiGraphics g, Mod mod, int x, int y, int mouseX, int mouseY) {
		int w = cardW();
		boolean over = Ui.inside(mouseX, mouseY, x, y, w, CARD_H), dragged = cardDragging && mod == pressMod;
		Ui.round(g, x, y, w, CARD_H, Ui.R_MD, Ui.CARD);
		if (mod.enabled) Ui.round(g, x, y, w, CARD_H, Ui.R_MD, 0x08FFFFFF);
		if (over && !dragged) Ui.round(g, x, y, w, CARD_H, Ui.R_MD, Ui.HOVER);
		int ink = dragged ? Ui.DIM : mod.enabled ? Ui.TEXT : Ui.DIM;
		// The mod's own icon, 16 units so its pixels stay whole; the category glyph if it has none.
		if (!Ui.modIcon(g, mod.id, x + (w - 16) / 2, y + 6, ink)) Ui.glyph(g, tabIcon(mod), x + (w - 14) / 2, y + 7, 14, ink);
		String name = Ui.fit(modName(mod), w - 10, Ui.CAPS, false);
		Ui.highlighted(g, name, x + (w - Ui.width(name, Ui.CAPS)) / 2, y + 27, mod.enabled ? Ui.TEXT : Ui.SOFT, Ui.CAPS, search);
		Ui.toggle(g, switchX(x), y + 41, mod.enabled, onSwitch(mouseX, mouseY, x, y));

		boolean fav = Mods.favourites.contains(mod.id), starHot = onStar(mouseX, mouseY, x, y);
		if (fav || over) Ui.glyph(g, fav ? Ui.I_STAR_ON : Ui.I_STAR, x + w - 13, y + 4, 9, fav ? Ui.ACCENT : starHot ? Ui.TEXT : Ui.DIM);
		if (!Mods.seen.contains(mod.id)) {
			String tag = Ui.tr("mods.new");
			int tw = Ui.width(tag, Ui.CAPS) + 6;
			Ui.round(g, x + 4, y + 4, tw, 10, Ui.R_SM, Ui.ACCENT);
			Ui.text(g, tag, x + 7, y + 6, Ui.INK, Ui.CAPS);
		}
		Ui.ring(g, x, y, w, CARD_H, Ui.R_MD, cardDragging && over && !dragged ? Ui.ACCENT : Ui.LINE);
		if (over && !cardDragging) tip = starHot ? Ui.tr(fav ? "card.unfavourite" : "card.favourite") : modDescription(mod);
	}

	private void row(GuiGraphics g, Cell cell, int mouseX, int mouseY) {
		Setting setting = cell.setting;
		int x = cell.x, y = cell.y, cr = x + cell.w, controlX = cr - fieldW(cell.w);
		if (Ui.inside(mouseX, mouseY, x - 3, y, cell.w + 6, cell.h)) Ui.round(g, x - 3, y + 1, cell.w + 6, cell.h - 2, 4, 0x10FFFFFF);

		int extra = extraRow(g, cell, mouseX, mouseY);
		if (extra >= 0) {
			label(g, cell, extra, mouseX, mouseY);
			return;
		}
		if (setting instanceof Setting.Bool bool) {
			controlX = cr - PILL_W;
			// The same switch as on the cards: blue track and knob right when on.
			Ui.toggle(g, controlX, y + 5, bool.value, Ui.inside(mouseX, mouseY, controlX - 4, y, PILL_W + 4, ROW_IN));
		} else if (setting instanceof Setting.Num num && stepper(num)) {
			// A range of six values or fewer is a stepper, like a choice: ‹ 2 ›.
			int sw = sliderW(cell.w), sx = cr - sw;
			if (Ui.inside(mouseX, mouseY, sx, y + 3, sw, BUTTON_H)) Ui.round(g, sx, y + 3, sw, BUTTON_H, 4, Ui.HOVER);
			Ui.text(g, "‹", sx + 5, y + 6, Ui.SOFT, Ui.TITLE);
			Ui.text(g, "›", cr - 5 - Ui.width("›", Ui.TITLE), y + 6, Ui.SOFT, Ui.TITLE);
			Ui.centered(g, num.text(), sx + sw / 2, y + 6, Ui.TEXT, Ui.UI);
			controlX = sx;
		} else if (setting instanceof Setting.Num num) {
			// The track, then its value at the shared right edge. The knob runs from 4 inside one end of the track to 4
			// inside the other (see the click).
			int sx = cr - sliderW(cell.w) - 30, tw = trackW(cell.w, num);
			int knob = knobX(sx, tw, num.fraction());
			Ui.round(g, sx, y + 9, tw, 3, 1, 0x70000000);
			Ui.round(g, sx, y + 9, knob - sx, 3, 1, Ui.ACCENT);
			Ui.round(g, knob - 4, y + 6, 8, 8, 4, Ui.ACCENT);
			Ui.text(g, num.text(), cr - Ui.width(num.text(), Ui.CAPS), y + 6, Ui.SOFT, Ui.CAPS);
			controlX = sx;
		} else if (setting instanceof Setting.Color color) {
			// Round swatch on a grey base, so a see-through colour looks see-through; next to it the code, which can be typed.
			int hx = cr - HEX_W, sx = hx - 5 - SWATCH;
			controlX = sx - 1;
			Ui.round(g, sx, y + 5, SWATCH, SWATCH, SWATCH / 2, 0xFF8C8C8C);
			Ui.round(g, sx, y + 5, SWATCH, SWATCH, SWATCH / 2, color.current());
			Ui.ring(g, sx - 1, y + 4, SWATCH + 2, SWATCH + 2, SWATCH / 2 + 1, 0xC0FFFFFF);
			field(g, hx, y + 3, HEX_W, color == typing);
			// Swatch (click: the colour picker), hex and opacity; typing edits the full #AARRGGBB.
			boolean sel = color == typing && selectAll();
			String shown = color == typing ? "#" + hex + (sel ? "" : "_")
					: String.format("#%06X %d%%", color.value & 0xFFFFFF, Math.round((color.value >>> 24) / 2.55f));
			shown = Ui.fit(shown, HEX_W - 10, Ui.UI, false);
			if (sel) Ui.selection(g, hx + 5, y + 6, Ui.width(shown, Ui.UI));
			Ui.text(g, shown, hx + 5, y + 6, Ui.SOFT, Ui.UI);
		} else {
			int w = cr - controlX;
			boolean active = setting == listening || setting == typing, over = Ui.inside(mouseX, mouseY, controlX, y + 3, w, BUTTON_H);
			if (setting instanceof Setting.Text text) {
				String value = text.value == null ? "" : text.value;
				field(g, controlX, y + 3, w, active);
				boolean sel = active && selectAll();
				String shown = Ui.fit(active && !sel ? value + "_" : value, w - 12, Ui.UI, true);
				if (sel) Ui.selection(g, controlX + 6, y + 6, Ui.width(shown, Ui.UI));
				Ui.text(g, shown, controlX + 6, y + 6, Ui.TEXT, Ui.UI);
			} else if (setting instanceof Setting.Choice choice) {
				// No box: the value between two blue arrows.
				if (over) Ui.round(g, controlX, y + 3, w, BUTTON_H, 4, Ui.HOVER);
				Ui.text(g, "‹", controlX + 5, y + 6, Ui.SOFT, Ui.TITLE);
				Ui.text(g, "›", cr - 5 - Ui.width("›", Ui.TITLE), y + 6, Ui.SOFT, Ui.TITLE);
				Ui.centered(g, Ui.fit(choiceLabel(choice.value), w - 30, Ui.UI, false), controlX + w / 2, y + 6, Ui.SOFT, Ui.UI);
				if (choice.id.equals("palette")) controlX = swatches(g, choice, controlX, y, mouseX, mouseY); // the label ends before them
			} else if (setting instanceof Setting.Action action) {
				Ui.button(g, controlX, y + 3, w, BUTTON_H, net.minecraft.client.resources.language.I18n.get(action.label), over, Ui.DARK, Ui.CAPS);
			} else if (setting instanceof Setting.Key key) {
				Ui.button(g, controlX, y + 3, w, BUTTON_H, key == listening ? Ui.tr("key.listening") : keyName(key), over, active ? Ui.SELECTED : Ui.DARK, Ui.CAPS);
			}
		}
		label(g, cell, controlX, mouseX, mouseY);
	}

	/** Whether an option shows the changed dot (and can be reset on its own): changed from its default, and not a button. */
	private static boolean resettable(Setting s) {
		return !(s instanceof Setting.Action) && s.changed();
	}

	/**
	 * An option's label, ending before its control. A changed option has a small accent dot before it, which turns
	 * into a reset arrow under the mouse (a click resets that one option, with Undo). Resting on the label shows its
	 * tooltip, when the lang files have one.
	 */
	private void label(GuiGraphics g, Cell cell, int end, int mouseX, int mouseY) {
		Setting s = cell.setting;
		int x = cell.x, y = cell.y;
		if (resettable(s)) {
			if (Ui.inside(mouseX, mouseY, x - 3, y, 11, ROW_IN)) {
				Ui.glyph(g, Ui.I_RESET, x - 1, y + 6, 8, Ui.TEXT);
				tip = Ui.tr("setting.reset_one");
			} else {
				Ui.round(g, x + 1, y + 8, 4, 4, 2, Ui.ACCENT);
			}
			x += 10;
		}
		String text = Ui.fit(settingLabel(s.name), end - 6 - x, Ui.UI, false);
		Ui.text(g, text, x, y + 6, Ui.SOFT, Ui.UI);
		if (Ui.inside(mouseX, mouseY, x, y, Ui.width(text, Ui.UI), ROW_IN)) {
			String t = tipOf(selected, s);
			if (t != null) tip = t;
		}
	}

	/** The palette row's swatches: one dot per preset in its accent colour, the chosen one ringed; returns where they start. */
	private static final int SWATCH_D = 8, SWATCH_GAP = 4;

	private static int swatchesX(int controlX) {
		return controlX - 8 - Ui.PALETTES.length * (SWATCH_D + SWATCH_GAP);
	}

	private int swatches(GuiGraphics g, Setting.Choice choice, int controlX, int y, int mouseX, int mouseY) {
		int x0 = swatchesX(controlX);
		for (int k = 0; k < Ui.PALETTES.length; k++) {
			int sx = x0 + k * (SWATCH_D + SWATCH_GAP), sy = y + (ROW_IN - SWATCH_D) / 2;
			boolean chosen = Ui.PALETTES[k].name().equals(choice.value), over = Ui.inside(mouseX, mouseY, sx - 1, sy - 1, SWATCH_D + 2, SWATCH_D + 2);
			Ui.round(g, sx, sy, SWATCH_D, SWATCH_D, SWATCH_D / 2, Ui.PALETTES[k].accent());
			if (chosen || over) Ui.ring(g, sx - 2, sy - 2, SWATCH_D + 4, SWATCH_D + 4, SWATCH_D / 2 + 2, chosen ? 0xE6FFFFFF : 0x66FFFFFF);
		}
		return x0;
	}

	/** The preset under the mouse on the palette row, or -1. */
	private int swatchAt(double mx, double my, int controlX, int rowY) {
		int x0 = swatchesX(controlX), sy = rowY + (ROW_IN - SWATCH_D) / 2;
		for (int k = 0; k < Ui.PALETTES.length; k++) {
			int sx = x0 + k * (SWATCH_D + SWATCH_GAP);
			if (Ui.inside(mx, my, sx - 2, sy - 2, SWATCH_D + 4, SWATCH_D + 4)) return k;
		}
		return -1;
	}

	/** A rounded button of the usual height with its label in the label face. */
	private void button(GuiGraphics g, int x, int y, int w, String label, int mouseX, int mouseY, int fill) {
		Ui.button(g, x, y, w, BUTTON_H, label, Ui.inside(mouseX, mouseY, x, y, w, BUTTON_H), fill, Ui.CAPS);
	}

	/** A rounded typing field; the outline turns blue while it holds text or is being typed into. */
	private void field(GuiGraphics g, int x, int y, int w, boolean active) {
		Ui.round(g, x, y, w, BUTTON_H, Ui.R_SM, Ui.DARK);
		Ui.ring(g, x, y, w, BUTTON_H, Ui.R_SM, active ? 0x80FFFFFF : Ui.LINE);
	}

	// ---- input ----

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x(), my = event.y();
		boolean left = event.button() == 0;
		// The overlays come first: the confirm dialog takes every click, then an open card menu, then the toasts.
		if (Overlay.clickConfirm(mx, my, width, height)) return true;
		if (Overlay.clickNotes(mx, my)) return true;
		if (event.button() == 0 && Ui.inside(mx, my, bellX(), headY(), BUTTON_H, BUTTON_H)) {
			Overlay.toggleNotes(bellX() + BUTTON_H, headY() + BUTTON_H + 4);
			return true;
		}
		if (event.button() == 0 && Ui.inside(mx, my, profilesX(), headY(), BUTTON_H, BUTTON_H)) {
			minecraft.setScreen(new ProfilesScreen(this));
			return true;
		}
		if (menuMod != null) {
			if (left) menuClick(mx, my);
			else menuMod = null;
			return true;
		}
		if (left && Overlay.clickToast(mx, my, width, height)) return true;
		if (listening != null && event.button() >= 0 && event.button() < 8) {
			listening.value = Setting.Key.MOUSE + event.button(); // a click while capturing binds that mouse button
			listening = null;
			saveChange(selected);
			return true;
		}
		if (!left && event.button() != 1) return false;
		if (left && Ui.inside(mx, my, px, py, pw, ph)) Ui.sound("press");
		// Any click ends key capture and typing; the clicked row may start it again below.
		listening = null;
		selOwner = null;
		if (typing != null) {
			typing = null;
			saveChange(selected); // clicking away from a text or colour field keeps what was typed
		}

		// Header and left column work in both views.
		if (left && Ui.inside(mx, my, right() - BUTTON_H, headY(), BUTTON_H, BUTTON_H)) {
			onClose();
			return true;
		}
		MenuLayout.Tabs tabs = tabs();
		for (int i = 0; i < tabs.x().length && left; i++) {
			if (!Ui.inside(mx, my, tabs.x()[i], headY(), tabs.w()[i], BUTTON_H)) continue;
			switch (i) {
				case 0 -> selected = null;
				case 1 -> minecraft.setScreen(new OptionsScreen(this, minecraft.options));
				case 2 -> {
					selected = themeMod();
					rowScroll = rowGoal = 0;
				}
				default -> minecraft.setScreen(new KeybindsScreen(this));
			}
			return true;
		}
		int sx = px + pad;
		if (!themeView() && left && minecraft.level != null && Ui.inside(mx, my, sx + 4, editY(), SIDE_W - 8, BUTTON_H)) {
			minecraft.setScreen(new HubScreen());
			return true;
		}
		if (selected == null && left && Ui.inside(mx, my, bulkRect(0)[0], bulkRect(0)[1], bulkRect(0)[2], BUTTON_H)) {
			bulk(true);
			return true;
		}
		if (selected == null && left && Ui.inside(mx, my, bulkRect(1)[0], bulkRect(1)[1], bulkRect(1)[2], BUTTON_H)) {
			bulk(false);
			return true;
		}
		for (int t = 0; t < TABS.length && !themeView(); t++) {
			if (left && Ui.inside(mx, my, sx + 2, sideRowY(t), SIDE_W - 4, sideRow())) {
				tab = t;
				focus = -1;
				selected = null;
				gridScroll = gridGoal = 0;
				return true;
			}
		}

		if (selected == null) {
			if (left) {
				for (int i = 0; i < STATES.length; i++) {
					if (Ui.inside(mx, my, stateX(i), barY(), stateW(i), BUTTON_H)) {
						state = i;
						focus = -1;
						gridScroll = gridGoal = 0;
					}
				}
				if (Ui.inside(mx, my, sortX(), barY(), sortW(), BUTTON_H)) sort = (sort + 1) % SORTS.length;
			}
			if (!inView(my)) return true;
			List<Mod> list = shown();
			for (int i = 0; i < list.size(); i++) {
				Mod mod = list.get(i);
				int x = cardX(i), y = cardY(i);
				if (!Ui.inside(mx, my, x, y, cardW(), CARD_H)) continue;
				if (!left) {
					menuMod = mod;
					menuX = (int) mx;
					menuY = (int) my;
				} else if (onSwitch(mx, my, x, y)) {
					mod.enabled = !mod.enabled;
					Mods.seen.add(mod.id);
					saveChange(mod);
				} else if (onStar(mx, my, x, y)) {
					if (!Mods.favourites.remove(mod.id)) Mods.favourites.add(mod.id);
					saveChange(selected);
				} else {
					// Opens on release, so a press can become a drag (Custom order).
					pressMod = mod;
					pressX = mx;
					pressY = my;
				}
				return true;
			}
			if (!left) return true;
			List<Hit> hits = hits();
			int hy = hitsTop(list.size()) + HEAD_H;
			for (Hit h : hits) {
				if (Ui.inside(mx, my, contentX(), hy, contentRight() - contentX(), RESULT_H)) {
					open(h.mod, h.setting);
					return true;
				}
				hy += RESULT_H;
			}
			return true;
		}

		if (!themeView() && left && Ui.inside(mx, my, contentX(), barY(), BUTTON_H, BUTTON_H)) {
			selected = null;
		} else if (!themeView() && left && Ui.inside(mx, my, right() - PILL_W - 4, barY(), PILL_W + 4, BUTTON_H)) {
			selected.enabled = !selected.enabled;
			saveChange(selected);
		} else if (left && (compactFoot() ? Ui.inside(mx, my, headActionX(0), barY(), BUTTON_H, BUTTON_H)
				: Ui.inside(mx, my, contentX(), footY(), resetW(), BUTTON_H))) {
			Mod mod = selected;
			Overlay.confirm(Ui.trf("confirm.reset", modName(mod)), Ui.tr("reset"), () -> {
				Runnable undo = undoFor(List.of(mod));
				mod.reset();
				saveChange(mod);
				Overlay.toast(Ui.trf("toast.reset", modName(mod)), undo);
			});
		} else if (left && canEditHud() && (compactFoot() ? Ui.inside(mx, my, headActionX(1), barY(), BUTTON_H, BUTTON_H)
				: Ui.inside(mx, my, contentX() + resetW() + SP_S, footY(), editW(), BUTTON_H))) {
			editInHud(selected);
		} else if (left && themeView() && inView(my) && previewAt(mx, my) != null) {
			Setting.Choice palette = (Setting.Choice) setting("palette");
			palette.value = previewAt(mx, my);
			saveChange(selected);
		} else if (inView(my)) {
			for (Cell cell : cells()) {
				Setting setting = cell.setting;
				if (cell.heading != null) {
					if (left && setting instanceof Setting.Action fold && Ui.inside(mx, my, cell.x - 3, cell.y, cell.w + 6, HEAD_H)) {
						rowMod = selected;
						rowFocus = rows().indexOf(fold);
						toggle(fold);
						return true; // the rows under it moved: the rest of this list is out of date
					}
					continue;
				}
				if (setting == null || !Ui.inside(mx, my, cell.x, cell.y, cell.w, cell.h)) continue;
				// The keyboard focus follows the mouse, so Enter acts on the row just clicked.
				rowMod = selected;
				rowFocus = rows().indexOf(setting);
				int cr = cell.x + cell.w, fieldX = cr - fieldW(cell.w);
				if (left && resettable(setting) && mx < cell.x + 8) {
					resetOne(setting);
					continue;
				}
				if (left && extraClick(cell, mx, my)) continue;
				if (!left && setting instanceof Setting.Color color && mx >= cr - HEX_W - 8 - SWATCH) {
					// Right click: on the swatch copies the colour, on the code pastes one (with Undo).
					if (mx < cr - HEX_W) {
						minecraft.keyboardHandler.setClipboard(String.format("#%08X", color.value));
						Overlay.toast(Ui.trf("toast.colour_copied", String.format("#%06X", color.value & 0xFFFFFF)), null);
					} else {
						int before = color.value;
						typing = color;
						hex = "";
						type(minecraft.keyboardHandler.getClipboard().trim(), false);
						typing = null;
						if (color.value != before) {
							saveChange(selected);
							Overlay.toast(Ui.tr("toast.colour_pasted"), () -> {
								color.value = before;
								Mods.save();
							});
						}
					}
					continue;
				}
				int swatch =setting instanceof Setting.Choice c0 && c0.id.equals("palette") ? swatchAt(mx, my, cr - fieldW(cell.w), cell.y) : -1;
				if (swatch >= 0) {
					((Setting.Choice) setting).value = Ui.PALETTES[swatch].name();
					saveChange(selected);
				} else if (setting instanceof Setting.Choice choice && mx >= fieldX) {
					// The "<" end or a right click steps back, anywhere else steps forward.
					int n = choice.options.length, at = 0;
					while (at < n && !choice.options[at].equals(choice.value)) at++;
					if (n > 0) choice.value = choice.options[(at + (left && mx >= fieldX + 14 ? 1 : n - 1)) % n];
					saveChange(selected);
				} else if (!left) {
					continue;
				} else if (setting instanceof Setting.Bool bool && mx >= cr - PILL_W - 4) {
					bool.value = !bool.value;
					saveChange(selected);
				} else if (setting instanceof Setting.Num num && stepper(num) && mx >= cr - sliderW(cell.w) - 4) {
					// "‹" half steps down, the rest up.
					num.set(num.get() + (mx < cr - sliderW(cell.w) / 2 ? -num.step : num.step));
					saveChange(selected);
				} else if (setting instanceof Setting.Num num && mx >= cr - sliderW(cell.w) - 34) {
					// Only the track takes the press (it used to reach over the value label: a click on the number
					// jumped the slider to its maximum). A press on the knob grabs it where it is, elsewhere on the
					// track the knob jumps to the mouse; either way the drag follows from there.
					int tx = cr - sliderW(cell.w) - 30, tw = trackW(cell.w, num), knob = knobX(tx, tw, num.fraction());
					if (mx <= tx + tw + 4) {
						dragging = num;
						dragW = Math.max(1, tw - 8);
						dragX = tx + 4;
						if (Math.abs(mx - knob) <= 5) {
							// Grabbed: the value stays as it is (the drawn knob is rounded to a whole unit; re-reading
							// the value from the press could move it a step). The drag keeps the offset from the
							// knob's exact place.
							dragGrab = SliderMath.grab(mx, dragX, dragW, num.fraction());
						} else {
							dragGrab = 0;
							slide(mx);
						}
					}
				} else if (setting instanceof Setting.Color color && mx >= cr - HEX_W) {
					typing = color;
					hex = String.format("%08X", color.value);
					selOwner = typing; // the box opens full (8 digits): typed digits replace the code
				} else if (setting instanceof Setting.Color color && mx >= cr - HEX_W - 8 - SWATCH) {
					minecraft.setScreen(new ColorPickerScreen(this, color, settingLabel(color.name)));
				} else if (setting instanceof Setting.Action action && mx >= fieldX) {
					action.run.run();
				} else if (setting instanceof Setting.Key key && mx >= fieldX) {
					listening = key;
				} else if (setting instanceof Setting.Text && mx >= fieldX) {
					typing = setting;
				}
			}
		}
		return true;
	}

	private void slide(double mouseX) {
		dragging.setFraction(SliderMath.fraction(mouseX - dragGrab, dragX, dragW));
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (pressMod != null) {
			// In Custom order a press that moves becomes a drag: the card goes where it is dropped.
			if (sort == 2 && Math.hypot(event.x() - pressX, event.y() - pressY) > 4) cardDragging = true;
			return true;
		}
		if (rangeDrag != null) {
			double v = rangeDrag.min + SliderMath.fraction(event.x(), rangeX, rangeW) * (rangeDrag.max - rangeDrag.min);
			// Both knobs on one value: the one that moves is the one on the side dragged to (before, the low knob was
			// always taken and could never pass the high one, so the pair was stuck).
			if (rangeDrag.lo == rangeDrag.hi) rangeKnob = v > rangeDrag.hi ? 1 : 0;
			rangeTo(v);
			return true;
		}
		if (dragging == null) return orderDrag != null;
		slide(event.x());
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (pressMod != null) {
			Mod pressed = pressMod;
			boolean moved = cardDragging;
			pressMod = null;
			cardDragging = false;
			List<Mod> list = shown();
			for (int i = 0; i < list.size(); i++) {
				if (!Ui.inside(event.x(), event.y(), cardX(i), cardY(i), cardW(), CARD_H)) continue;
				if (!moved && list.get(i) == pressed) open(pressed, null);
				else if (moved && list.get(i) != pressed) {
					Mods.moveTo(pressed, list.get(i));
					Mods.save();
				}
			}
			return true;
		}
		if (dragging != null) {
			dragging = null;
			saveChange(selected);
		}
		if (rangeDrag != null) {
			rangeDrag = null;
			saveChange(selected);
		}
		if (orderDrag != null) {
			// Dropped on another pill: the dragged item takes its place.
			for (int i = 0; i < orderRects.size(); i++) {
				int[] r = orderRects.get(i);
				if (Ui.inside(event.x(), event.y(), r[0], r[1], r[2], r[3])) orderDrag.move(orderFrom, i);
			}
			orderDrag = null;
			saveChange(selected);
		}
		return true;
	}

	// ---- the Wave 1A option types: number box, radio, range, multi-select, order, item/effect pick, file ----

	private Setting.Range rangeDrag;
	private int rangeKnob;
	private double rangeX, rangeW;
	private Setting.Order orderDrag;
	private int orderFrom;

	/** Moves the knob being dragged (rangeKnob) to v, never past the other one. */
	private void rangeTo(double v) {
		if (rangeKnob == 0) rangeDrag.set(Math.min(v, rangeDrag.hi), rangeDrag.hi);
		else rangeDrag.set(rangeDrag.lo, Math.max(v, rangeDrag.lo));
	}
	private final List<int[]> orderRects = new ArrayList<>();
	private String numText = "";

	/** Draws the newer option types; returns where the label must end, or -1 when the row is not one of them. */
	private int extraRow(GuiGraphics g, Cell cell, int mouseX, int mouseY) {
		Setting s = cell.setting;
		int x = cell.x, y = cell.y, cr = x + cell.w, fw = fieldW(cell.w), fx = cr - fw;
		if (s instanceof Setting.Num num && num.box) {
			int w = 52, bx = cr - w;
			field(g, bx, y + 3, w, num == typing);
			boolean sel = num == typing && selectAll();
			String shown = num == typing ? numText + (sel ? "" : "_") : num.text();
			if (sel) Ui.selection(g, bx + 6, y + 6, Ui.width(shown, Ui.UI));
			Ui.text(g, shown, bx + 6, y + 6, Ui.TEXT, Ui.UI);
			return bx;
		}
		if (s instanceof Setting.Choice c && c.radio) {
			int n = c.options.length, w = Math.max(fw, Math.min(cell.w - 60, n * 40)), bx = cr - w, bw = w / n;
			for (int i = 0; i < n; i++) {
				boolean on = c.options[i].equals(c.value), over = Ui.inside(mouseX, mouseY, bx + i * bw, y + 3, bw, BUTTON_H);
				Ui.button(g, bx + i * bw, y + 3, bw - 2, BUTTON_H, choiceLabel(c.options[i]), over, on ? Ui.SELECTED : Ui.DARK, Ui.CAPS);
			}
			return bx;
		}
		if (s instanceof Setting.Range r) {
			int sw = sliderW(cell.w), sx = cr - sw;
			int a = knobX(sx, sw, (r.lo - r.min) / (r.max - r.min)), b = knobX(sx, sw, (r.hi - r.min) / (r.max - r.min));
			Ui.round(g, sx, y + 9, sw, 3, 1, 0x70000000);
			Ui.round(g, a, y + 9, b - a, 3, 1, Ui.ACCENT);
			Ui.round(g, a - 4, y + 6, 8, 8, 4, Ui.ACCENT);
			Ui.round(g, b - 4, y + 6, 8, 8, 4, Ui.ACCENT);
			String t = r.text(r.lo) + "-" + r.text(r.hi);
			int tx = sx - 8 - Ui.width(t, Ui.CAPS);
			Ui.text(g, t, tx, y + 6, Ui.SOFT, Ui.CAPS);
			return tx;
		}
		if (s instanceof Setting.Multi m) {
			int[][] chips = chipRects(s, x, cell.w);
			for (int i = 0; i < chips.length; i++) {
				int cx = chips[i][0], cy = y + chips[i][1], w = chips[i][2];
				boolean over = Ui.inside(mouseX, mouseY, cx, cy, w, BUTTON_H);
				Ui.button(g, cx, cy, w, BUTTON_H, choiceLabel(m.options[i]), over, m.has(m.options[i]) ? Ui.SELECTED : Ui.DARK, Ui.CAPS);
				if (m.has(m.options[i])) Ui.round(g, cx + 3, cy + 6, 2, 2, 1, Ui.ACCENT);
			}
			return chips.length > 0 && chips[0][1] < ROW_IN ? chips[0][0] : cr; // wrapped: the label has the whole line
		}
		if (s instanceof Setting.Order o) {
			if (o != orderDrag) orderRects.clear();
			int[][] chips = chipRects(s, x, cell.w);
			int[][] rects = new int[chips.length][];
			for (int i = 0; i < chips.length; i++) {
				int cx = chips[i][0], cy = y + chips[i][1], w = chips[i][2];
				rects[i] = new int[]{cx, cy, w, BUTTON_H};
				boolean lifted = o == orderDrag && i == orderFrom;
				Ui.button(g, cx, cy, w, BUTTON_H, choiceLabel(o.items.get(i)), Ui.inside(mouseX, mouseY, cx, cy, w, BUTTON_H), lifted ? Ui.SELECTED : Ui.DARK, Ui.CAPS);
			}
			if (o == orderDrag) {
				orderRects.clear();
				orderRects.addAll(java.util.Arrays.asList(rects));
			}
			return chips.length > 0 && chips[0][1] < ROW_IN ? chips[0][0] : cr;
		}
		if (s instanceof Setting.Pick p) {
			boolean over = Ui.inside(mouseX, mouseY, fx, y + 3, fw, BUTTON_H);
			Ui.round(g, fx, y + 2, fw, 16, Ui.R_SM, over ? Ui.SELECTED : Ui.DARK);
			Ui.ring(g, fx, y + 2, fw, 16, Ui.R_SM, Ui.LINE);
			String label = p.value == null || p.value.isEmpty() ? Ui.tr("pick.none") : p.value.replace("minecraft:", "");
			if (p.kind == Setting.Pick.Kind.ITEM && p.value != null && !p.value.isEmpty()) {
				var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.tryParse(p.value));
				g.pose().pushMatrix();
				g.pose().translate(fx + 2, y + 3);
				g.pose().scale(0.875f, 0.875f);
				g.renderItem(new net.minecraft.world.item.ItemStack(item), 0, 0);
				g.pose().popMatrix();
				Ui.text(g, Ui.fit(label, fw - 24, Ui.UI, false), fx + 20, y + 6, Ui.TEXT, Ui.UI);
			} else {
				Ui.text(g, Ui.fit(label, fw - 10, Ui.UI, false), fx + 5, y + 6, Ui.TEXT, Ui.UI);
			}
			return fx;
		}
		if (s instanceof Setting.FilePath f) {
			int bw = 16, tw = fw - bw - 3;
			field(g, fx, y + 3, tw, f == typing);
			String v = f.value == null ? "" : f.value;
			boolean sel = f == typing && selectAll();
			String shown = Ui.fit(f == typing && !sel ? v + "_" : v, tw - 10, Ui.UI, true);
			if (sel) Ui.selection(g, fx + 5, y + 6, Ui.width(shown, Ui.UI));
			Ui.text(g, shown, fx + 5, y + 6, Ui.TEXT, Ui.UI);
			Ui.button(g, cr - bw, y + 3, bw, BUTTON_H, "...", Ui.inside(mouseX, mouseY, cr - bw, y + 3, bw, BUTTON_H), Ui.DARK, Ui.CAPS);
			return fx;
		}
		return -1;
	}

	/** Clicks on the newer option types; true when the click was theirs. */
	private boolean extraClick(Cell cell, double mx, double my) {
		Setting s = cell.setting;
		int y = cell.y, cr = cell.x + cell.w, fw = fieldW(cell.w), fx = cr - fw;
		if (s instanceof Setting.Num num && num.box) {
			if (mx < cr - 52) return false;
			typing = num;
			numText = num.text();
			selOwner = typing; // typed digits replace the value shown instead of being added after it
			return true;
		}
		if (s instanceof Setting.Choice c && c.radio) {
			int n = c.options.length, w = Math.max(fw, Math.min(cell.w - 60, n * 40)), bx = cr - w, bw = w / n;
			if (mx < bx) return false;
			c.value = c.options[Math.max(0, Math.min(n - 1, (int) ((mx - bx) / bw)))];
			saveChange(selected);
			return true;
		}
		if (s instanceof Setting.Range r) {
			int sw = sliderW(cell.w), sx = cr - sw;
			if (mx < sx - 4) return false;
			rangeDrag = r;
			rangeX = sx + 4;
			rangeW = Math.max(1, sw - 8);
			double v = r.min + SliderMath.fraction(mx, rangeX, rangeW) * (r.max - r.min);
			// The nearer knob jumps to the press (it used to wait for the first move); two knobs on one spot are
			// told apart by the drag's direction (see mouseDragged).
			rangeKnob = Math.abs(v - r.lo) <= Math.abs(v - r.hi) ? 0 : 1;
			if (r.lo != r.hi) rangeTo(v);
			return true;
		}
		if (chipRow(s)) {
			int[][] chips = chipRects(s, cell.x, cell.w);
			for (int i = 0; i < chips.length; i++) {
				if (!Ui.inside(mx, my, chips[i][0], y + chips[i][1], chips[i][2], BUTTON_H)) continue;
				if (s instanceof Setting.Multi m) {
					m.toggle(m.options[i]);
					saveChange(selected);
				} else {
					orderDrag = (Setting.Order) s;
					orderFrom = i;
				}
				return true;
			}
			return false;
		}
		if (s instanceof Setting.Pick p) {
			if (mx < fx) return false;
			minecraft.setScreen(new RegistryPickerScreen(this, p));
			return true;
		}
		if (s instanceof Setting.FilePath f) {
			if (mx >= cr - 16) {
				browse(f);
				return true;
			}
			if (mx < fx) return false;
			typing = f;
			return true;
		}
		return false;
	}

	/** The system's file dialog, on its own thread (it blocks); the chosen path lands in the option. */
	private static void browse(Setting.FilePath f) {
		Thread t = new Thread(() -> {
			String path;
			try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
				org.lwjgl.PointerBuffer patterns = null;
				if (f.extensions.length > 0) {
					patterns = stack.mallocPointer(f.extensions.length);
					for (String e : f.extensions) patterns.put(stack.UTF8(e));
					patterns.flip();
				}
				path = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(f.name, f.value, patterns, null, false);
			}
			if (path != null) {
				String chosen = path;
				// Back on the client thread before touching the option and the config.
				net.minecraft.client.Minecraft.getInstance().execute(() -> {
					f.value = chosen;
					Mods.save();
				});
			}
		}, "Newgen file dialog");
		t.setDaemon(true);
		t.start();
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		// render() clamps both values every frame, so no limits are needed here.
		if (menuMod != null || Overlay.confirming()) return true;
		if (selected == null) gridGoal -= (int) (scrollY * 30);
		else rowGoal -= (int) (scrollY * ROW_H * 1.5);
		return true;
	}

	/** Puts typed text into the option being typed into. A colour takes hex digits: 6 (solid) or 8 (#AARRGGBB). */
	private void type(String added, boolean backspace) {
		if (typing instanceof Setting.Num num) {
			if (backspace) numText = dropLast(numText);
			for (char c : added.toCharArray()) if ((Character.isDigit(c) || c == '.' || c == '-') && numText.length() < 12) numText += c;
			try {
				num.set(Double.parseDouble(numText));
			} catch (NumberFormatException e) {
				// half typed: applies once it parses
			}
		} else if (typing instanceof Setting.Text text) {
			String value = text.value == null ? "" : text.value;
			if (backspace) value = dropLast(value);
			for (char c : added.toCharArray()) {
				if (c >= ' ' && c != 127 && value.length() < 64) value += c;
			}
			text.value = value;
		} else if (typing instanceof Setting.Color color) {
			if (backspace) hex = dropLast(hex);
			for (char c : added.toUpperCase().toCharArray()) {
				if (c < 128 && Character.digit(c, 16) >= 0 && hex.length() < 8) hex += c;
			}
			if (hex.length() == 8) color.value = (int) Long.parseLong(hex, 16);
			else if (hex.length() == 6) color.value = 0xFF000000 | Integer.parseInt(hex, 16);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (Overlay.keyConfirm(key)) return true;
		if (Overlay.notesOpen && key == GLFW.GLFW_KEY_ESCAPE) {
			Overlay.notesOpen = false;
			return true;
		}
		if (menuMod != null && key == GLFW.GLFW_KEY_ESCAPE) {
			menuMod = null;
			return true;
		}
		if (listening == null && typing == null && key == GLFW.GLFW_KEY_Z && event.hasControlDown()) {
			Overlay.undoLatest();
			return true;
		}
		if (listening != null) {
			listening.value = key == GLFW.GLFW_KEY_ESCAPE ? -1 : key; // Esc clears the binding
			listening = null;
			saveChange(selected);
			return true;
		}
		if (typing != null) {
			// Ctrl+A selects the whole field (shown highlighted): the next character, Backspace or a paste replaces it,
			// Ctrl+C / Ctrl+X copy / cut it. Before, Ctrl+A did nothing, so a number or colour box that opens filled
			// could only be cleared one Backspace at a time.
			if (event.isSelectAll()) {
				selOwner = typing;
			} else if (event.isCopy() || event.isCut()) {
				minecraft.keyboardHandler.setClipboard(typedText());
				if (event.isCut() && selectAll()) clearTyped();
				selOwner = null;
			} else if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
				typing = null;
				selOwner = null;
				saveChange(selected);
			} else if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
				if (selectAll()) clearTyped();
				else if (key == GLFW.GLFW_KEY_BACKSPACE) type("", true);
				selOwner = null;
			} else if (event.isPaste()) {
				if (typing instanceof Setting.Color || selectAll()) clearTyped(); // a pasted code replaces the old one
				selOwner = null;
				type(minecraft.keyboardHandler.getClipboard(), false);
			} else if (Ui.horizontal(key) != 0 || key == GLFW.GLFW_KEY_HOME || key == GLFW.GLFW_KEY_END) {
				selOwner = null; // the caret moves off the selection
			}
			return true; // while typing, no key may close the menu
		}
		// Ctrl+A in the grid selects the search text; anywhere else it does nothing (it must never reach a binding).
		if (event.isSelectAll()) {
			if (selected == null) selOwner = !search.isEmpty() ? SEARCH : null;
			return true;
		}
		if (selected == null && event.isPaste()) {
			if (selectAll()) search = "";
			selOwner = null;
			for (char c : minecraft.keyboardHandler.getClipboard().toCharArray()) if (c >= ' ' && c != 127 && search.length() < 32) search += c;
			focus = -1;
			gridScroll = gridGoal = 0;
			return true;
		}
		if (selected == null && selectAll() && (event.isCopy() || event.isCut())) {
			minecraft.keyboardHandler.setClipboard(search);
			if (event.isCut()) search = "";
			selOwner = null;
			return true;
		}
		// Keyboard: Tab / Shift+Tab move between the cards, Enter opens the focused card's options, Shift+Enter turns it on or off.
		// Space turns the focused card on or off (only while the search is empty: there it types a space).
		if (selected == null && key == GLFW.GLFW_KEY_SPACE && focus >= 0 && search.isEmpty()) {
			List<Mod> list = shown();
			if (focus < list.size()) {
				Mod mod = list.get(focus);
				mod.enabled = !mod.enabled;
				saveChange(mod);
				swallowSpace = true;
			}
			return true;
		}
		// Arrows move the focus inside the grid: left / right one card, up / down one row.
		if (selected == null && (Ui.horizontal(key) != 0 || Ui.vertical(key) != 0)) {
			List<Mod> list = shown();
			if (list.isEmpty()) return true;
			int step = Ui.horizontal(key) != 0 ? Ui.horizontal(key) : Ui.vertical(key) * columns;
			focus = focus < 0 ? 0 : Math.max(0, Math.min(list.size() - 1, focus + step));
			int y = (focus / columns) * (CARD_H + GAP), viewH = viewBottom() - viewTop();
			if (y < gridGoal) gridGoal = y;
			else if (y + CARD_H > gridGoal + viewH) gridGoal = y + CARD_H - viewH;
			return true;
		}
		if (selected == null && (key == GLFW.GLFW_KEY_TAB || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
			List<Mod> list = shown();
			if (list.isEmpty()) return true;
			if (key == GLFW.GLFW_KEY_TAB) {
				focus = Math.floorMod(focus < 0 ? (event.hasShiftDown() ? -1 : 0) : focus + (event.hasShiftDown() ? -1 : 1), list.size());
				// Scroll the focused card into view.
				int y = (focus / columns) * (CARD_H + GAP), viewH = viewBottom() - viewTop();
				if (y < gridGoal) gridGoal = y;
				else if (y + CARD_H > gridGoal + viewH) gridGoal = y + CARD_H - viewH;
			} else if (focus >= 0 && focus < list.size()) {
				Mod mod = list.get(focus);
				if (event.hasShiftDown()) {
					mod.enabled = !mod.enabled;
					saveChange(mod);
				} else {
					open(mod, null);
				}
			}
			return true;
		}
		// Keyboard in the options view: Tab / Shift+Tab or Up / Down move between options, Enter or Space uses one (switch,
		// key, button, text), Left / Right change sliders, choices (the palette too) and switches.
		// Page Up / Down a view at a time, Home / End to the ends (the render clamps).
		int page = viewBottom() - viewTop() - ROW_H;
		int jump = key == GLFW.GLFW_KEY_PAGE_DOWN ? page : key == GLFW.GLFW_KEY_PAGE_UP ? -page : key == GLFW.GLFW_KEY_END ? 1 << 20 : key == GLFW.GLFW_KEY_HOME ? -(1 << 20) : 0;
		if (jump != 0) {
			if (selected == null) gridGoal += jump;
			else rowGoal += jump;
			return true;
		}
		if (selected != null && rowKeys(key, event.hasShiftDown())) return true;
		if (key == GLFW.GLFW_KEY_ESCAPE && selected != null) {
			selected = null; // Esc in the options view goes back to the grid first
			return true;
		}
		if (selected == null && (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE && selectAll())) {
			search = selectAll() ? "" : dropLast(search);
			selOwner = null;
			focus = -1;
			return true;
		}
		// In the grid, keys that type a character belong to the search box, even if one is bound to this menu.
		boolean types = selected == null && key >= GLFW.GLFW_KEY_SPACE && key <= GLFW.GLFW_KEY_GRAVE_ACCENT;
		if (!types && NewgenClient.OPEN_MODS.matches(event)) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	/** The options a keyboard can reach, in screen order. */
	private List<Setting> rows() {
		List<Cell> c = cells();
		if (cellsRows == null) cellsRows = java.util.Collections.unmodifiableList(rowsOf(c)); // once per layout
		return cellsRows;
	}

	private static List<Setting> rowsOf(List<Cell> cells) {
		List<Setting> out = new ArrayList<>();
		for (Cell c : cells) if (c.setting != null) out.add(c.setting);
		return out;
	}

	private boolean rowKeys(int key, boolean shift) {
		List<Setting> rows = rows();
		if (rows.isEmpty()) return false;
		if (rowMod != selected) {
			rowMod = selected;
			rowFocus = -1;
		}
		if (key == GLFW.GLFW_KEY_TAB || Ui.vertical(key) != 0) {
			int step = Ui.vertical(key) < 0 || key == GLFW.GLFW_KEY_TAB && shift ? -1 : 1;
			rowFocus = Math.floorMod(rowFocus < 0 ? (step > 0 ? -1 : 0) + step : rowFocus + step, rows.size());
			return true;
		}
		if (rowFocus < 0 || rowFocus >= rows.size()) return false;
		Setting s = rows.get(rowFocus);
		int dir = Ui.horizontal(key);
		boolean use = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_SPACE;
		if (dir == 0 && !use) return false;
		if (s instanceof Setting.Action fold && isFold(fold)) {
			// Enter / Space open or close a fold, Right opens it, Left closes it. Not a change to the mod: no save.
			if (use || dir > 0 != isOpen(fold)) toggle(fold);
			return true;
		}
		if (s instanceof Setting.Bool b) b.value = dir == 0 ? !b.value : dir > 0;
		// Left / Right one step, with Shift ten (a 0-300 slider took 300 presses).
		else if (s instanceof Setting.Num n && dir != 0) n.set(n.get() + dir * n.step * (shift ? 10 : 1));
		// A from-to slider had no keys at all: Left / Right move its upper end, Shift + Left / Right its lower end.
		else if (s instanceof Setting.Range r && dir != 0) {
			if (shift) r.set(Math.min(r.lo + dir * r.step, r.hi), r.hi);
			else r.set(r.lo, Math.max(r.hi + dir * r.step, r.lo));
		}
		else if (s instanceof Setting.Choice c) {
			int at = java.util.Arrays.asList(c.options).indexOf(c.value);
			c.value = c.options[Math.floorMod(at + (dir == 0 ? 1 : dir), c.options.length)];
		} else if (s instanceof Setting.Key k && use) listening = k;
		else if (s instanceof Setting.Action a && use) a.run.run();
		else if (s instanceof Setting.Color c && use) {
			typing = c;
			hex = String.format("%08X", c.value);
			selOwner = typing;
			swallowSpace = key == GLFW.GLFW_KEY_SPACE; // GLFW sends that Space as a character next: like Enter, it only opens the box
		} else if (s instanceof Setting.Text && use) {
			typing = s;
			selOwner = null;
			swallowSpace = key == GLFW.GLFW_KEY_SPACE;
		}
		else return false;
		saveChange(selected);
		return true;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (swallowSpace) {
			swallowSpace = false; // the Space that just switched a card is not search text
			if (" ".equals(event.codepointAsString())) return true;
		}
		if (!event.isAllowedChatCharacter() || listening != null) return false;
		if (typing != null) {
			if (selectAll()) clearTyped(); // typing over a selection replaces it
			selOwner = null;
			type(event.codepointAsString(), false);
		} else if (selected == null && (search.length() < 32 || selectAll())) {
			if (selectAll()) search = "";
			selOwner = null;
			search += event.codepointAsString();
			focus = -1;
			gridScroll = gridGoal = 0;
		}
		return true;
	}

	/** The text of the field being typed into, as it would be copied. */
	private String typedText() {
		if (typing instanceof Setting.Num) return numText;
		if (typing instanceof Setting.Color) return "#" + hex;
		if (typing instanceof Setting.Text text) return text.value == null ? "" : text.value;
		return "";
	}

	/** Empties the field being typed into (a selection replaced or deleted). */
	private void clearTyped() {
		if (typing instanceof Setting.Num) numText = "";
		else if (typing instanceof Setting.Color) hex = "";
		else if (typing instanceof Setting.Text text) text.value = "";
	}

	private static String dropLast(String s) {
		return s.isEmpty() ? s : s.substring(0, s.offsetByCodePoints(s.length(), -1));
	}

	@Override
	public void onClose() {
		// A slider dragged while the screen closes never sees its release: keep its value.
		dragging = null;
		typing = null;
		saveChange(selected);
		minecraft.setScreen(parent);
	}

	@Override
	public void removed() {
		Overlay.notesOpen = false;
		saveChange(selected);
		lastSearch = search;
		lastSearchAt = System.currentTimeMillis();
		lastGridScroll = gridGoal;
		lastRowScroll = rowGoal;
		lastSelected = selected == null ? null : selected.id;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
