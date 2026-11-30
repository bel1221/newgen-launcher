package net.newgen.client.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The bundled NewGen Default profile: a fresh player (no config) starts with it, keys included; a player with a config
 * keeps it untouched; everyone sees it as a built-in profile that can be duplicated but not deleted.
 */
class DefaultProfileTest {
	/** Mods with the ids of the profile's spot-checked entries, all off by default (so "on" can only come from it). */
	private static final String[] SPOT = {"fps", "coordinates", "hitbox", "lighting", "emotes"};

	@BeforeAll
	static void mods(@TempDir Path first) {
		if (Mods.ALL.isEmpty()) for (String id : SPOT) Mods.register("HUD", new Mod(id, id, ""));
		Mods.useConfigDir(first);
		Mods.load(); // takes the code defaults (all off) before any file is read
	}

	private static Mod mod(String id) {
		for (Mod m : Mods.ALL) if (m.id.equals(id)) return m;
		throw new AssertionError(id);
	}

	@Test
	void bundledProfileIsPresent() {
		JsonObject data = Profiles.bundledData();
		assertNotNull(data, "default_profile.json is on the classpath");
		assertTrue(data.has(Profiles.KEYS));
		assertTrue(data.has("_menu"));
		// a fresh copy each call: changing one never changes the bundled one
		data.remove("fps");
		assertTrue(Profiles.bundledData().has("fps"));
	}

	@Test
	void freshPlayerGetsTheDefault(@TempDir Path dir) throws Exception {
		Mods.useConfigDir(dir);
		Mods.reload();
		for (String id : SPOT) assertTrue(mod(id).enabled, id + " is on in NewGen Default");
		JsonObject keys = Mods.takeFirstRunKeys();
		assertNotNull(keys);
		assertEquals("key.keyboard.right.shift", keys.get("key.newgen_client.open_mods").getAsString());
		assertNull(Mods.takeFirstRunKeys(), "the keys are applied once");

		Path file = dir.resolve("newgen_client.json");
		assertTrue(Files.exists(file), "saved as the player's config");
		JsonObject saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
		assertTrue(saved.getAsJsonObject("hitbox").get("enabled").getAsBoolean());
		assertFalse(saved.has(Profiles.KEYS), "game keys live in options.txt, not in the mod config");

		// the next launch reads the saved config: no keys again
		Mods.reload();
		assertNull(Mods.takeFirstRunKeys());
		assertTrue(mod("hitbox").enabled);
	}

	@Test
	void existingConfigIsUntouched(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("newgen_client.json");
		String own = "{\"fps\":{\"enabled\":false},\"hitbox\":{\"enabled\":false},\"lighting\":{\"enabled\":true}}";
		Files.writeString(file, own);
		Mods.useConfigDir(dir);
		Mods.reload();
		assertFalse(mod("fps").enabled);
		assertFalse(mod("hitbox").enabled);
		assertTrue(mod("lighting").enabled);
		assertFalse(mod("emotes").enabled, "not in the player's config: the code default, not the profile");
		assertNull(Mods.takeFirstRunKeys(), "a player with a config keeps their keys");
		assertEquals(own, Files.readString(file), "the file is not rewritten on load");
	}

	@Test
	void builtinProfileIsListedAndCanBeCloned(@TempDir Path dir) throws Exception {
		Mods.useConfigDir(dir);
		Files.writeString(dir.resolve("newgen_client.json"), "{}");
		Profiles.useConfigDir(dir);
		Profiles.load();
		Profiles.Profile builtin = Profiles.builtin();
		assertNotNull(builtin);
		assertEquals(Profiles.BUILTIN_ID, builtin.id);
		assertEquals("default", Profiles.active().id, "existing players stay on their own profile");
		assertEquals(2, Profiles.ALL.size());

		assertFalse(Profiles.canDelete(builtin));
		Profiles.delete(builtin);
		assertTrue(Profiles.ALL.contains(builtin), "cannot be deleted");

		Profiles.Profile copy = Profiles.duplicate(builtin, "NewGen Default");
		assertFalse(copy.builtin);
		assertEquals("NewGen Default 2", copy.name);
		JsonObject data = JsonParser.parseString(Files.readString(dir.resolve("newgen_profiles").resolve(copy.id + ".json"))).getAsJsonObject();
		assertTrue(data.getAsJsonObject("hitbox").get("enabled").getAsBoolean());
		assertTrue(data.has(Profiles.KEYS));
		assertTrue(Profiles.canDelete(copy), "the clone is the player's own");

		String index = Files.readString(dir.resolve("newgen_profiles").resolve("profiles.json"));
		assertFalse(index.contains("\"" + Profiles.BUILTIN_ID + "\""), "the built-in one is not stored in the list");

		// after a restart: still exactly one built-in profile, and the clone
		Profiles.load();
		assertEquals(3, Profiles.ALL.size());
		assertEquals(1, Profiles.ALL.stream().filter(p -> p.builtin).count());
	}
}
