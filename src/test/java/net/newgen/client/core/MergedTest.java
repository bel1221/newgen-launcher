package net.newgen.client.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.newgen.client.mods.hud.PingMod;
import org.junit.jupiter.api.Test;

/**
 * Old configs (and profiles) with a mod that was folded into another: each loads into the merged mod with the same
 * behaviour, and survives a save and a second load unchanged. Per group: child on + parent off, parent on + child
 * off, both on.
 */
class MergedTest {
	/** What Mods.load does for these mods: the whole-file migration, then each mod reads its entry. */
	static JsonObject load(String json, Mod... mods) {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		Merged.migrate(root);
		for (Mod m : mods) {
			if (!root.has(m.id)) continue;
			JsonObject o = root.getAsJsonObject(m.id);
			if (o.has("enabled")) m.enabled = o.get("enabled").getAsBoolean();
			JsonObject s = o.has("settings") ? o.getAsJsonObject("settings") : new JsonObject();
			for (Setting set : m.settings) if (s.has(set.id)) set.fromJson(s.get(set.id));
		}
		return root;
	}

	/** What Mods.save writes for a mod (its enabled flag and settings). */
	static JsonObject save(Mod... mods) {
		JsonObject root = new JsonObject();
		for (Mod m : mods) {
			JsonObject o = new JsonObject(), s = new JsonObject();
			o.addProperty("enabled", m.enabled);
			for (Setting set : m.settings) s.add(set.id, set.toJson());
			o.add("settings", s);
			root.add(m.id, o);
		}
		return root;
	}

	static Setting get(Mod m, String id) {
		for (Setting s : m.settings) if (s.id.equals(id)) return s;
		throw new AssertionError(m.id + " has no setting " + id);
	}

	static boolean bool(Mod m, String id) {
		return ((Setting.Bool) get(m, id)).value;
	}

	/** Loads, saves, loads the save into fresh mods: the second load must equal the first. */
	static <T extends Mod> T roundTrip(String json, java.util.function.Supplier<T> fresh) {
		T first = fresh.get();
		load(json, first);
		String saved = save(first).toString();
		T second = fresh.get();
		load(saved, second);
		assertEquals(saved, save(second).toString(), "a save and reload changes nothing");
		return second;
	}

	// ---- 1. Ping <- Ping on Nametags ----

	@Test
	void pingNametagsOnPingOff() {
		PingMod p = roundTrip("{\"ping\":{\"enabled\":false,\"settings\":{\"display_mode\":\"Bars\"}},"
				+ "\"ping_nametags\":{\"enabled\":true,\"settings\":{\"ping_format\":\"42\",\"ping_side\":\"Before name\",\"ping_colour\":false,\"ping_text_colour\":\"#FF123456\"}}}", PingMod::new);
		assertTrue(p.enabled);
		assertTrue(bool(p, "nametags"));
		assertFalse(p.visible(), "Ping's HUD stays hidden as before");
		assertEquals("42", ((Setting.Choice) get(p, "ping_format")).value);
		assertEquals("Before name", ((Setting.Choice) get(p, "ping_side")).value);
		assertFalse(bool(p, "ping_colour"));
		assertEquals(0xFF123456, ((Setting.Color) get(p, "ping_text_colour")).value);
		assertEquals("Bars", ((Setting.Choice) get(p, "display_mode")).value);
	}

	@Test
	void pingOnNametagsOff() {
		PingMod p = roundTrip("{\"ping\":{\"enabled\":true,\"settings\":{}},\"ping_nametags\":{\"enabled\":false,\"settings\":{\"ping_format\":\"42ms\"}}}", PingMod::new);
		assertTrue(p.enabled);
		assertFalse(bool(p, "nametags"));
		assertTrue(p.visible());
		assertEquals("42ms", ((Setting.Choice) get(p, "ping_format")).value, "options kept for when it is turned on");
	}

