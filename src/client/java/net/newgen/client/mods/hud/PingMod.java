package net.newgen.client.mods.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.newgen.client.core.Setting;

/**
 * Your ping on the HUD, and (once the Ping on Nametags mod, see core.Merged) each player's ping next to their name
 * tag. Nametag hook: EntityRendererPingMixin.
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
		if (m == null || !m.enabled || !m.nametags.value || original == null || !(entity instanceof Player player)) return original;
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection == null) return original;
		PlayerInfo info = connection.getPlayerInfo(player.getUUID());
		if (info == null || info.getLatency() <= 0) return original;
		int ms = info.getLatency();
		MutableComponent ping = Component.literal(tagText(ms, m.format.value))
				.withColor((m.colour.value ? tagColour(ms) : m.plain.current()) & 0xFFFFFF);
		return m.side.value.equals("Before name")
				? Component.empty().append(ping).append(" ").append(original)
				: Component.empty().append(original).append(" ").append(ping);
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
