# SoulPerk

Server-side Fabric mod for Minecraft 1.21.1, 1.21.11 and 26.1 to 26.4 that turns the "orphaned
Soul Speed" glitch into a proper **perk**: once earned it persists across relog and dimension
changes and is lost **only on death** (or via command). Vanilla clients can join; nothing is
required client-side.

## Versions

One jar per Minecraft version, each built from its own branch. This page describes the 1.21.11
build; the README on each branch describes that build.

| Minecraft | Jar | Java | Fabric Loader | Branch |
|---|---|---|---|---|
| 1.21.1 | `+mc1.21.1.jar` | 21 | 0.18.4+ | [`mc/1.21.1`](https://github.com/RpYTMc/SoulPerk/tree/mc/1.21.1) |
| 1.21.11 | `+mc1.21.11.jar` | 21 | 0.18.4+ | [`main`](https://github.com/RpYTMc/SoulPerk/tree/main) |
| 26.1, 26.1.1, 26.1.2 | `+mc26.1.jar` | 25 | 0.18.4+ | [`mc/26.1`](https://github.com/RpYTMc/SoulPerk/tree/mc/26.1) |
| 26.2 | `+mc26.2.jar` | 25 | 0.18.4+ | [`mc/26.2`](https://github.com/RpYTMc/SoulPerk/tree/mc/26.2) |
| 26.3 | `+mc26.3.jar` | 25 | 0.19.3+ | [`mc/26.3`](https://github.com/RpYTMc/SoulPerk/tree/mc/26.3) |
| 26.4, 26.4.1 | `+mc26.4.jar` | 25 | 0.20.0+ | [`mc/26.4`](https://github.com/RpYTMc/SoulPerk/tree/mc/26.4) |

Downloads: [Modrinth](https://modrinth.com/mod/soulperk) or
[GitHub releases](https://github.com/RpYTMc/SoulPerk/releases). Mojang fixed the glitch in 26.3
(MC-311022), so on 26.3 and 26.4 the perk is earned when Soul Speed boots break on a soul block.

## What the perk is

Vanilla Soul Speed applies two temporary attribute modifiers while you stand on soul sand/soil:

- `movement_speed` +0.0405 / +0.0510 / +0.0615 (levels I/II/III)
- `movement_efficiency` +1.0 (no soul-sand slowdown)

A vanilla bug (swap two pairs of Soul Speed boots on soul sand until the low-durability pair
breaks) leaves those modifiers stuck on the player: permanent speed on any surface, until relog,
End exit or death. SoulPerk detects that state, replaces vanilla's stuck modifiers with its own
(`soulperk:perk` on both attributes) and stores the level as a persistent player attachment.

## How you earn it (both on by default)

1. **Glitch detection** (`detectGlitch`): every tick the server looks for vanilla's
   `minecraft:enchantment.soul_speed/feet` modifier on a player who is *not* wearing Soul Speed
   boots. Seen on two consecutive ticks, the orphan is converted into the perk (level from the
   modifier value) and vanilla's stale state is cleaned up so new boots behave normally again.
   With `detectGlitch: false` the vanilla glitch is left completely untouched for players without
   the perk (they keep vanilla's stuck modifiers until relog/death, as in vanilla); players who
   already hold the perk only get the stuck vanilla modifiers removed so the two never stack, and
   are never upgraded by the glitch.
2. **Boots break** (`grantOnBreak`): Soul Speed boots break in your feet slot while the boost is
   active (you are on a soul block, or vanilla's modifier is present). The level is the exact level
   of the boots that broke, whatever caused the break.

A lower re-earn never downgrades (`upgradeOnly`). Wearing real Soul Speed boots on soul sand
while you have the perk does not stack by default: the total equals `max(perk, vanilla)`.

## Compatibility

This build: Minecraft 1.21.11 with Fabric Loader 0.18.4+ and Fabric API; the other builds are
listed under [Versions](#versions). Server-side only; vanilla clients can join. Mojang fixed the
underlying glitch in 26.3 (MC-311022), so on the 26.3 and 26.4 builds the boots-break trigger is
how the perk is earned.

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

- `detectGlitch`: auto-detect the glitch and convert it into the perk. When off, non-holders are
  left alone (vanilla's modifiers are never touched) and perk holders are only de-stacked, never
  upgraded.
- `grantOnBreak`: grant the exact level of Soul Speed boots that break while the boost is active.
  With both switches off the perk is only obtainable via `/soulperk admin give`.
- `movementEfficiency`: also cancel soul-sand slowdown (what the glitch gives).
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

1. Fabric Loader 0.18.4+ server for 1.21.11 with Fabric API.
2. Drop `soulperk-1.0.0+mc1.21.11.jar` into `mods/` next to Fabric API.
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
JAVA_HOME=<Temurin 21> ./gradlew build --no-daemon
```

Output: `build/libs/soulperk-1.0.0+mc1.21.11.jar`. License: MIT.

Release: set `mod_version`, put its section at the top of `CHANGELOG.md`, then push a tag named `v` +
the version with `+` written as `-` (`1.0.0+mc1.21.11` becomes `v1.0.0-mc1.21.11`). The `release` workflow
uploads the jar to Modrinth and CurseForge and creates the GitHub release; it needs the secrets
`MODRINTH_TOKEN` and `CURSEFORGE_TOKEN`.

## Credits

Made by RpYT, with help from Claude (Anthropic).
