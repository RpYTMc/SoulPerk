package rp.soulperk;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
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

	/** Re-establish invariants after deserialisation (null sub-objects, short arrays). */
	private PerkConfig sanitize() {
		if (feedback == null) {
			feedback = new Feedback();
		}
		if (messages == null) {
			messages = new Messages();
		}
		if (speedPerLevel == null || speedPerLevel.length < PerkMath.MAX_LEVEL) {
			double[] fixed = {0.0405, 0.0510, 0.0615};
			if (speedPerLevel != null) {
				System.arraycopy(speedPerLevel, 0, fixed, 0, speedPerLevel.length);
			}
			speedPerLevel = fixed;
		}
		return this;
	}

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	/** Loads the config, writing defaults on first run. Never throws: falls back to defaults on error. */
	public static PerkConfig load() {
		Path file = path();
		if (!Files.exists(file)) {
			PerkConfig defaults = new PerkConfig();
			defaults.save();
			return defaults;
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			PerkConfig cfg = GSON.fromJson(reader, PerkConfig.class);
			if (cfg == null) {
				SoulPerk.LOGGER.warn("Config {} is empty; using defaults", file);
				return new PerkConfig();
			}
			cfg.sanitize();
			// re-save so newly added keys show up for the user
			cfg.save();
			return cfg;
		} catch (IOException | JsonParseException e) {
			SoulPerk.LOGGER.error("Failed to read {}; using defaults", file, e);
			return new PerkConfig();
		}
	}

	public void save() {
		Path file = path();
		try {
			Files.createDirectories(file.getParent());
			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			SoulPerk.LOGGER.error("Failed to write {}", file, e);
		}
	}
}
