# SoulPerk

Server-side Fabric mod for Minecraft 26.4 (26.4, 26.4.1): when your Soul Speed boots break on a
soul block, the speed boost stays as a **perk** that survives relog and dimension changes and is
lost **only on death** (or via command). Vanilla clients can join; nothing is required client-side.

## What the perk is

Vanilla Soul Speed applies two temporary attribute modifiers while you stand on soul sand/soil:

- `movement_speed` +0.0405 / +0.0510 / +0.0615 (levels I/II/III)
- `movement_efficiency` +1.0 (no soul-sand slowdown)

Up to Minecraft 26.2 a vanilla bug (swap two pairs of Soul Speed boots on soul sand until the
low-durability pair breaks) left those modifiers stuck on the player: permanent speed on any
surface, until relog, End exit or death. Mojang fixed that in 26.3 (MC-311022). On this version
SoulPerk gives the same boost when Soul Speed boots break while it is active: its own modifiers
(`soulperk:perk` on both attributes), with the level stored as a persistent player attachment.

## How you earn it (both on by default)

1. **Boots break** (`grantOnBreak`): Soul Speed boots break in your feet slot while the boost is
   active (you are on a soul block, or vanilla's modifier is present). The level is the exact level
   of the boots that broke, whatever caused the break. This is how the perk is earned on this
   version.
2. **Glitch detection** (`detectGlitch`): kept from the versions that still had the vanilla glitch.
   Since 26.3 vanilla removes its modifiers itself when the boots break, so in normal play there is
   nothing left for this check to find. Every tick the server looks for vanilla's
   `minecraft:enchantment.soul_speed/feet` modifier on a player who is *not* wearing Soul Speed
   boots. Seen on two consecutive ticks, the orphan is converted into the perk (level from the
   modifier value) and vanilla's stale state is cleaned up so new boots behave normally again.
   With `detectGlitch: false` such stuck modifiers are left completely untouched for players
   without the perk; players who already hold the perk only get them removed so the two never
   stack, and are never upgraded by them.

A lower re-earn never downgrades (`upgradeOnly`). Wearing real Soul Speed boots on soul sand
while you have the perk does not stack by default: the total equals `max(perk, vanilla)`.

## Compatibility

Minecraft 26.4 or 26.4.1 (Java 25) with Fabric Loader 0.20.0+ and Fabric API. Server-side only;
vanilla clients can join. Mojang fixed the underlying glitch in 26.3 (MC-311022), so on this version
the perk is earned through the boots-break trigger.

## Losing it

Death, any cause. Everything else keeps it: relog, Nether/End portals, leaving the End,
spectator/gamemode changes, elytra, riding.

## Commands

Player (`soulperk.use`, default: everyone):

| Command | Effect |
|---|---|
| `/soulperk` | your status: `Soul Speed perk: III` or `none` |
| `/soulperk messages on\|off` | toggle the action-bar/sound feedback (survives death) |
| `/soulperk remove` | remove your own perk |

Admin (`soulperk.admin`, default: op level 2):

| Command | Effect |
|---|---|
| `/soulperk admin give <player> [1..3]` | give the perk (default III) |
| `/soulperk admin remove <player>` | remove it |
| `/soulperk admin check <player>` | level, whether the modifiers are applied, paused by vanilla boots, or stacking with them |
| `/soulperk admin reload` | reload `config/soulperk.json` (on a bad file the current settings are kept and the error is shown) |

Permissions go through fabric-permissions-api (bundled), so LuckPerms nodes work; without a
permission mod the defaults above apply.

## Config: `config/soulperk.json`

```json
{
  "detectGlitch": true,
  "grantOnBreak": true,
  "movementEfficiency": true,
  "stackWithVanilla": false,
  "upgradeOnly": true,
  "speedPerLevel": [0.0405, 0.0510, 0.0615],
  "feedback": { "actionBar": true, "sound": true },
  "messages": {
    "gained": "Soul Speed perk gained (%s)",
    "lost": "Soul Speed perk lost",
    "removed": "Soul Speed perk removed"
  }
}
```

- `detectGlitch`: auto-detect stuck vanilla Soul Speed modifiers and convert them into the perk.
  When off, non-holders are left alone (vanilla's modifiers are never touched) and perk holders are
  only de-stacked, never upgraded.
- `grantOnBreak`: grant the exact level of Soul Speed boots that break while the boost is active.
  With both switches off the perk is only obtainable via `/soulperk admin give`.
- `movementEfficiency`: also cancel soul-sand slowdown (as Soul Speed itself does).
- `stackWithVanilla`: let the perk add on top of real Soul Speed boots.
- `upgradeOnly`: a lower re-earn never downgrades.
- `speedPerLevel`: `movement_speed` bonus per perk level. Exactly 3 finite numbers >= 0 (levels
  I/II/III); a shorter list is padded with the vanilla values, extra entries are dropped, and an
  invalid entry (negative, NaN, infinite) is replaced by the vanilla value for that level. Each
  correction is logged as a warning.
- `%s` in `gained` is the roman numeral.

The file is validated and rewritten (normalised, pretty-printed) on every server start and on
`/soulperk admin reload`: missing keys are filled with defaults, unknown keys and comments are
dropped, and formatting is not preserved. If the file cannot be parsed (e.g. an empty file, a
trailing comma or a non-numeric `speedPerLevel` entry) it is left untouched: at startup the
defaults are used and the error is logged; on `/soulperk admin reload` the current settings are
kept and the error is shown to the admin. Created on first start.

## Install

1. Fabric Loader 0.20.0+ server for 26.4 or 26.4.1 with Fabric API.
2. Drop `soulperk-1.0.0+mc26.4.jar` into `mods/` next to Fabric API.
3. Restart the server. Log shows `SoulPerk initialised (...)`.

## Testing

1. `/soulperk admin give <you>` then `/soulperk` -> `Soul Speed perk: III`; you are faster on any block.
2. Relog -> still fast, `/soulperk` still III.
3. Go through a Nether portal and back -> still fast. Leave the End via the portal -> still fast.
4. `/kill` -> action bar `Soul Speed perk lost`, `/soulperk` -> `none`.
5. Real trigger: put on Soul Speed boots with 1 durability left, sprint on soul sand until they
   break -> `Soul Speed perk gained (<level>)`.
6. `/soulperk admin check <you>` while wearing Soul Speed boots on soul sand shows
   `paused by vanilla Soul Speed boots` (or `stacking with vanilla boots` when
   `stackWithVanilla` is on).

## Build

```
JAVA_HOME=<JDK 25> ./gradlew build --no-daemon
```

Output: `build/libs/soulperk-1.0.0+mc26.4.jar`. License: MIT.

Release: set `mod_version`, put its section at the top of `CHANGELOG.md`, then push a tag named `v` +
the version with `+` written as `-` (`1.0.0+mc26.4` becomes `v1.0.0-mc26.4`). The `release` workflow
uploads the jar to Modrinth and CurseForge and creates the GitHub release; it needs the secrets
`MODRINTH_TOKEN` and `CURSEFORGE_TOKEN`.

## Credits

Made by RpYT, with help from Claude (Anthropic).
