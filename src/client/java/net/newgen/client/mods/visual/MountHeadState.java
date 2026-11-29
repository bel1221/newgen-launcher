package net.newgen.client.mods.visual;

/**
 * Clean View, headless horse: added to the horse-family and camel render states (MountRenderStateMixin). Set when the
 * state is extracted, read when the model is posed, since the models are shared and drawn later than extraction.
 */
public interface MountHeadState {
	boolean newgen$headless();

	void newgen$setHeadless(boolean headless);
}
