package rp.soulperk;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * config/soulperk.json. Unknown fields are ignored by Gson; missing fields keep the defaults
 * assigned at construction (Gson only overwrites fields that are present in the file).
 */
public final class PerkConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final String FILE_NAME = "soulperk.json";

	public boolean detectGlitch = true;
	public boolean grantOnBreak = true;
	public boolean movementEfficiency = true;
	public boolean stackWithVanilla = false;
	public boolean upgradeOnly = true;
	public double[] speedPerLevel = {0.0405, 0.0510, 0.0615};
	public Feedback feedback = new Feedback();
	public Messages messages = new Messages();

	public static final class Feedback {
		public boolean actionBar = true;
		public boolean sound = true;
	}

	public static final class Messages {
		public String gained = "Soul Speed perk gained (%s)";
		public String lost = "Soul Speed perk lost";
		public String removed = "Soul Speed perk removed";
	}

	public double speedForLevel(int level) {
		return PerkMath.speedForLevel(level, speedPerLevel);
	}

	public String gainedMessage(int level) {
		String template = messages != null && messages.gained != null ? messages.gained : "Soul Speed perk gained (%s)";
		try {
			return String.format(template, PerkMath.roman(level));
		} catch (RuntimeException e) {
			return template;
		}
	}

	public String lostMessage() {
		return messages != null && messages.lost != null ? messages.lost : "Soul Speed perk lost";
	}

	public String removedMessage() {
		return messages != null && messages.removed != null ? messages.removed : "Soul Speed perk removed";
	}

	/**
	 * Re-establish invariants after deserialisation (null sub-objects, wrong-length arrays, invalid
	 * entries). Invalid speedPerLevel entries are replaced by the vanilla value and logged, so the
	 * re-saved file matches what is actually used (and NaN/Infinity never reach the serialiser).
	 */
	private PerkConfig sanitize() {
		if (feedback == null) {
			feedback = new Feedback();
		}
		if (messages == null) {
			messages = new Messages();
		}
		if (speedPerLevel == null || speedPerLevel.length != PerkMath.MAX_LEVEL) {
			double[] fixed = PerkMath.VANILLA_SPEED.clone();
			if (speedPerLevel != null) {
				System.arraycopy(speedPerLevel, 0, fixed, 0, Math.min(speedPerLevel.length, fixed.length));
				SoulPerk.LOGGER.warn("config speedPerLevel had {} entries; expected {} (levels I..III), {}",
						speedPerLevel.length, PerkMath.MAX_LEVEL,
						speedPerLevel.length < PerkMath.MAX_LEVEL ? "padded with vanilla values" : "extra entries dropped");
			}
			speedPerLevel = fixed;
		}
		for (int i = 0; i < PerkMath.MAX_LEVEL; i++) {
			double v = speedPerLevel[i];
			if (Double.isNaN(v) || Double.isInfinite(v) || v < 0.0) {
				SoulPerk.LOGGER.warn("config speedPerLevel[{}] = {} is invalid (must be a finite number >= 0); using vanilla {}",
						i, v, PerkMath.VANILLA_SPEED[i]);
				speedPerLevel[i] = PerkMath.VANILLA_SPEED[i];
			}
		}
		return this;
	}

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	/**
	 * Strict load (used by {@code /soulperk admin reload}): writes defaults on first run, otherwise
	 * parses, sanitises and re-saves the file. Throws {@link IOException} when the file cannot be
	 * read and lets Gson's unchecked exceptions escape (JsonSyntaxException for malformed or empty JSON, plus
	 * NumberFormatException / IllegalArgumentException for non-numeric or null entries in
	 * {@code speedPerLevel}). The user's file is never overwritten on failure.
	 */
	public static PerkConfig loadOrThrow() throws IOException {
		Path file = path();
		if (!Files.exists(file)) {
			PerkConfig defaults = new PerkConfig();
			defaults.save();
			return defaults;
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			PerkConfig cfg = GSON.fromJson(reader, PerkConfig.class);
			if (cfg == null) {
				// Gson returns null (no exception) for a 0-byte, whitespace-only or literal `null` file; treat it
				// like any other unparseable input so startup logs the ERROR and reload keeps the running config.
				throw new JsonSyntaxException("file is empty (delete it to regenerate defaults)");
			}
			cfg.sanitize();
			// re-save so newly added keys show up for the user
			cfg.save();
			return cfg;
		}
	}

	/** Startup path. Never throws: falls back to defaults on any read/parse error (file left untouched). */
	public static PerkConfig load() {
		try {
			return loadOrThrow();
		} catch (IOException | RuntimeException e) {
			// RuntimeException covers JsonParseException and Gson's raw NumberFormatException /
			// IllegalArgumentException for bad speedPerLevel entries.
			SoulPerk.LOGGER.error("Failed to read {} ({}); using defaults. Fix the file and run /soulperk admin reload",
					path(), describe(e), e);
			return new PerkConfig();
		}
	}

	/** Root-cause message for admin feedback (Gson wraps the useful part, e.g. the JSON path, in the cause). */
	public static String describe(Throwable e) {
		Throwable root = e;
		while (root.getCause() != null && root.getCause() != root) {
			root = root.getCause();
		}
		String msg = root.getMessage();
		return msg == null || msg.isBlank() ? root.getClass().getSimpleName() : root.getClass().getSimpleName() + ": " + msg;
	}

	public void save() {
		Path file = path();
		try {
			// Serialise first so a serialisation failure can never leave a truncated file behind.
			String json = GSON.toJson(this);
			Files.createDirectories(file.getParent());
			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				writer.write(json);
			}
		} catch (IOException | RuntimeException e) {
			SoulPerk.LOGGER.error("Failed to write {}", file, e);
		}
	}
}
