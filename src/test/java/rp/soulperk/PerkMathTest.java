package rp.soulperk;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerkMathTest {
	private static final double EPS = 1.0E-9;

	@Test
	void vanillaFormulaMatchesKnownValues() {
		assertEquals(0.0405, PerkMath.vanillaSpeedForLevel(1), EPS);
		assertEquals(0.0510, PerkMath.vanillaSpeedForLevel(2), EPS);
		assertEquals(0.0615, PerkMath.vanillaSpeedForLevel(3), EPS);
	}

	@Test
	void levelFromValuePicksNearestAndClamps() {
		assertEquals(1, PerkMath.levelFromValue(0.0405));
		assertEquals(2, PerkMath.levelFromValue(0.0510));
		assertEquals(3, PerkMath.levelFromValue(0.0615));
		assertEquals(1, PerkMath.levelFromValue(0.0));
		assertEquals(3, PerkMath.levelFromValue(10.0));
		assertEquals(2, PerkMath.levelFromValue(0.049));
	}

	@Test
	void clampLevel() {
		assertEquals(1, PerkMath.clampLevel(-5));
		assertEquals(1, PerkMath.clampLevel(0));
		assertEquals(2, PerkMath.clampLevel(2));
		assertEquals(3, PerkMath.clampLevel(99));
	}

	@Test
	void speedForLevelUsesConfigWithFallback() {
		double[] cfg = {0.1, 0.2, 0.3};
		assertEquals(0.2, PerkMath.speedForLevel(2, cfg), EPS);
		assertEquals(0.0615, PerkMath.speedForLevel(3, new double[] {0.1}), EPS);
		assertEquals(0.0405, PerkMath.speedForLevel(1, null), EPS);
		assertEquals(0.0510, PerkMath.speedForLevel(2, new double[] {0.1, Double.NaN, 0.3}), EPS);
		assertEquals(0.0510, PerkMath.speedForLevel(2, new double[] {0.1, -1.0, 0.3}), EPS);
	}

	@Test
	void roman() {
		assertEquals("I", PerkMath.roman(1));
		assertEquals("II", PerkMath.roman(2));
		assertEquals("III", PerkMath.roman(3));
		assertEquals("III", PerkMath.roman(7));
	}

	@Test
	void desiredWhenVanillaInactive() {
		PerkMath.Desired d = PerkMath.desired(0.0615, false, 0.0, false, true);
		assertTrue(d.speedPresent());
		assertEquals(0.0615, d.speedValue(), EPS);
		assertTrue(d.efficiencyPresent());

		PerkMath.Desired noEff = PerkMath.desired(0.0615, false, 0.0, false, false);
		assertFalse(noEff.efficiencyPresent());
	}

	@Test
	void desiredWhenVanillaActiveWithoutStacking() {
		// perk III, vanilla I -> only the difference is added, efficiency comes from vanilla
		PerkMath.Desired d = PerkMath.desired(0.0615, true, 0.0405, false, true);
		assertTrue(d.speedPresent());
		assertEquals(0.0210, d.speedValue(), EPS);
		assertFalse(d.efficiencyPresent());

		// perk I, vanilla III -> nothing from us
		PerkMath.Desired none = PerkMath.desired(0.0405, true, 0.0615, false, true);
		assertFalse(none.speedPresent());
		assertFalse(none.efficiencyPresent());

		// equal levels -> nothing from us
		PerkMath.Desired equal = PerkMath.desired(0.0510, true, 0.0510, false, true);
		assertFalse(equal.speedPresent());
	}

	@Test
	void desiredWhenVanillaActiveWithStacking() {
		PerkMath.Desired d = PerkMath.desired(0.0405, true, 0.0615, true, true);
		assertTrue(d.speedPresent());
		assertEquals(0.0405, d.speedValue(), EPS);
		assertTrue(d.efficiencyPresent());
	}

	@Test
	void pendingCleanupOrOrphanedVanillaModifierIsStillSubtracted() {
		// vanilla's /feet modifier lingers for a tick after an unequip/break and during orphan confirmation;
		// the perk must never be added on top of it (total == max(perk, vanilla)), whatever the worn boots say
		PerkMath.Desired d = PerkMath.desired(0.0615, true, 0.0615, false, true);
		assertFalse(d.speedPresent());
		assertFalse(d.efficiencyPresent());
		PerkMath.Desired upgrade = PerkMath.desired(0.0615, true, 0.0405, false, true);
		assertTrue(upgrade.speedPresent());
		assertEquals(0.0210, upgrade.speedValue(), EPS);
		assertFalse(upgrade.efficiencyPresent());
	}

	@Test
	void zeroPerkSpeedMeansNoSpeedModifier() {
		PerkMath.Desired d = PerkMath.desired(0.0, false, 0.0, false, true);
		assertFalse(d.speedPresent());
		assertTrue(d.efficiencyPresent());
	}
}
