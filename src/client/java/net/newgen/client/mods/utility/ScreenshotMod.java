package net.newgen.client.mods.utility;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.Identifier;
import net.newgen.client.core.Mod;
import net.newgen.client.core.Mods;
import net.newgen.client.core.Setting;

/**
 * Adds clickable actions under the "Saved screenshot" chat line (hook: ScreenshotMixin), and (once the Screenshot
 * Manager mod, see core.Merged) a screen listing the screenshots folder with a large preview; open folder, delete,
 * copy path, favourite.
 */
public class ScreenshotMod extends Mod {
	public static ScreenshotMod INSTANCE;

	private final Setting.Bool actions = bool("actions", "Show actions in chat", true);
	private final Setting.Bool autoCopyImage = bool("auto_copy_image", "Copy image automatically", false);
	private final Setting.Bool autoCopy = bool("auto_copy", "Copy file path automatically", false);
	private final Setting.Bool compact = bool("compact", "Compact chat message", false);
	private final Setting.Bool preview = bool("preview", "Show preview toast", true);
	// The former Screenshot Manager mod: its switch and its options, ids as they were.
	private final Setting.Bool manager = bool("manager", "Screenshot manager", false);
	private final Setting.Key openKey = key("open_key", "Open screenshot manager", -1);
	/** Favourite file names, one per line (player data, kept from the Screenshot Manager mod). */
	private final Setting.Hidden favourites = new Setting.Hidden("favourites", "");
	private final KeyPoll poll = new KeyPoll();

