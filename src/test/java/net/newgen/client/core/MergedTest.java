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
	}

	@Test
	void newConfigUntouched() {
		PingMod p = roundTrip("{\"ping\":{\"enabled\":true,\"settings\":{\"show_hud\":false,\"nametags\":true}}}", PingMod::new);
		assertFalse(p.visible());
		assertTrue(bool(p, "nametags"));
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
