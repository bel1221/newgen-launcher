package net.newgen.client.core;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Mods that were folded into another mod's options. Mods.load() runs migrate() on the whole config file (and every
 * profile, which loads the same way) before any mod reads its entry, so an old file loads with the same behaviour and
 * nothing of the old mod is lost on the next save (save() only writes mods that exist).
 *
 * <p>Permanent: never delete a row. A config from before a merge can turn up at any time (an old profile, a backup).
 * No game classes here, so the rules are unit-tested (MergedTest).
 */
public final class Merged {
	/** What a group does beyond the shared steps; old = the two entries as saved, before anything moved. */
	interface Rule {
		void apply(JsonObject child, JsonObject parent, JsonObject childSettings, JsonObject parentSettings, boolean childOn, boolean parentOn);
	}

	private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("newgen_client");

	record Row(String parent, String toggle, Rule rule) {
	}

	static final Map<String, Row> ROWS = new LinkedHashMap<>();

	/** child id -> parent id. */
	public static final Map<String, String> MERGED = new LinkedHashMap<>();

	private Merged() {
	}

	/** toggle: the parent's switch that takes the child's on/off (null = none). */
	private static void add(String child, String parent, String toggle, Rule rule) {
		ROWS.put(child, new Row(parent, toggle, rule));
		MERGED.put(child, parent);
	}

	static {
		// 1. Ping on Nametags -> Ping: "Show on nametags". Ping turns on for it; when Ping itself was off its HUD stays hidden.
		add("ping_nametags", "ping", "nametags", (c, p, cs, ps, cOn, pOn) -> {
			if (cOn && !pOn) ps.addProperty("show_hud", false);
		});
		// 2. Momentum -> Speed (the same element). Used alone, Momentum's place and look carry over and Speed is set
		// to show what it showed: m/s, two decimals, no smoothing, horizontal unless vertical speed counted. Speed wins
		// when both were on.
		add("momentum", "speed", null, (c, p, cs, ps, cOn, pOn) -> {
			if (!cOn || pOn) return;
			copyPlace(c, p);
			for (var s : cs.entrySet()) if (!s.getKey().equals("ground_speed")) ps.add(s.getKey(), s.getValue().deepCopy());
			ps.addProperty("speed_measure", !cs.has("ground_speed") || bool(cs, "ground_speed") ? "Horizontal" : "3D");
			ps.addProperty("speed_unit", "m/s");
			ps.addProperty("decimals", 2);
			ps.addProperty("smoothing", 0);
			ps.addProperty("show_unit", true);
		});
		// 3. Shiny Pots -> Glint Colorizer: "Glint on potions". Glint Colorizer off before -> it no longer recolours,
		// unless Shiny Pots' "Custom glint colour" was on: then it recolours in that colour (it tinted every glint).
		add("shiny_pots", "glint_colorizer", "potions", (c, p, cs, ps, cOn, pOn) -> {
			if (pOn || !cOn) return;
			boolean custom = bool(cs, "custom_glint");
			ps.addProperty("recolour", custom);
			if (custom && cs.has("glint_color")) ps.add("color", cs.get("glint_color").deepCopy());
		});
		// 4. Overlays -> Clean View: "Screen overlays". One wobble slider (distortion): Clean View on with "No nausea"
		// (default on) -> 0; else Overlays on -> its value; else 100. Clean View off before -> its own hides stay off.
		add("overlay", "clean_view", "overlays", (c, p, cs, ps, cOn, pOn) -> {
			boolean nausea = !ps.has("nausea") || bool(ps, "nausea");
			if (nausea && (pOn || !cOn)) ps.addProperty("distortion", 0);
			else if (cOn) ps.add("distortion", cs.has("distortion") ? cs.get("distortion").deepCopy() : new com.google.gson.JsonPrimitive(100));
			else ps.addProperty("distortion", 100);
			if (!pOn && cOn) for (String own : new String[]{"own_particles", "lightning", "wither_aura"}) ps.addProperty(own, false);
		});
		// 5. Screenshot Manager -> Screenshot: "Screenshot manager" (open key, button, favourites). Screenshot off
		// before -> it stays quiet after a screenshot: no chat buttons, no toast, no auto copy, the vanilla message.
		add("screenshot_manager", "screenshot", "manager", (c, p, cs, ps, cOn, pOn) -> {
			if (pOn || !cOn) return;
			for (String k : new String[]{"actions", "preview", "auto_copy", "auto_copy_image", "compact"}) ps.addProperty(k, false);
		});
		// 6. Keep Cursor -> Inventory Tweaks: "Keep cursor between screens". Inventory Tweaks off before -> its own
		// scale, click-outside and dim stay vanilla.
		add("inventory_mod", "inventory_tweaks", "keep_cursor", (c, p, cs, ps, cOn, pOn) -> {
			if (pOn || !cOn) return;
			ps.addProperty("gui_scale", "Unchanged");
			ps.addProperty("click_outside", false);
			ps.addProperty("dim", 75);
		});
		// 7. Auto Text Actions -> Auto Text (was Auto Text Hotkey): "Send on join / death". Auto Text Hotkey off
		// before -> its keys stay quiet ("Send with keys" off).
		add("auto_text_actions", "auto_text_hotkey", "events", (c, p, cs, ps, cOn, pOn) -> {
			if (cOn && !pOn) ps.addProperty("hotkeys", false);
		});
		// 8. Hotbar Tweaks -> Hotbar (Controls -> HUD): "Scroll tweaks". Hotbar off before -> it stays where and as
		// big as vanilla's (its hide / scale / move go back to their defaults).
		add("hotbar_tweaks", "hotbar", "scroll_tweaks", (c, p, cs, ps, cOn, pOn) -> {
			if (!cOn || pOn) return;
			ps.addProperty("hide", false);
			ps.addProperty("scale", 1.0);
			ps.addProperty("offset_x", 0);
			ps.addProperty("offset_y", 0);
		});
	}

