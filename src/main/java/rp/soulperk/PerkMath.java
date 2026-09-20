package rp.soulperk;

/**
 * Pure, world-free logic: level/value mapping and the desired state of the mod's own
 * attribute modifiers. Kept free of Minecraft classes so it is unit-testable.
 */
public final class PerkMath {
	public static final int MIN_LEVEL = 1;
	public static final int MAX_LEVEL = 3;
	/** Vanilla Soul Speed MOVEMENT_SPEED bonus: 0.0405 + 0.0105 * (level - 1). */
	public static final double[] VANILLA_SPEED = {0.0405, 0.0510, 0.0615};
	public static final double EPSILON = 1.0E-6;

	private PerkMath() {
	}

	public static int clampLevel(int level) {
		return Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, level));
	}

	/** Exact vanilla formula for a Soul Speed level. */
	public static double vanillaSpeedForLevel(int level) {
		return 0.0405 + 0.0105 * (clampLevel(level) - 1);
	}

	/** Nearest vanilla level for an observed (possibly orphaned) modifier value, clamped to 1..3. */
	public static int levelFromValue(double value) {
		int best = MIN_LEVEL;
		double bestDist = Double.MAX_VALUE;
		for (int i = 0; i < VANILLA_SPEED.length; i++) {
			double d = Math.abs(VANILLA_SPEED[i] - value);
			if (d < bestDist) {
				bestDist = d;
				best = i + 1;
			}
		}
		return clampLevel(best);
	}

	/** Configured speed for a level, falling back to the vanilla formula for missing/invalid entries. */
	public static double speedForLevel(int level, double[] configured) {
		int lvl = clampLevel(level);
		if (configured != null && configured.length >= lvl) {
			double v = configured[lvl - 1];
			if (!Double.isNaN(v) && !Double.isInfinite(v) && v >= 0.0) {
				return v;
			}
		}
		return vanillaSpeedForLevel(lvl);
	}

	public static String roman(int level) {
		return switch (clampLevel(level)) {
			case 1 -> "I";
			case 2 -> "II";
			default -> "III";
		};
	}

	/** Desired state of the mod-owned modifiers on MOVEMENT_SPEED / MOVEMENT_EFFICIENCY. */
	public record Desired(boolean speedPresent, double speedValue, boolean efficiencyPresent) {
	}

	/**
	 * @param perkSpeed         configured bonus for the perk level
	 * @param vanillaPresent    vanilla's Soul Speed MOVEMENT_SPEED modifier is currently on the attribute: worn boots on
	 *                          soul blocks, a not-yet-cleaned modifier right after an unequip/break, or an orphan awaiting
	 *                          cleanup. In all cases the total must still equal max(perk, vanilla) unless stacking is on.
	 * @param vanillaSpeed      value of that modifier (ignored when !vanillaPresent)
	 * @param stackWithVanilla  config: let perk and vanilla add up
	 * @param efficiencyEnabled config: include the MOVEMENT_EFFICIENCY 1.0 modifier
	 */
	public static Desired desired(double perkSpeed, boolean vanillaPresent, double vanillaSpeed, boolean stackWithVanilla, boolean efficiencyEnabled) {
		if (!vanillaPresent || stackWithVanilla) {
			return new Desired(perkSpeed > EPSILON, perkSpeed, efficiencyEnabled);
		}
		// total must equal max(perk, vanilla): only add the part vanilla does not already give
		double extra = perkSpeed - vanillaSpeed;
		return new Desired(extra > EPSILON, Math.max(0.0, extra), false);
	}

	public static boolean sameValue(double a, double b) {
		return Math.abs(a - b) <= EPSILON;
	}
}
