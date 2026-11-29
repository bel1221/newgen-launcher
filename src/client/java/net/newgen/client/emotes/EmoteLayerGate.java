package net.newgen.client.emotes;

import java.util.function.Supplier;

/**
 * Which player models get the emote animation layer. Player Animation Library builds its layers once, when a client
 * player entity is constructed, and ticks every layer of every player 20 times a second (an idle controller still
 * runs its state handler and allocates a callback each tick). Emotes are local only, so only two kinds of model need
 * the layer: the local player (rebuilt on respawn, dimension change and rejoin, so it gets a fresh layer each time) and
 * the emote wheel's stand-in preview figures, which are built inside {@link #preview}. Every other player gets none.
 * <p>
 * Client (render) thread only.
 */
public final class EmoteLayerGate {
	private static int previewDepth;

	private EmoteLayerGate() {}

	/** Whether a player model being constructed now gets the emote layer. */
	public static boolean wants(boolean localPlayer) {
		return localPlayer || previewDepth > 0;
	}

	/** Builds a wheel preview figure: player models constructed inside get the emote layer. */
	public static <T> T preview(Supplier<T> build) {
		previewDepth++;
		try {
			return build.get();
		} finally {
			previewDepth--;
		}
	}
}