	public ScreenshotMod() {
		super("screenshot", "Screenshot", "Open folder / copy image / copy path buttons after a screenshot");
		INSTANCE = this;
		Setting open = action("open_manager", "Screenshots", "newgen_client.screenshot_manager.open", () -> open(Minecraft.getInstance()));
		settings.add(favourites);
		section("manager", manager, openKey, open);
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (poll.clicked(mc, openKey) && enabled && manager.value) open(mc);
		});
	}

	// ---- the screenshot manager ----

	private void open(Minecraft mc) {
		mc.setScreen(new ScreenshotManagerScreen(this, mc.screen));
	}

	static File folder() {
		return new File(Minecraft.getInstance().gameDirectory, "screenshots");
	}

	/** The PNG files of the folder, newest first. */
	static List<File> list() {
		File[] files = folder().listFiles(f -> f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".png"));
		List<File> out = new ArrayList<>();
		if (files != null) out.addAll(List.of(files));
		out.sort(Comparator.comparingLong(File::lastModified).reversed().thenComparing(File::getName, Comparator.reverseOrder()));
		return out;
	}

	boolean isFavourite(String name) {
		return names().contains(name);
	}

	void toggleFavourite(String name) {
		Set<String> set = names();
		if (!set.remove(name)) set.add(name);
		favourites.value = String.join("\n", set);
		Mods.save();
	}

	void forget(String name) {
		Set<String> set = names();
		if (set.remove(name)) {
			favourites.value = String.join("\n", set);
			Mods.save();
		}
	}

	private Set<String> names() {
		Set<String> set = new LinkedHashSet<>();
		for (String s : favourites.value.split("\n")) if (!s.isBlank()) set.add(s);
		return set;
	}

	/** A width and height that fit inside maxW x maxH, keeping the aspect ratio. */
	static int[] fit(int w, int h, int maxW, int maxH) {
		if (w <= 0 || h <= 0) return new int[] {0, 0};
		double s = Math.min((double) maxW / w, (double) maxH / h);
		return new int[] {Math.max(1, (int) Math.floor(w * s)), Math.max(1, (int) Math.floor(h * s))};
	}

	/** Wraps the callback that reports the result of a screenshot. May run on a worker thread. */
	public static Consumer<Component> wrap(Consumer<Component> vanilla) {
		return message -> {
			ScreenshotMod m = INSTANCE;
			File file = m != null && m.enabled ? savedFile(message) : null;
			if (file == null) { // mod off, or the screenshot failed: vanilla says so
				vanilla.accept(message);
				return;
			}
			String path = file.getAbsolutePath();
			MutableComponent buttons = Component.empty()
					.append(button("open", new ClickEvent.OpenFile(file.getAbsoluteFile().getParentFile())))
					.append(" ")
					.append(button("copy_image", copyImageClick(file)))
					.append(" ")
					.append(button("copy", new ClickEvent.CopyToClipboard(path)));
			if (m.compact.value) {
				// One short line: "Screenshot: <name>" with the name clickable, then the buttons.
				MutableComponent line = Component.translatable("newgen_client.screenshot.compact", Component.literal(file.getName())
						.withStyle(s -> s.withUnderlined(true).withClickEvent(new ClickEvent.OpenFile(file))));
				if (m.actions.value) line.append(" ").append(buttons);
				vanilla.accept(line);
			} else {
				vanilla.accept(message);
				if (m.actions.value) vanilla.accept(buttons);
			}
			if (m.autoCopy.value) {
				Minecraft mc = Minecraft.getInstance();
				mc.execute(() -> mc.keyboardHandler.setClipboard(path));
			}
			if (m.autoCopyImage.value) copyImage(file, false);
			if (m.preview.value) ScreenshotPreviewToast.show(file);
		};
	}

	/** Id of the chat click that copies a screenshot as an image; handled on the client in ScreenClickMixin, never sent. */
	public static final Identifier COPY_IMAGE = Identifier.fromNamespaceAndPath("newgen_client", "copy_image");

	/** Whether file is a .png inside the game's screenshots folder. */
	public static boolean inScreenshots(File file) {
		try {
			File dir = new File(Minecraft.getInstance().gameDirectory, "screenshots").getCanonicalFile();
			File f = file.getCanonicalFile();
			return f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".png") && f.toPath().startsWith(dir.toPath());
		} catch (java.io.IOException e) {
			return false;
		}
	}

	private static ClickEvent copyImageClick(File file) {
		return new ClickEvent.Custom(COPY_IMAGE, Optional.of(StringTag.valueOf(file.getAbsolutePath())));
	}

	/**
	 * Copies the picture itself (not its path) to the clipboard in the background, then says so on the action bar.
	 * Where that is not possible (not Windows, PowerShell blocked) the path is copied instead, and the message says that.
	 * announce: show a "Copying image..." line first (PowerShell takes a few seconds to start).
	 */
	public static void copyImage(File file, boolean announce) {
		Minecraft mc = Minecraft.getInstance();
		// While a copy is still running a new request starts nothing: it only shows that one is under way.
		if (announce || ImageClipboard.busy()) mc.execute(() -> mc.gui.setOverlayMessage(Component.translatable("newgen_client.screenshot.copying"), false));
		ImageClipboard.copy(file, ok -> mc.execute(() -> {
			if (!ok) mc.keyboardHandler.setClipboard(file.getAbsolutePath());
			mc.gui.setOverlayMessage(Component.translatable(ok ? "newgen_client.screenshot.copied_image" : "newgen_client.screenshot.copied_path_instead"), false);
		}));
	}

	/** A chat button, "[Open folder]", "[Copy image]" or "[Copy path]" in the game's language, with its hover hint. */
	private static MutableComponent button(String which, ClickEvent click) {
		return Component.translatable("newgen_client.screenshot." + which).withStyle(s -> s.withColor(ChatFormatting.AQUA)
				.withClickEvent(click).withHoverEvent(new HoverEvent.ShowText(Component.translatable("newgen_client.screenshot." + which + ".hint"))));
	}

	/** The success message carries the file as a click event on its file-name argument. */
	private static File savedFile(Component message) {
		if (!(message.getContents() instanceof TranslatableContents contents)) return null;
		for (Object arg : contents.getArgs()) {
			if (arg instanceof Component c && c.getStyle().getClickEvent() instanceof ClickEvent.OpenFile open) return open.file();
		}
		return null;
	}
}