	@Test
	void pingBothOn() {
		PingMod p = roundTrip("{\"ping\":{\"enabled\":true},\"ping_nametags\":{\"enabled\":true}}", PingMod::new);
		assertTrue(p.enabled);
		assertTrue(bool(p, "nametags"));
		assertTrue(p.visible());
	}

	@Test
	void pingBothOff() {
		PingMod p = roundTrip("{\"ping\":{\"enabled\":false},\"ping_nametags\":{\"enabled\":false}}", PingMod::new);
		assertFalse(p.enabled);
		assertFalse(bool(p, "nametags"));
		assertTrue(p.visible(), "turning Ping on later shows its HUD as it always did");
	}

	@Test
	void newConfigUntouched() {
		PingMod p = roundTrip("{\"ping\":{\"enabled\":true,\"settings\":{\"show_hud\":false,\"nametags\":true}}}", PingMod::new);
		assertFalse(p.visible());
		assertTrue(bool(p, "nametags"));
	}

	// ---- 2. Speed <- Momentum ----

	static final String STYLE = "\"scale\":1.5,\"text_color\":\"#FF00FF00\",\"background\":false";

	@Test
	void momentumOnSpeedOff() {
		for (boolean ground : new boolean[]{true, false}) {
			JsonObject root = load("{\"speed\":{\"enabled\":false,\"x\":0.0,\"y\":0.3,\"settings\":{\"speed_unit\":\"km/h\",\"smoothing\":0.5}},"
					+ "\"momentum\":{\"enabled\":true,\"x\":0.7,\"y\":0.1,\"locked\":true,\"group\":\"g\",\"settings\":{\"ground_speed\":" + ground + "," + STYLE + "}}}");
			JsonObject sp = root.getAsJsonObject("speed"), s = sp.getAsJsonObject("settings");
			assertTrue(sp.get("enabled").getAsBoolean());
			assertEquals(0.7, sp.get("x").getAsDouble(), 1e-9);
			assertEquals(0.1, sp.get("y").getAsDouble(), 1e-9);
			assertTrue(sp.get("locked").getAsBoolean());
			assertEquals("g", sp.get("group").getAsString());
			assertEquals(ground ? "Horizontal" : "3D", s.get("speed_measure").getAsString());
			assertEquals("m/s", s.get("speed_unit").getAsString());
			assertEquals(2, s.get("decimals").getAsInt());
			assertEquals(0, s.get("smoothing").getAsDouble(), 1e-9);
			assertTrue(s.get("show_unit").getAsBoolean());
			assertEquals(1.5, s.get("scale").getAsDouble(), 1e-9);
			assertEquals("#FF00FF00", s.get("text_color").getAsString());
			assertFalse(s.get("background").getAsBoolean());
			assertFalse(root.has("momentum"));
		}
	}

	@Test
	void speedOnMomentumOff() {
		JsonObject root = load("{\"speed\":{\"enabled\":true,\"x\":0.2,\"settings\":{\"speed_unit\":\"km/h\",\"scale\":1.0}},"
				+ "\"momentum\":{\"enabled\":false,\"x\":0.7,\"settings\":{\"ground_speed\":false," + STYLE + "}}}");
		JsonObject sp = root.getAsJsonObject("speed"), s = sp.getAsJsonObject("settings");
		assertTrue(sp.get("enabled").getAsBoolean());
		assertEquals(0.2, sp.get("x").getAsDouble(), 1e-9);
		assertEquals("km/h", s.get("speed_unit").getAsString());
		assertEquals(1.0, s.get("scale").getAsDouble(), 1e-9);
		assertFalse(s.has("speed_measure"), "Speed's own default stays");
	}

