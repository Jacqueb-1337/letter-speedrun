# Letter Speedrun

Fabric mod for Minecraft `26.1`, `26.1.1`, and `26.1.2` that automates a first-letter item race in singleplayer and hosted multiplayer.

Install the built JAR and Fabric API on every participating client, as well as on the hosting side. In singleplayer, that is one local Fabric instance. The mod uses server packets for the race rules and a client-side vanilla item-activation effect for the animated stoplight, so the host and every racer need the mod installed.

## Commands

- `/letterspeedrun join` — join the next race.
- `/letterspeedrun leave` — leave the next race.
- `/letterspeedrun start` — operator starts the roulette and round.
- `/letterspeedrun cancel` — operator cancels the active round.
- `/letterspeedrun settings` — show rules.
- `/letterspeedrun settings environment nearby` — Worldly-style nearby environment gating.
- `/letterspeedrun settings environment unrestricted` — Worldly's all-environments target pool.
- `/letterspeedrun status` — show phase and participant count.

The selected letter is chosen server-side from only letters with at least one Worldly-eligible item. The roulette starts quickly, brakes gradually, ticks once per letter change, and ends with a vanilla confirmation sound. It then uses a four-frame custom stoplight in Minecraft's vanilla item-activation animation: empty, red, yellow, yellow, then green. Before green, players are server-corrected to their starting spot while retaining camera look. The winner is the first participant whose count of a matching item increases beyond their pre-round inventory baseline.

## Build

Minecraft 26.1 requires Java 25. Run `gradle build` using Java 25; the JAR is written to `build/libs/`.
