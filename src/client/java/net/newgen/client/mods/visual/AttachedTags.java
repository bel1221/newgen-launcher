package net.newgen.client.mods.visual;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;

/**
 * Server-made name tags: plugins (TAB-style "unlimited" tags, nameplate plugins, ModelEngine) hide the vanilla tag (team
 * nameTagVisibility, or vanilla itself hides the name of any entity that has a passenger) and draw the name with a text
 * display or an invisible armour stand that rides the player or floats just above their head. This finds the player such
 * an entity belongs to, so Nametag styling and Ping on nametags apply to it. No allocation: render thread only.
 */
public final class AttachedTags {
	/** Mixed into the text display render state (TextDisplayRenderStateMixin). */
	public interface State {
		Player newgen$owner();

		boolean newgen$base();

		void newgen$set(Player owner, boolean base);
	}

	/** Set by the last owner() call: true when the entity is the line the ping goes on (the one right on the player). */
	public static boolean base;

	private AttachedTags() {}

	/** The player whose name this text display or armour stand shows, or null. */
	public static Player owner(Entity e) {
		base = false;
		Entity v = e.getVehicle();
		for (int depth = 0; v != null && depth < 4; depth++, v = v.getVehicle()) {
			if (v instanceof Player p) {
				base = depth == 0 && firstTag(p) == e;
				return p;
			}
		}
		if (v != null || !nameplateShaped(e)) return null;
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null) return null;
		// Not riding: a name tag plugin teleports it exactly above the head every tick. Holograms that just happen to be
		// near a head must not take a player's style, so the match is strict: centred on the player (0.1 blocks), at
		// head height, and only for players whose vanilla tag is hidden (someone must be replacing it).
		List<AbstractClientPlayer> players = level.players();
		double x = e.getX(), y = e.getY(), z = e.getZ();
		for (int i = 0, n = players.size(); i < n; i++) {
			AbstractClientPlayer p = players.get(i);
			double dx = x - p.getX(), dz = z - p.getZ();
			if (dx * dx + dz * dz > 0.01) continue;
			double dy = y - (p.getY() + p.getBbHeight());
			if (dy < -0.5 || dy > 1.5 || !vanillaHidden(p)) continue;
			base = dy < 0.6; // the lowest line gets the ping
			return p;
		}
		return null;
	}

	/** A text display that always faces the camera (CENTER billboard, as name tag plugins use), or an armour stand. */
	private static boolean nameplateShaped(Entity e) {
		if (e instanceof ArmorStand) return true;
		if (!(e instanceof Display d)) return false;
		Display.RenderState rs = d.renderState();
		return rs != null && rs.billboardConstraints() == Display.BillboardConstraints.CENTER;
	}

	private static Entity firstTag(Player p) {
		List<Entity> riders = p.getPassengers();
		for (int i = 0, n = riders.size(); i < n; i++) {
			Entity r = riders.get(i);
			if (r instanceof Display.TextDisplay || r instanceof ArmorStand) return r;
		}
		return null;
	}

	private static boolean vanillaHidden(Player p) {
		if (p.isVehicle()) return true;
		PlayerTeam team = p.getTeam();
		return team != null && team.getNameTagVisibility() != Team.Visibility.ALWAYS;
	}
}
