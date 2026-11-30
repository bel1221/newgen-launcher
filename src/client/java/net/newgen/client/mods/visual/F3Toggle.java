package net.newgen.client.mods.visual;

/**
 * The F3+key show/hide state of one of our debug-style overlays (Hitboxes: F3+B, Chunk Borders: F3+G).
 *
 * While the mod is on, KeyboardHandlerMixin hands the F3+key press to {@link #press} and stops vanilla from also
 * handling it, so a press flips exactly one state, in singleplayer, on normal servers and on servers that reduce debug
 * info (where vanilla ignores F3+B/F3+G). Vanilla's own ENTITY_HITBOXES / CHUNK_BORDERS entries are neither read nor
 * written: they are saved across restarts, so reading them could start the overlay hidden for a reason the player no
 * longer remembers. This state lives only for the game session and starts at the mod's default every launch.
 */
public final class F3Toggle {
	private boolean flipped;

	/** Whether the overlay shows. hiddenUntilPressed false: shown until a press; true: hidden until a press. */
	public boolean visible(boolean hiddenUntilPressed) {
		return flipped == hiddenUntilPressed;
	}

	/** One F3+key press. Returns the new visibility, for the feedback line. */
	public boolean press(boolean hiddenUntilPressed) {
		flipped = !flipped;
		return visible(hiddenUntilPressed);
	}
}