	/** Moves every merged mod's entry into its parent; true when the file had any. */
	public static boolean migrate(JsonObject root) {
		return migrate(root, ROWS);
	}

	/**
	 * Each group is worked out on copies and only written back once its rule has run, so a group that fails keeps
	 * its old entries as they were (and is tried again next load) while the others still move.
	 */
	static boolean migrate(JsonObject root, Map<String, Row> rows) {
		boolean any = false;
		for (Map.Entry<String, Row> e : rows.entrySet()) {
			String childId = e.getKey();
			Row row = e.getValue();
			if (!root.has(childId)) continue;
			if (!root.get(childId).isJsonObject()) {
				root.remove(childId); // not an entry at all: nothing to carry over
				continue;
			}
			try {
				JsonObject child = root.getAsJsonObject(childId).deepCopy();
				JsonObject parent = root.has(row.parent) && root.get(row.parent).isJsonObject() ? root.getAsJsonObject(row.parent).deepCopy() : new JsonObject();
				boolean childOn = bool(child, "enabled"), parentOn = bool(parent, "enabled");
				JsonObject cs = object(child, "settings"), ps = object(parent, "settings");
				parent.add("settings", ps);
				// The child's options: only those the parent lacks (the parent's own value wins a shared id).
				for (Map.Entry<String, JsonElement> s : cs.entrySet()) if (!ps.has(s.getKey())) ps.add(s.getKey(), s.getValue().deepCopy());
				if (row.toggle != null) ps.addProperty(row.toggle, childOn);
				parent.addProperty("enabled", parentOn || childOn);
				if (row.rule != null) row.rule.apply(child, parent, cs, ps, childOn, parentOn);
				root.add(row.parent, parent);
				root.remove(childId);
				any = true;
				if (root.has("_menu") && root.get("_menu").isJsonObject()) menu(root.getAsJsonObject("_menu"), childId, row.parent);
			} catch (Exception ex) {
				LOG.warn("Could not move {} into {}, keeping both entries as they were", childId, row.parent, ex);
			}
		}
		return any;
	}

	/** Copies a HUD element's place (x, y, locked, group) from one entry to another, only values of the right type. */
	static void copyPlace(JsonObject from, JsonObject to) {
		for (String k : new String[]{"x", "y"}) if (from.has(k) && from.get(k).isJsonPrimitive() && from.getAsJsonPrimitive(k).isNumber()) to.add(k, from.get(k).deepCopy());
		if (from.has("locked") && from.get("locked").isJsonPrimitive() && from.getAsJsonPrimitive("locked").isBoolean()) to.add("locked", from.get("locked").deepCopy());
		if (from.has("group") && from.get("group").isJsonPrimitive() && from.getAsJsonPrimitive("group").isString()) to.add("group", from.get("group").deepCopy());
	}

	/**
	 * The menu state: a starred child stars its parent, seen and the custom order follow the parent; hiding, the
	 * last-changed time and a toggle key belonged to the child's own card and switch, so they go with it (a hidden
	 * child must not hide its parent, and its key would now flip the parent).
	 */
	private static void menu(JsonObject m, String child, String parent) {
		remap(m, "favourites", child, parent);
		remap(m, "seen", child, parent);
		remap(m, "order", child, parent);
		remap(m, "hidden", child, null);
		if (m.has("changed") && m.get("changed").isJsonObject()) m.getAsJsonObject("changed").remove(child);
		if (m.has("toggle_keys") && m.get("toggle_keys").isJsonObject()) m.getAsJsonObject("toggle_keys").remove(child);
	}

	/** child -> to in a list of ids (dropped when to is null or already there, so the list keeps no duplicates). */
	private static void remap(JsonObject m, String key, String child, String to) {
		if (!m.has(key) || !m.get(key).isJsonArray()) return;
		JsonArray out = new JsonArray();
		java.util.Set<String> in = new java.util.HashSet<>();
		for (JsonElement el : m.getAsJsonArray(key)) {
			String id = el.isJsonPrimitive() ? el.getAsString() : null;
			if (id == null) continue;
			if (id.equals(child)) id = to;
			if (id != null && in.add(id)) out.add(id);
		}
		m.add(key, out);
	}

	static boolean bool(JsonObject o, String key) {
		try {
			return o.has(key) && o.get(key).getAsBoolean();
		} catch (Exception e) {
			return false;
		}
	}

	static JsonObject object(JsonObject o, String key) {
		return o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : new JsonObject();
	}

	/** A value of a saved settings object, or def when missing or of another type. */
	static String string(JsonObject s, String key, String def) {
		try {
			return s.has(key) ? s.get(key).getAsString() : def;
		} catch (Exception e) {
			return def;
		}
	}
}