	@Test
	void speedAndMomentumBothOnSpeedWins() {
		JsonObject root = load("{\"speed\":{\"enabled\":true,\"x\":0.2,\"settings\":{\"speed_unit\":\"km/h\",\"scale\":1.0}},"
				+ "\"momentum\":{\"enabled\":true,\"x\":0.7,\"settings\":{" + STYLE + "}}}");
		JsonObject sp = root.getAsJsonObject("speed"), s = sp.getAsJsonObject("settings");
		assertTrue(sp.get("enabled").getAsBoolean());
		assertEquals(0.2, sp.get("x").getAsDouble(), 1e-9);
		assertEquals("km/h", s.get("speed_unit").getAsString());
		assertEquals(1.0, s.get("scale").getAsDouble(), 1e-9);
	}

	@Test
	void speedAfterMomentumRoundTrips() {
		var sp = roundTrip("{\"speed\":{\"enabled\":false},\"momentum\":{\"enabled\":true,\"settings\":{\"ground_speed\":false}}}",
				net.newgen.client.mods.hud.SpeedMod::new);
		assertTrue(sp.enabled);
		assertEquals("3D", ((Setting.Choice) get(sp, "speed_measure")).value);
		assertEquals("m/s", ((Setting.Choice) get(sp, "speed_unit")).value);
	}

	// ---- 5. Screenshot <- Screenshot Manager ----

	static final String SHOT_OPTS = "\"actions\":true,\"preview\":true,\"auto_copy\":true,\"auto_copy_image\":true,\"compact\":true";

	@Test
	void managerOnScreenshotOff() {
		var m = roundTrip("{\"screenshot\":{\"enabled\":false,\"settings\":{" + SHOT_OPTS + "}},"
				+ "\"screenshot_manager\":{\"enabled\":true,\"settings\":{\"open_key\":77,\"favourites\":\"a.png\\nb.png\"}}}",
				net.newgen.client.mods.utility.ScreenshotMod::new);
		assertTrue(m.enabled);
		assertTrue(bool(m, "manager"));
		assertEquals(77, ((Setting.Key) get(m, "open_key")).value);
		assertEquals("a.png\nb.png",((Setting.Text) get(m, "favourites")).value, "favourites are player data");
		for (String k : new String[]{"actions", "preview", "auto_copy", "auto_copy_image", "compact"}) assertFalse(bool(m, k), k + ": screenshots stay as quiet as before");
	}

	@Test
	void screenshotOnManagerOff() {
		var m = roundTrip("{\"screenshot\":{\"enabled\":true,\"settings\":{" + SHOT_OPTS + "}},"
				+ "\"screenshot_manager\":{\"enabled\":false,\"settings\":{\"favourites\":\"a.png\"}}}",
				net.newgen.client.mods.utility.ScreenshotMod::new);
		assertTrue(m.enabled);
		assertFalse(bool(m, "manager"));
		assertEquals("a.png", ((Setting.Text) get(m, "favourites")).value);
		for (String k : new String[]{"actions", "preview", "auto_copy", "auto_copy_image", "compact"}) assertTrue(bool(m, k), k);
	}

	@Test
	void screenshotAndManagerBothOn() {
		var m = roundTrip("{\"screenshot\":{\"enabled\":true,\"settings\":{\"preview\":false}},\"screenshot_manager\":{\"enabled\":true}}",
				net.newgen.client.mods.utility.ScreenshotMod::new);
		assertTrue(m.enabled);
		assertTrue(bool(m, "manager"));
		assertTrue(bool(m, "actions"));
		assertFalse(bool(m, "preview"));
	}

	// ---- 6. Inventory Tweaks <- Keep Cursor ----

	@Test
	void keepCursorOnTweaksOff() {
		var m = roundTrip("{\"inventory_tweaks\":{\"enabled\":false,\"settings\":{\"gui_scale\":\"3\",\"click_outside\":true,\"dim\":20}},"
				+ "\"inventory_mod\":{\"enabled\":true,\"settings\":{\"timeout\":5.0,\"chests_only\":true}}}",
				net.newgen.client.mods.utility.InventoryTweaksMod::new);
		assertTrue(m.enabled);
		assertTrue(bool(m, "keep_cursor"));
		assertEquals(5.0, ((Setting.Num) get(m, "timeout")).get(), 1e-9);
		assertTrue(bool(m, "chests_only"));
		assertEquals("Unchanged", ((Setting.Choice) get(m, "gui_scale")).value);
		assertFalse(bool(m, "click_outside"));
		assertEquals(75, ((Setting.Num) get(m, "dim")).get(), 1e-9);
	}

