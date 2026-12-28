# CT Sonnet

**English** | [日本語](README_ja.md)

Rule-based AI drivers for [Kuruma Mod](https://www.curseforge.com/minecraft/mc-mods/kuruma).

| Minecraft | Loader | Required Kuruma Mod |
|---|---|---|
| 1.20.1 | Forge | 2.2.0 or newer |
| 1.21.1 | NeoForge, Fabric | 2.3.0 or newer |
| 26.3 | NeoForge, Fabric | 2.3.0 or newer |

The Fabric versions also need Fabric API. All versions have the same features (AI, screens and commands).

- **Builds the racing line by itself** from the course lines (start line and checkpoints) and the road blocks. It is an out-in-out line with minimum curvature.
- The AI drive with **Kuruma's own physics**. Every tick they only send throttle, brake and steering input, just like a player.
- Before driving, the AI **measures its car**: acceleration, braking and cornering grip. Cars from car packs, tuned cars and manual cars all work.
- Every driver has a **personality** (pace, braking depth, line, variation from lap to lap). Drivers also **adapt**: if they nearly run off somewhere, they take that section more carefully from the next lap.
- They **overtake** slower cars on the side that has room, and follow when there is none.

## Usage

### Setup screen (the usual way)

Press K, go to the race tab and click **AI drivers** at the bottom (**AI cars** on small screens).

- The left side lists the cars. You can **filter by class** (cars that fit this race's rules, cars about as fast as yours, classes made in Kuruma, performance ranks S to D) and search by name. Click a car to add it to the line-up on the right. You can have up to 31 AI, and the same car can be added more than once.
- The right side is the line-up (top = front of the grid). Click a row to **choose its colour**, or "x" to remove it.
- **Auto pick** fills the line-up with the number of cars you set, with colours, from the class selected on the left. It never picks cars that break the race rules.
- **Enter (number) AI** enters them in the open race and replaces any AI entered before. With **Enter when I open a race** turned on, they enter as soon as you open a race.
- The line-up is saved on your computer in `config/ctsonnet_lineup.json`, so you get the same drivers next time.
- **AI cars are removed automatically 30 seconds after the race ends** (counted from the results), or after the host cancels it. Cars placed with `/ctsonnet spawn` stay.
- The race host and operators can use this screen. Set `hostCanAddAi` to false to allow operators only.

The **performance rank** is a guide to how fast a car is. It is calculated from power-to-weight ratio, drivetrain, grip, downforce and drag, and matched to the lap times the AI set at Tsukuba Circuit.

### Auto checkpoints screen

Press K, go to the race tab and click **Auto checkpoints** at the bottom left (operators only, hidden while a race is open). All you need is a **start line**.

- The left side is a map of the course from above. Grey is road, green is the start line and driving direction, red is the selected route, and yellow marks the checkpoints that will be placed. Thin white lines are the other routes.
- The right side lists the routes it found, best first (up to 8). Click one to show it on the map.
- If the route you want is missing, or you want to pass through a certain road, **click that road on the map** to place a blue mark. It searches again for routes that pass every mark. Click a mark again to remove it.
- Use the slider to change the number of checkpoints. If there are too few to tell the route from other roads, more are added automatically.
- **Use this route** replaces the checkpoints of the course. This clears the lap records of that course.
- Scroll to zoom and right-drag to move. After changing the blocks of the course, click **Read road again**.

### Commands

All commands need operator permission (level 2). `<course>` is the name of a course made with Kuruma's `/kuruma-admin course`.

| Command | What it does |
|---|---|
| `/ctsonnet line show <course> [seconds]` | Shows the racing line with particles (red = AI line, white = road edges, green = start) |
| `/ctsonnet line build <course>` | Rebuilds the racing line (use it after changing the road) |
| `/ctsonnet checkpoints` | **Opens the auto checkpoints screen** (same as the button on the K screen) |
| `/ctsonnet checkpoints auto <course> [route number]` | Places checkpoints without the screen (best route if the number is left out). Replaces the existing checkpoints and clears the lap records of the course |
| `/ctsonnet checkpoints clear <course>` | Deletes all checkpoints of the course |
| `/ctsonnet race add [count] [strength 0-1] [hotbar\|random]` | **Enters AI in the open Kuruma race.** They line up behind the start line, start on Kuruma's lights, and appear in Kuruma's standings, laps and results |
| `/ctsonnet race remove` | Withdraws the AI from the Kuruma race and removes their cars |
| `/ctsonnet spawn <course> [count] [strength 0-1] [hotbar\|random]` | Places AI on the grid without a race (start them with `/ctsonnet go`) |
| `/ctsonnet go [course]` | Starts them |
| `/ctsonnet hold [course]` | Stops them and makes them wait |
| `/ctsonnet remove [course]` | Removes the AI cars |
| `/ctsonnet list` | Lists the AI (state, laps, speed) |

**How the cars are chosen** (last argument)

- `hotbar` (default): uses the car items in your hotbar (slots 1 to 9), from left to right, and starts over if there are more AI than cars. Cars you picked up keep their tuning. If there is no car in your hotbar, the default car is used.
- `random`: picks from all loaded cars, including car packs.

### First race

1. Make a course and its start line with Kuruma's commands: run `/kuruma-admin point` at each edge of the road, then face the driving direction and run `/kuruma-admin course create <name>`.
2. Click **Auto checkpoints** on the K screen, choose a route and place the checkpoints. If you placed them yourself, use `/ctsonnet line show <course>` to check that the red line follows the course.
3. Open a race on that course from the K screen (a normal Kuruma race).
4. On the same screen click **AI drivers**, choose cars (or use **Auto pick**) and enter them.
5. Join the race yourself, line up behind the AI, and start from the K screen.

### How the racing line is made

- **Blocks of the same kind as those under the course lines** count as road. If the lines are on black concrete with red and white kerbs, those three blocks are road, while grass and gravel are not.
- The lines don't have to cover the full width of the road, and they can be off centre.
- The ends of a line may touch grass or barriers. The blocks near the middle decide what is road. Grass, dirt and sand at the ends, walls higher than the road, and blocks that spread far outside the course are not counted.
- **White lines and letters painted on the road count as road even if they are other blocks** (start lines, lines across the road, arrows, dashes and so on). Long lines along both sides are treated as the edges of the road.
- **If grid boxes are painted (4 or more), the AI line up inside them.** Only marks in columns with even spacing count as grid boxes, so arrows and other lines nearby are ignored. If there are not enough boxes, the rest line up behind the last one.
- The auto checkpoints check every junction and find all routes that make a full lap. **Routes that turn back at a junction are not offered** (for example, entering the pit lane the wrong way).
- If the line takes a wrong road, such as the pit lane, add a checkpoint there.
- **[Roads](https://www.curseforge.com/minecraft/mc-mods/roads) works too.** The AI read its layered blocks at their real height, so they can drive its slopes and banked curves. Its painted lines have no collision, so the AI drive over them and do not see them: the whole asphalt counts as road, and grid boxes painted with Roads are not used for the starting grid.
- If the road blocks continue outside the course (such as a car park), that area counts as road too.

### Good to know

- The chunks of the course stay loaded while AI are there, so they keep driving when players are far away.
- In tight corners such as hairpins, the AI keep away from the inside wall and kerb, and the apex varies by car and lap. They don't dive to the inside or block, so they don't jam up there.
- An AI stuck against a wall or a car backs up after about a second and goes around it. They pass stopped cars on the wider side, even in corners.
- A step of one block counts as a wall because cars can't climb it (for example, banking built like stairs). Steps count as road only if there is no other way to complete a lap.
- An AI that is stopped, far off the course or upside down is put back on the course after 6 seconds (configurable).
- An AI that misses a checkpoint in a race is put back just before it, so it doesn't lose a whole lap.
- If the race rules ban TCS or ABS, it is turned off on the AI cars. AI cars that break the rules are removed at the start.
- While a player is in the driver's seat of an AI car, the AI doesn't drive it.
- The AI race as normal entrants in Kuruma. Their lap times are not saved to Kuruma's course rankings.
- To enter Kuruma races, this mod uses Mixins on Kuruma (player list, lookup by UUID, lap records, and buttons on the race host screen). If a Kuruma update breaks something, look there first.
- AI cars are removed when the server stops.

### Settings

Forge 1.20.1 uses `serverconfig/ctsonnet-server.toml` in the world folder. NeoForge and Fabric use `config/ctsonnet.toml`, shared by all worlds (restart the game after editing it).

In multiplayer on NeoForge and Fabric, `nameDistance` is read from each player's own file. Everything else comes from the server.

| Setting | Default | Description |
|---|---|---|
| `scanRadius` | 320 | How far from the course lines to look for road, in blocks |
| `maxRoadBlocks` | 800000 | Maximum number of road blocks to read |
| `respawnSeconds` | 6.0 | Seconds before a stuck AI is put back on the course |
| `wetGrip` | 0.75 | Grip multiplier the AI expects on a wet road at low speed. With Kuruma 2.4.0 or newer it drops further at high speed, like the real grip does |
| `showNames` | true | Show names above AI cars |
| `nameDistance` | 25 | Show names only within this many blocks (1 to 64) |
| `headlights` | AUTO | AUTO = on when it gets dark, ON = always on, OFF = always off |
| `catchUp` | 1.0 | How strongly the pack is kept together, from 0 to 1. Drivers who fall behind push a little harder and a runaway leader eases off (about 3% at most) |
| `hostCanAddAi` | true | Let race hosts who are not operators add AI from the setup screen |
| `removeAfterRaceSeconds` | 30 | Seconds after a race ends before the AI cars are removed. 0 = never |

## Building

You need Java 17 to run Gradle, and an internet connection. For the Forge 1.20.1 version, first put the Kuruma Mod jar for Forge 1.20.1 in the `libs` folder as `kurumamod-forge-1.20.1-2.2.0.jar`. To use another version, change `kuruma_version` in `gradle.properties`.

**Everything at once (Windows):** run `build-all.bat`. The five jars appear in `build/libs`.

| File | For |
|---|---|
| `ctsonnet-forge-1.20.1-0.1.1.jar` | Forge 1.20.1 |
| `ctsonnet-neoforge-1.21.1-0.1.1.jar` | NeoForge 1.21.1 |
| `ctsonnet-fabric-1.21.1-0.1.1.jar` | Fabric 1.21.1 |
| `ctsonnet-neoforge-26.3-0.1.1.jar` | NeoForge 26.3 |
| `ctsonnet-fabric-26.3-0.1.1.jar` | Fabric 26.3 |

**Forge 1.20.1 only:** run `gradlew build` in this folder.

**NeoForge and Fabric only:** run `gradlew build` in the `versions` folder. Kuruma Mod is downloaded from Modrinth (its version is `kuruma_version` in `versions/gradle.properties`). Java 21 and 25 are downloaded if you don't have them.

To start the game for development, run for example `gradlew :neoforge-26.3:runClient` in the `versions` folder (`neoforge-1.21.1`, `fabric-1.21.1`, `neoforge-26.3` or `fabric-26.3`).

## Project layout

**`src/main` is shared by all five versions**, so a change there applies to every version.

- `src/forge/`: code for Forge 1.20.1 only (entry point, config, packets)
- `versions/common/`: code shared by the four NeoForge and Fabric versions
- `versions/1.21.1/`, `versions/26.3/`: code for one Minecraft version. `platform/Mc.java` in each `common` folder holds everything that differs between Minecraft versions (`src/forge` has its own copy)
- `src/main/java/com/velleagle/ctsonnet/ai/`: the AI itself, independent of Minecraft
  - `TrackBuilder`: finds the centre line and width of the course from the road
  - `RouteFinder`: finds every route that makes a full lap
  - `CourseSurvey`: turns a route into a drivable course and decides where checkpoints go
  - `RacingLine`: calculates the racing line
  - `CarCapability`: measures a car with Kuruma's physics
  - `SpeedProfile`: sets the target speed at each point (braking points)
  - `AiDriver`: the driving (steering, throttle, brakes, overtaking, adapting)
  - `Personality`: the character of each driver
- `src/main/java/com/velleagle/ctsonnet/race/`: runs the AI inside Minecraft
- `src/main/java/com/velleagle/ctsonnet/world/`: reads blocks and courses from the world
- `src/main/java/com/velleagle/ctsonnet/command/`: the `/ctsonnet` commands
- `devtools/sim/`: tests that run the AI without Minecraft (not included in the mod)

## License

GPL-3.0-only, the same as Kuruma Mod.
