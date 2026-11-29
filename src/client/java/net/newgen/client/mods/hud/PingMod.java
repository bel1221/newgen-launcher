package net.newgen.client.mods.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.HashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import java.util.UUID;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.newgen.client.core.Setting;
import net.newgen.client.mods.visual.AttachedTags;

/**
 * Your ping on the HUD, and (once the Ping on Nametags mod, see core.Merged) each player's ping next to their name
 * tag. Nametag hooks: EntityRendererPingMixin (vanilla tags, and invisible armour stands carrying a player's name) and
 * TextDisplayRendererMixin (server name tags drawn with text displays, see AttachedTags).
 */
public class PingMod extends ValueHud {
	public static PingMod I;

	private final Setting.Choice mode = choice("display_mode", "Display", "Number and unit", "Number and unit", "Number only", "Bars");
	private final Setting.Bool onHud = bool("show_hud", "Show on HUD", true);
	// The former Ping on Nametags mod: its switch and its options, ids as they were.
	private final Setting.Bool nametags = bool("nametags", "Show on nametags", false);
	private final Setting.Choice format = choice("ping_format", "Ping format", "[42ms]", "[42ms]", "42ms", "42");
	private final Setting.Choice side = choice("ping_side", "Ping position", "After name", "After name", "Before name");
	private final Setting.Bool colour = bool("ping_colour", "Colour by ping", true);
	private final Setting.Color plain = color("ping_text_colour", "Ping colour (when not by ping)", 0xFFAAAAAA);

	public PingMod() {
		super("ping", "Ping", "Your latency to the server (as the server reports it)", 0f, 0.18f, 80, 150, 1000);
		section("nametags", nametags, format, side, colour, plain);
		I = this;
	}

	/** Off = only the name tags show ping; the element leaves the screen and the HUD editor. */
	@Override
	public boolean visible() {
		return onHud.value;
	}

	@Override
	public void show() {
		onHud.value = true;
	}

	@Override
	protected double sample(Minecraft mc) {
		if (mc.player == null || mc.getConnection() == null) return Double.NaN;
		PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
		return info == null ? Double.NaN : info.getLatency();
	}

	@Override
	protected String text(double value, Minecraft mc) {
		int ms = (int) value;
		return switch (mode.value) {
			case "Number only" -> String.valueOf(ms);
			case "Bars" -> bars(ms);
			default -> ms + " ms";
		};
	}

	/** Five bars like the player list: full under 150 ms, one fewer per step up. */
	static String bars(int ms) {
		int n = ms < 0 ? 0 : ms < 150 ? 5 : ms < 300 ? 4 : ms < 600 ? 3 : ms < 1000 ? 2 : 1;
		return "|".repeat(n) + ".".repeat(5 - n);
	}

	/** The name tag with the ping added, or the original when off, not a player, or the ping is unknown. */
	public static Component decorate(Component original, Entity entity) {
		PingMod m = I;
		if (m == null || !m.enabled || !m.nametags.value || original == null) return original;
		Player player;
		if (entity instanceof Player p) player = p;
		else if (entity instanceof ArmorStand && entity.isInvisible() && (player = AttachedTags.owner(entity)) != null && AttachedTags.base) {}
		else return original;
		Tag t = tag(player);
		if (t == null) return original;
		// Cached per entity: rebuilt when the ping or the options change, or when the name itself changes (compared at
		// most once a tick: vanilla makes a fresh name Component every frame, so identity can't be the key).
		Decorated d = DECORATED.get(entity.getId());
		if (d == null) {
			if (DECORATED.size() > 1024) DECORATED.clear();
			DECORATED.put(entity.getId(), d = new Decorated());
		}
		ClientLevel level = Minecraft.getInstance().level;
		long tick = level == null ? 0 : level.getGameTime();
		if (d.tick != tick || d.original == null) {
			d.tick = tick;
			if (!original.equals(d.original)) {
				d.original = original;
				d.result = null;
			}
		}
		boolean before = before();
		if (d.result == null || d.version != t.version || d.before != before) {
			d.version = t.version;
			d.before = before;
			d.result = before
					? Component.empty().append(t.ping).append(" ").append(d.original)
					: Component.empty().append(d.original).append(" ").append(t.ping);
		}
		return d.result;
	}

	private static final class Decorated {
		long tick = Long.MIN_VALUE;
		Component original, result;
		int version;
		boolean before;
	}

	private static final Int2ObjectOpenHashMap<Decorated> DECORATED = new Int2ObjectOpenHashMap<>();

	/** True when ping goes on name tags. */
	public static boolean onNametags() {
		PingMod m = I;
		return m != null && m.enabled && m.nametags.value;
	}

	/** True when the ping goes before the name. */
	public static boolean before() {
		return I != null && I.side.value.equals("Before name");
	}

	/** A player's ping as drawn next to a text display name tag; rebuilt only when the ping or the options change. */
	public static final class Tag {
		int ms = -1, key, version;
		MutableComponent ping;
		public FormattedCharSequence text;
		public int width;
	}

	private static final HashMap<UUID, Tag> TAGS = new HashMap<>();
	// One counter for every Tag: a Tag made after TAGS is cleared never reuses a version a Decorated still holds.
	private static int VERSION;

	/** The ping tag for a player, or null when off or the ping is unknown. */
	public static Tag tag(Player player) {
		if (!onNametags()) return null;
		Minecraft mc = Minecraft.getInstance();
		ClientPacketListener connection = mc.getConnection();
		if (connection == null) return null;
		PlayerInfo info = connection.getPlayerInfo(player.getUUID());
		if (info == null || info.getLatency() <= 0) return null;
		PingMod m = I;
		int ms = info.getLatency();
		int key = (m.format.value.hashCode() * 31 + (m.colour.value ? 1 : 0)) * 31 + m.plain.current();
		Tag t = TAGS.get(player.getUUID());
		if (t == null) {
			if (TAGS.size() > 512) TAGS.clear();
			TAGS.put(player.getUUID(), t = new Tag());
		}
		if (t.ms != ms || t.key != key) {
			t.ms = ms;
			t.key = key;
			t.version = ++VERSION;
			t.ping = Component.literal(tagText(ms, m.format.value))
					.withColor((m.colour.value ? tagColour(ms) : m.plain.current()) & 0xFFFFFF);
			t.text = t.ping.getVisualOrderText();
			t.width = mc.font.width(t.text);
		}
		return t;
	}

	static String tagText(int ms, String format) {
		return switch (format) {
			case "42ms" -> ms + "ms";
			case "42" -> String.valueOf(ms);
			default -> "[" + ms + "ms]";
		};
	}

	/** Green when low, through yellow and orange, to red when high (0xRRGGBB). */
	static int tagColour(int ms) {
		if (ms < 50) return 0x55FF55;
		if (ms < 100) return 0xA8E05F;
		if (ms < 150) return 0xFFFF55;
		if (ms < 250) return 0xFFAA00;
		return 0xFF5555;
	}
}