	@Test
	void tweaksOnKeepCursorOff() {
		var m = roundTrip("{\"inventory_tweaks\":{\"enabled\":true,\"settings\":{\"gui_scale\":\"3\",\"click_outside\":true,\"dim\":20}},"
				+ "\"inventory_mod\":{\"enabled\":false,\"settings\":{\"timeout\":5.0}}}",
				net.newgen.client.mods.utility.InventoryTweaksMod::new);
		assertTrue(m.enabled);
		assertFalse(bool(m, "keep_cursor"));
		assertEquals("3", ((Setting.Choice) get(m, "gui_scale")).value);
		assertTrue(bool(m, "click_outside"));
		assertEquals(20, ((Setting.Num) get(m, "dim")).get(), 1e-9);
	}

	@Test
	void tweaksAndKeepCursorBothOn() {
		var m = roundTrip("{\"inventory_tweaks\":{\"enabled\":true,\"settings\":{\"dim\":20}},\"inventory_mod\":{\"enabled\":true}}",
				net.newgen.client.mods.utility.InventoryTweaksMod::new);
		assertTrue(m.enabled);
		assertTrue(bool(m, "keep_cursor"));
		assertEquals(20, ((Setting.Num) get(m, "dim")).get(), 1e-9);
	}

	// ---- 7. Auto Text <- Auto Text Actions ----

	@Test
	void actionsOnHotkeyOff() {
		var m = roundTrip("{\"auto_text_hotkey\":{\"enabled\":false,\"settings\":{\"key_1\":72,\"text_1\":\"/spawn\"}},"
				+ "\"auto_text_actions\":{\"enabled\":true,\"settings\":{\"on_join\":\"hi\",\"on_death\":\"/back\"}}}",
				net.newgen.client.mods.controls.AutoTextHotkeyMod::new);
		assertTrue(m.enabled);
		assertTrue(bool(m, "events"));
		assertFalse(bool(m, "hotkeys"), "the keys stay quiet as before");
		assertEquals("hi", ((Setting.Text) get(m, "on_join")).value);
		assertEquals("/back", ((Setting.Text) get(m, "on_death")).value);
		assertEquals("/spawn", ((Setting.Text) get(m, "text_1")).value);
	}

	@Test
	void hotkeyOnActionsOff() {
		var m = roundTrip("{\"auto_text_hotkey\":{\"enabled\":true,\"settings\":{\"text_1\":\"/spawn\"}},"
				+ "\"auto_text_actions\":{\"enabled\":false,\"settings\":{\"on_join\":\"hi\"}}}",
				net.newgen.client.mods.controls.AutoTextHotkeyMod::new);
		assertTrue(m.enabled);
		assertTrue(bool(m, "hotkeys"));
		assertFalse(bool(m, "events"));
		assertEquals("hi", ((Setting.Text) get(m, "on_join")).value);
	}

	@Test
	void hotkeyAndActionsBothOn() {
		var m = roundTrip("{\"auto_text_hotkey\":{\"enabled\":true},\"auto_text_actions\":{\"enabled\":true}}",
				net.newgen.client.mods.controls.AutoTextHotkeyMod::new);
		assertTrue(m.enabled);
		assertTrue(bool(m, "hotkeys"));
		assertTrue(bool(m, "events"));
	}

