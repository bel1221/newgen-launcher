package net.newgen.client.core;

import static com.mojang.brigadier.builder.LiteralArgumentBuilder.literal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.LiteralCommandNode;
import org.junit.jupiter.api.Test;

/** OneConfig's command roots leave the suggestion tree; every other command stays and still completes. */
class HiddenClientCommandsTest {
    @Test
    void oneconfigRootsAreRemovedOthersStay() throws Exception {
        CommandDispatcher<Object> d = new CommandDispatcher<>();
        LiteralCommandNode<Object> oneconfig = d.register(literal("oneconfig").then(literal("hud").executes(c -> 1)));
        d.register(literal("ocfg").redirect(oneconfig));
        d.register(literal("newgen").executes(c -> 1));
        d.register(literal("one").executes(c -> 1)); // a different command that only shares a prefix

        assertEquals(2, HiddenClientCommands.prune(d));
        assertNull(d.getRoot().getChild("oneconfig"));
        assertNull(d.getRoot().getChild("ocfg"));
        assertNotNull(d.getRoot().getChild("newgen"));
        assertNotNull(d.getRoot().getChild("one"));

        var suggestions = d.getCompletionSuggestions(d.parse("o", new Object())).get().getList();
        assertEquals(1, suggestions.size());
        assertEquals("one", suggestions.get(0).getText());
        assertTrue(d.parse("oneconfig hud", new Object()).getReader().canRead()); // no longer parses
        assertEquals(0, HiddenClientCommands.prune(d)); // idempotent
        assertEquals(0, HiddenClientCommands.prune(null));
    }
}
