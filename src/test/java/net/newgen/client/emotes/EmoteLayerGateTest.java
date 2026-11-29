package net.newgen.client.emotes;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Only the local player and the wheel's preview figures get the emote layer; other players never do. */
class EmoteLayerGateTest {
	@Test
	void localPlayerAlwaysOthersNever() {
		assertTrue(EmoteLayerGate.wants(true));
		assertFalse(EmoteLayerGate.wants(false));
	}

	@Test
	void previewFiguresGetTheLayerOnlyWhileBuilt() {
		assertTrue(EmoteLayerGate.preview(() -> EmoteLayerGate.wants(false)));
		// Nested builds stay inside the preview until the outer one ends.
		assertTrue(EmoteLayerGate.preview(() -> EmoteLayerGate.preview(() -> true) && EmoteLayerGate.wants(false)));
		assertFalse(EmoteLayerGate.wants(false));
	}

	@Test
	void aFailedPreviewBuildDoesNotLeakTheLayerToOtherPlayers() {
		assertThrows(IllegalStateException.class, () -> EmoteLayerGate.preview(() -> {
			throw new IllegalStateException("renderer trouble");
		}));
		assertFalse(EmoteLayerGate.wants(false));
	}
}