	@Test
	void hotkeyAndActionsBothOff() {
		var m = roundTrip("{\"auto_text_hotkey\":{\"enabled\":false},\"auto_text_actions\":{\"enabled\":false}}",
				net.newgen.client.mods.controls.AutoTextHotkeyMod::new);
		assertFalse(m.enabled);
		assertTrue(bool(m, "hotkeys"), "turning Auto Text on later sends with keys as before");
		assertFalse(bool(m, "events"));
	}

	// ---- 8. Hotbar <- Hotbar Tweaks ----

	static final String TWEAKS = "\"invert\":true,\"no_wrap\":true,\"disable_scroll\":false,\"smooth\":true,\"smooth_speed\":40";
	static final String PLACE = "\"hide\":true,\"scale\":1.5,\"offset_x\":20,\"offset_y\":-10";

	static net.newgen.client.mods.hud.HotbarMod hotbar(String json) {
		return roundTrip(json, net.newgen.client.mods.hud.HotbarMod::new);
	}

	@Test
	void hotbarTweaksOnHotbarOff() {
		var h = hotbar("{\"hotbar\":{\"enabled\":false,\"settings\":{" + PLACE + "}},\"hotbar_tweaks\":{\"enabled\":true,\"settings\":{" + TWEAKS + "}}}");
		assertTrue(h.enabled);
		assertTrue(bool(h, "scroll_tweaks"));
		assertTrue(bool(h, "invert"));
		assertTrue(bool(h, "no_wrap"));
		assertTrue(bool(h, "smooth"));
		assertEquals(40, ((Setting.Num) get(h, "smooth_speed")).get(), 1e-9);
		assertFalse(h.hide.value, "the hotbar stays as vanilla draws it");
		assertEquals(1.0, h.scale.get(), 1e-9);
		assertEquals(0, h.offsetX.get(), 1e-9);
		assertEquals(0, h.offsetY.get(), 1e-9);
	}

	@Test
	void hotbarOnTweaksOff() {
		var h = hotbar("{\"hotbar\":{\"enabled\":true,\"settings\":{" + PLACE + "}},\"hotbar_tweaks\":{\"enabled\":false,\"settings\":{" + TWEAKS + "}}}");
		assertTrue(h.enabled);
		assertFalse(bool(h, "scroll_tweaks"));
		assertTrue(h.hide.value);
		assertEquals(1.5, h.scale.get(), 1e-9);
		assertEquals(20, h.offsetX.get(), 1e-9);
	}

	@Test
	void hotbarAndTweaksBothOn() {
		var h = hotbar("{\"hotbar\":{\"enabled\":true,\"settings\":{" + PLACE + "}},\"hotbar_tweaks\":{\"enabled\":true,\"settings\":{" + TWEAKS + "}}}");
		assertTrue(h.enabled);
		assertTrue(bool(h, "scroll_tweaks"));
		assertTrue(h.hide.value);
		assertEquals(-10, h.offsetY.get(), 1e-9);
	}

	@Test
	void hotbarAndTweaksBothOff() {
		var h = hotbar("{\"hotbar\":{\"enabled\":false,\"settings\":{" + PLACE + "}},\"hotbar_tweaks\":{\"enabled\":false,\"settings\":{" + TWEAKS + "}}}");
		assertFalse(h.enabled);
		assertFalse(bool(h, "scroll_tweaks"));
		assertTrue(h.hide.value, "its own values wait for it to be turned on");
	}

	// ---- a failing rule, a corrupt entry ----

