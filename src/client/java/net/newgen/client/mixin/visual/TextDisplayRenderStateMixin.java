package net.newgen.client.mixin.visual;

import net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState;
import net.minecraft.world.entity.player.Player;
import net.newgen.client.mods.visual.AttachedTags;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Nametag: which player a text display shows the name of (see AttachedTags). */
@Mixin(TextDisplayEntityRenderState.class)
public class TextDisplayRenderStateMixin implements AttachedTags.State {
	@Unique private Player newgen$owner;
	@Unique private boolean newgen$base;

	@Override
	public Player newgen$owner() {
		return newgen$owner;
	}

	@Override
	public boolean newgen$base() {
		return newgen$base;
	}

	@Override
	public void newgen$set(Player owner, boolean base) {
		newgen$owner = owner;
		newgen$base = base;
	}
}
