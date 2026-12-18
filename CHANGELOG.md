# Changelog

## 1.0.0+mc26.4 - Minecraft 26.4, 26.4.1, Fabric

- Port to Minecraft 26.4: one jar for 26.4 and 26.4.1.
- Minecraft 26.4 only accepts its own or Fabric API's permission checks on commands, so the command
  checks are wrapped in a Fabric API permission predicate. They still ask the bundled
  fabric-permissions-api 0.7.2 for `soulperk.use` and `soulperk.admin` with the same defaults.

## 1.0.0+mc26.3 - Minecraft 26.3, Fabric

- Port to Minecraft 26.3.
- Minecraft 26.3 fixed the vanilla glitch (MC-311022): vanilla now removes its Soul Speed modifiers
  when the boots break. The perk is earned through the boots-break trigger; glitch detection stays in
  place but has nothing to find in normal play.

## 1.0.0+mc26.2 - Minecraft 26.2, Fabric

- Build for Minecraft 26.2. No source change from the 26.1 build.

## 1.0.0+mc26.1 - Minecraft 26.1, 26.1.1, 26.1.2, Fabric

- Port of 1.0.0 to Minecraft 26.1: one jar for 26.1, 26.1.1 and 26.1.2, needs Java 25. No change in
  behaviour.
- Bundles fabric-permissions-api 0.7.2.

## 1.0.0 (2026-09-22) - Minecraft 1.21.11, Fabric

- Initial release.
- Glitch detection: an orphaned vanilla Soul Speed boost (the boots-swap glitch) is converted into a
  persistent, level-aware perk and vanilla's stuck state is cleaned up.
- Boots-break trigger: Soul Speed boots breaking on your feet while the boost is active grant the
  perk at their exact level.
- The perk survives relog, Nether/End portals and leaving the End; it is lost only on death or by
  command. No stacking with real Soul Speed boots by default.
- Commands: `/soulperk`, `/soulperk messages on|off`, `/soulperk remove`,
  `/soulperk admin give|remove|check|reload`.
- Permission nodes `soulperk.use` (everyone) and `soulperk.admin` (op level 2) through
  fabric-permissions-api (bundled), so LuckPerms works out of the box.
- JSON config (`config/soulperk.json`) with live reload.