	@Test
	void failingRuleKeepsItsGroupAndOthersMove() {
		java.util.Map<String, Merged.Row> rows = new java.util.LinkedHashMap<>();
		rows.put("broken_child", new Merged.Row("broken_parent", "t", (c, p, cs, ps, cOn, pOn) -> {
			throw new IllegalStateException("rule bug");
		}));
		rows.putAll(Merged.ROWS);
		String child = "{\"enabled\":true,\"settings\":{\"a\":1}}", parent = "{\"enabled\":false,\"settings\":{\"b\":2}}";
		JsonObject root = JsonParser.parseString("{\"broken_child\":" + child + ",\"broken_parent\":" + parent
				+ ",\"ping_nametags\":{\"enabled\":true},\"_menu\":{\"favourites\":[\"broken_child\"]}}").getAsJsonObject();
		assertTrue(Merged.migrate(root, rows));
		assertEquals(JsonParser.parseString(child), root.get("broken_child"), "the failed group's child is untouched");
		assertEquals(JsonParser.parseString(parent), root.get("broken_parent"), "and so is its parent");
		assertEquals(arr("broken_child"), root.getAsJsonObject("_menu").get("favourites"));
		assertFalse(root.has("ping_nametags"), "the other groups still move");
		assertTrue(root.getAsJsonObject("ping").getAsJsonObject("settings").get("nametags").getAsBoolean());
	}

	@Test
	void corruptPlaceIsNotCopied() {
		JsonObject root = load("{\"speed\":{\"enabled\":false,\"x\":0.25,\"y\":0.3,\"locked\":false,\"group\":\"\"},"
				+ "\"momentum\":{\"enabled\":true,\"x\":null,\"y\":\"oops\",\"locked\":7,\"group\":[1],\"settings\":{\"scale\":1.5}}}");
		JsonObject sp = root.getAsJsonObject("speed");
		assertTrue(sp.get("enabled").getAsBoolean());
		assertEquals(0.25, sp.get("x").getAsDouble(), 1e-9);
		assertEquals(0.3, sp.get("y").getAsDouble(), 1e-9);
		assertFalse(sp.get("locked").getAsBoolean());
		assertEquals("", sp.get("group").getAsString());
		assertEquals(1.5, sp.getAsJsonObject("settings").get("scale").getAsDouble(), 1e-9, "the rest still moves");
		JsonObject ok = load("{\"momentum\":{\"enabled\":true,\"x\":0.7,\"y\":0.1,\"locked\":true,\"group\":\"g\"}}");
		assertEquals(0.7, ok.getAsJsonObject("speed").get("x").getAsDouble(), 1e-9);
		assertEquals("g", ok.getAsJsonObject("speed").get("group").getAsString());
	}

	@Test
	void pingShowBringsTheHudBack() {
		PingMod p = roundTrip("{\"ping\":{\"enabled\":true,\"settings\":{\"show_hud\":false}}}", PingMod::new);
		assertFalse(p.visible());
		p.show();
		assertTrue(p.visible());
		assertTrue(bool(p, "show_hud"));
	}

	// ---- the menu state ----

	@Test
	void menuStateFollowsTheParent() {
		JsonObject root = JsonParser.parseString("{\"ping_nametags\":{\"enabled\":true},\"_menu\":{"
				+ "\"favourites\":[\"ping_nametags\",\"fps\"],\"hidden\":[\"ping_nametags\"],\"seen\":[\"ping\",\"ping_nametags\"],"
				+ "\"order\":[\"fps\",\"ping_nametags\",\"ping\"],\"changed\":{\"ping_nametags\":5},\"toggle_keys\":{\"ping_nametags\":72}}}").getAsJsonObject();
		assertTrue(Merged.migrate(root));
		JsonObject m = root.getAsJsonObject("_menu");
		assertEquals(arr("ping", "fps"), m.get("favourites"));
		assertEquals(arr(), m.get("hidden"), "a hidden child does not hide its parent");
		assertEquals(arr("ping"), m.get("seen"));
		assertEquals(arr("fps", "ping"), m.get("order"));
		assertFalse(m.getAsJsonObject("changed").has("ping_nametags"));
		assertFalse(m.getAsJsonObject("toggle_keys").has("ping_nametags"));
		assertFalse(root.has("ping_nametags"));
		assertFalse(Merged.migrate(root), "a migrated file has nothing left to move");
	}

	static JsonArray arr(String... ids) {
		JsonArray a = new JsonArray();
		for (String id : ids) a.add(id);
		return a;
	}
}
