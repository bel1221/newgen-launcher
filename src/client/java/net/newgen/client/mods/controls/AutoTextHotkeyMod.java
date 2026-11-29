package net.newgen.client.mods.controls;

import net.minecraft.client.Minecraft;
import net.newgen.client.core.Mod;
import net.newgen.client.core.Setting;

/**
 * Auto Text: keys that send a chat message or command (one send per key press), and (once the Auto Text Actions mod,
 * see core.Merged) a message or command sent once when you join a world or die.
 */
public class AutoTextHotkeyMod extends Mod {
	private static final int SLOTS = 5;

	private final Setting.Bool hotkeys = bool("hotkeys", "Send with keys", true);
	private final Setting.Key[] keys = new Setting.Key[SLOTS];
	private final Setting.Text[] texts = new Setting.Text[SLOTS];
	private final boolean[] wasDown = new boolean[SLOTS];
	// The former Auto Text Actions mod: its switch and its options, ids as they were.
	private final Setting.Bool events;
	private final Setting.Text onJoin, onDeath;

	private Object lastConnection;
	private boolean wasDead;

	public AutoTextHotkeyMod() {
		super("auto_text_hotkey", "Auto Text", "Send a chat message or command with a key, or when you join or die");
		for (int i = 0; i < SLOTS; i++) {
			keys[i] = key("key_" + (i + 1), "Key " + (i + 1), -1);
			texts[i] = text("text_" + (i + 1), "Text " + (i + 1), "");
		}
		events = bool("events", "Send on join / death", false);
		onJoin = text("on_join", "On join", "");
		onDeath = text("on_death", "On death", "");
		section("events", events, onJoin, onDeath);
	}

	void tick(Minecraft mc) {
		boolean screenOpen = mc.screen != null;
		for (int i = 0; i < SLOTS; i++) {
			boolean down = enabled && hotkeys.value && keys[i].isDown(mc);
			if (fires(down, wasDown[i], screenOpen)) ControlsMods.send(mc, texts[i].value);
			wasDown[i] = armed(down, screenOpen);
		}
		events(mc);
	}

	private void events(Minecraft mc) {
		if (mc.player == null) {
			lastConnection = null;
			wasDead = false;
			return;
		}
		// The connection object is new for every world or server joined.
		boolean joined = mc.player.connection != lastConnection;
		lastConnection = mc.player.connection;
		boolean dead = mc.player.isDeadOrDying();
		if (enabled && events.value) {
			if (joined) ControlsMods.send(mc, onJoin.value);
			if (dead && !wasDead) ControlsMods.send(mc, onDeath.value);
		}
		wasDead = dead;
	}

	/** Sends only on a fresh press made in game, with no screen open. */
	static boolean fires(boolean down, boolean wasDown, boolean screenOpen) {
		return !screenOpen && down && !wasDown;
	}

	/**
	 * While a screen is open the key counts as already held, so a key still down when the screen closes (Enter that sent
	 * a chat line, Escape, a key typed into a text box) does not send. It must be released and pressed again in game.
	 */
	static boolean armed(boolean down, boolean screenOpen) {
		return screenOpen || down;
	}
}
