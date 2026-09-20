# SoulPerk

Server-side Fabric mod for Minecraft 1.21.11 that turns the "orphaned Soul Speed" glitch into a
proper **perk**: once earned it persists across relog and dimension changes and is lost **only on
death** (or via command). Vanilla clients can join; nothing is required client-side.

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
2. **Boots break** (`grantOnBreak`): Soul Speed boots break in your feet slot while the boost is
   active (you are on a soul block, or vanilla's modifier is present). The level is the exact level
   of the boots that broke, whatever caused the break.

A lower re-earn never downgrades (`upgradeOnly`). Wearing real Soul Speed boots on soul sand
while you have the perk does not stack by default: the total equals `max(perk, vanilla)`.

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
| `/soulperk admin check <player>` | level, whether the modifiers are applied or paused by vanilla boots |
| `/soulperk admin reload` | reload `config/soulperk.json` |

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

- `movementEfficiency`: also cancel soul-sand slowdown (what the glitch gives).
- `stackWithVanilla`: let the perk add on top of real Soul Speed boots.
- `speedPerLevel`: `movement_speed` bonus per perk level.
- `%s` in `gained` is the roman numeral.

Missing keys use the defaults; unknown keys are ignored. Created on first start.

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
   `paused by vanilla Soul Speed boots`.

## Build

```
JAVA_HOME=<Temurin 21> ./gradlew build --no-daemon
```

Output: `build/libs/soulperk-1.0.0+mc1.21.11.jar`. License: MIT.
