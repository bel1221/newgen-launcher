package net.newgen.client.mods.utility;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Puts a picture file (PNG) on the system clipboard as an image, so it pastes into Discord, Paint, Word...
 * The game's own clipboard (GLFW) holds text only and AWT may be missing or headless in the game's runtime, so on
 * Windows this asks Windows PowerShell (part of every Windows 10/11) to do it with .NET's Clipboard.SetImage, which
 * keeps the picture on the clipboard after PowerShell exits. The file path goes in through an environment variable,
 * never into the script text, so no file name can break or inject into the command. Runs on its own thread: starting
 * PowerShell takes a few hundred milliseconds.
 */
public final class ImageClipboard {
	static final String SCRIPT = "$ErrorActionPreference='Stop';"
			+ "Add-Type -AssemblyName System.Windows.Forms;Add-Type -AssemblyName System.Drawing;"
			+ "$i=[System.Drawing.Image]::FromFile($env:NEWGEN_IMAGE);"
			+ "try{[System.Windows.Forms.Clipboard]::SetImage($i)}finally{$i.Dispose()}";

	private ImageClipboard() {
	}

	/** Whether copying an image is possible here (Windows only for now). */
	public static boolean supported() {
		return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
	}

	/** One copy at a time: repeated clicks (or a server's chat line) never pile up PowerShell processes. */
	private static final AtomicBoolean BUSY = new AtomicBoolean();

	/** Whether a copy is running now. */
	public static boolean busy() {
		return BUSY.get();
	}

	/**
	 * Copies the image in file to the clipboard in the background; done gets true on success (on that thread).
	 * Returns false, and does nothing, while another copy is still running.
	 */
	public static boolean copy(File file, Consumer<Boolean> done) {
		if (!BUSY.compareAndSet(false, true)) return false;
		Thread t = new Thread(() -> {
			boolean ok;
			try {
				ok = copyNow(file);
			} finally {
				BUSY.set(false);
			}
			done.accept(ok);
		}, "newgen-image-clipboard");
		t.setDaemon(true);
		t.start();
		return true;
	}

	/** Windows PowerShell by absolute path (never a powershell.exe found in the game's folder), or null if missing. */
	static File powershell() {
		String root = System.getenv("SystemRoot");
		if (root == null || root.isBlank()) root = "C:\\Windows";
		File exe = new File(root, "System32\\WindowsPowerShell\\v1.0\\powershell.exe");
		return exe.isFile() ? exe : null;
	}

	/** The blocking copy; true when PowerShell reported success. */
	static boolean copyNow(File file) {
		if (!supported() || file == null || !file.isFile()) return false;
		File exe = powershell();
		if (exe == null) return false;
		try {
			String encoded = Base64.getEncoder().encodeToString(SCRIPT.getBytes(StandardCharsets.UTF_16LE));
			ProcessBuilder pb = new ProcessBuilder(exe.getAbsolutePath(), "-NoProfile", "-NonInteractive", "-STA",
					"-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-EncodedCommand", encoded);
			pb.environment().put("NEWGEN_IMAGE", file.getAbsolutePath());
			pb.redirectErrorStream(true);
			pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
			Process p = pb.start();
			if (!p.waitFor(15, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				return false;
			}
			return p.exitValue() == 0;
		} catch (Exception e) {
			return false;
		}
	}
}
