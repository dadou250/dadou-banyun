# DaDou Hunting Helper (大豆的狩猎助手)

Find bases while you fly. Then let two accounts carry the shulker boxes home, trip after trip.

- A Meteor Client addon for **Minecraft 26.3 (Fabric)**. Walking is done by rfresh2's Baritone
- Built around the rules of **2b2t.org (server 1.21.4)**
- The in-game panel is in Chinese. Press **F7** to open it
- Free and open source, GPL-3.0

[中文](README.md) ｜ [Download the jar](下载) ｜ [Illustrated manual (PDF, in Chinese)](下载/说明书-2.2.0.pdf)

![Overview](docs/overview.png)

## Two tools in one jar

| | Hunting (狩猎) | Hauling (物资搬运) |
|---|---|---|
| Accounts | One | Two, working together |
| What it does | You fly as usual and it looks at what you pass. Places that look like bases go into a notebook, the important ones go to your phone | Moves shulker boxes from one base to another, up to 62 boxes a trip |
| Comes with | Flight rescue, staged flight, recording mode | Progress and finish time, valuables first, sorting by kind, loot list, phone remote |

Both live in the same jar and the same panel. You turn each one on separately.

Versions 1.0.x were only the hauling half, under the name 大豆的物资搬运助手 (DaDou Hauler).

## New in 2.2.0

| Feature | In one line | Default |
|---|---|---|
| Staged flight | Give it several points. When the navigator reaches one, it flies on to the next. You can add points on Xaero's world map with Alt + right-click | Starts when you press 开始飞 |
| Progress and finish time | How many boxes are left and when it expects to finish | Always there |
| Loot list | What is inside every box it brought home, written as a txt file and a csv file | Always there |
| Progress reports | While you are away from the PC, it reports to your phone now and then | On when phone notifications are on |
| "Going to bed" button (我去睡了) | Goes through a checklist before you leave, and sets "both accounts quit when finished" for you | One click |
| Recording mode | Covers the coordinates this addon shows, for videos and streams | Off |
| Valuables first | Opens every chosen chest once to look, then starts with the most valuable one | Off |
| Sort by kind | Totems go into the totem chest | Off |
| Phone remote | See progress, pause, resume and quit from your phone | Off |

With the last three off, hauling behaves the same as in 2.1.4.

## Hunting

![Radar](docs/radar.png)

Turn on 大豆的狩猎助手 in the "DaDou 大豆" category of Meteor's menu, then fly or stay AFK as usual. When it finds something it shows a small card and writes it into the notebook: the coordinates, a screenshot it takes by itself, and its reasons.

It knows six kinds of clues. All of them go into the same notebook, and clues close to each other count as one place:

| Clue | How it tells |
|---|---|
| Base score | Chests, shulker boxes, beacons, beds and machines each score points. 10 or more is suspicious, 35 or more is a base, 100 or more is a big base. Villages, shipwrecks and other natural structures are subtracted first |
| Removed nether portals | Even when not one block is left: the air a removed portal leaves behind is different from the air in natural tunnels |
| Sideways blocks | Logs, basalt and deepslate that only generate upright but lie on their side, and leaves placed by hand |
| Animals out of place | Cows and sheep in the Nether, animals with name tags or owners, animals carrying chests, animals kept in pens |
| Signs | It can read them through walls. It records the text and roughly which year the sign was placed |
| Portal maths | When it sees a lit portal, it works out at once where the other side is |

- It only looks at what the server sends you anyway. It sends no extra packets and never moves by itself
- Within 5000 blocks of spawn, and along the highways and ring roads, it records nothing
- 2b2t went through several major versions, and old areas keep their old terrain. The addon looks at when a piece of land was generated; newer things inside old terrain count as placed by players

### Flight rescue

For Singularity's navigator. When a Nether flight gets stuck, the addon restarts the navigator. If it is still stuck, Baritone walks to a spot with room around it and nothing overhead, and it takes off again. It tries up to 6 spots. If none works it alerts your phone and starts over after 3 minutes.

### Staged flight (2.2.0)

![Staged flight](docs/route.png)

Give it several points. When the navigator reaches one, it flies on to the next. Flight rescue and reconnecting keep working on the way.

- Add points by typing x and z in the panel, by holding **Alt and right-clicking** on Xaero's world map (Alt + Shift + right-click removes the last one), or by adding every unvisited place from the notebook at once
- It does not land at the points in between. Raise 每个点停几秒 if you want it to land and look around at each one
- When the route is done it can stop, close the game, fly back to the start, or fly another round. A point it cannot reach within 20 minutes is skipped
- Chat commands work too: `.狩猎 路线 加 1200 -3400`, `.狩猎 路线 开始`, `下一段`, `停`, `清空`

![Map](docs/map.png)

## Hauling

One account stays next to a pearl stasis chamber at your base (**pearl account**, 触发珍珠账号). The other one runs back and forth (**hauler**, 搬运物资账号).

One trip:

1. The hauler fills its inventory (35 boxes) and an ender chest (27 boxes)
2. The pearl account closes the trapdoor, and the pearl brings the hauler home
3. The hauler throws a new pearl first, then unloads while both accounts watch that pearl
4. It checks with the server that it carries nothing
5. It uses `/kill` and wakes up in the bed at the other base

### Safety rules

- It only touches the one stasis chamber you confirmed. If the sign, the trapdoor or the owner of the pearl does not match, it does not pull
- It works out where a pearl will land before throwing it, then both accounts watch it. If anything looks wrong, both accounts stop
- It never kills itself with boxes in the inventory
- Coordinates are never sent in whispers or phone messages

### Progress, survey, sorting, loot list (2.2.0)

- **Progress and finish time**: the 总览 (Overview) page shows how many boxes are left and when it expects to finish. If your base may run out of space, it says early how many double chests are missing
- **Valuables first** (off by default): before it starts it opens every chosen chest once, only to look. Then it starts with the most valuable chest, and inside a chest it takes the most valuable boxes first
- **Sort by kind** (off by default): on the pearl account, pick a kind and then pick chests. Those chests only take that kind. Always leave a few chests that take anything
- **Loot list**: it remembers what is inside every box it brought home, and writes a txt file and a csv file when it is done

![Sort by kind](docs/sort.png)

### When something goes wrong

| What happens | What it does |
|---|---|
| A stranger shows up, or it gets hit | Goes home at once, stores the cargo and a new pearl, then both accounts close the game and do not reconnect. You can change this on the 应急 (Emergency) page |
| Low health, creeper, lava, walled in | Goes home at once, unloads, returns |
| Too hurt to survive the pearl (5 damage) | Does not pull. Dying next to the bed keeps the pearl, dying on the way wastes it |
| It dies | Respawns and picks up the boxes it dropped |
| An endermite appears | Stops, kills it, then carries on |
| The bed is gone, blocked, or has lava next to it | Does not kill itself. Uses another bed nearby, or waits for you to place one |
| The respawn anchor runs low | Charges it with glowstone from a shulker box next to it |
| Disconnected, kicked, server restart | Reconnects, waits in the queue, and carries on once both accounts are back |
| The game crashes | Restart, press 继续 (Resume), and it carries on |
| Pearls or chest space run low | Says so early |

## Phone

Off by default. It can send a message to your phone through [ntfy](https://ntfy.sh), Bark, ServerChan or a Discord webhook. Messages never contain coordinates or the server name.

**Phone remote (2.2.0, off by default, ntfy only)**: notifications get buttons.

| Button | What it does |
|---|---|
| 进度 Progress | Replies with how much is done, how much is left, the expected finish time and your health |
| 暂停 Pause | Both accounts stop |
| 继续 Resume | Only resumes a pause you asked for. If it stopped because of a problem, you have to look at the PC first |
| 退出 Quit | Asks again, and only counts if you press a second time within two minutes. 回家再退 finishes the current trip, stores the pearl, then closes both games |
| 下一段 Next | In staged flight, skips to the next point |

The phone cannot press Start and cannot change any setting. A command is only valid for two minutes.

![Phone remote](docs/phone.png)

## Recording mode (2.2.0)

Turn it on in the 录制 page before you record or stream. Coordinates in the panel, in the on-screen bars and labels, and in what the addon says in chat are replaced by black blocks. The marks the addon put on Xaero's map are hidden for the time being.

What it cannot cover, and you have to turn off yourself: the F3 screen, Xaero's minimap and world map, coordinates shown by other clients, what other players say in chat, and the terrain itself.

![Recording mode](docs/record.png)

## Install

Put these into `mods`:

1. Meteor Client for 26.3
2. rfresh2's Baritone for Fabric 26.3: <https://maven.2b2t.vc/releases/com/github/rfresh2/baritone-fabric/26.3-SNAPSHOT/>
3. [`下载/dadou-banyun-2.2.0.jar`](下载)

Optional: Singularity (flight rescue and staged flight use its navigator), and Xaero's Minimap and World Map (to show notebook places on the map and to add route points there).

Both accounts must run the same version of the jar, otherwise they do not link.

## First hauling run

At the base you take from: sleep in a bed there with the hauler (use a respawn anchor in the Nether). An ender chest there is a good idea.

At your base: double chests with free space, an ender chest, a bubble-column stasis chamber (at least 6 blocks of water), and a shulker box with ender pearls **placed on the ground** next to it.

1. Join with both accounts and press F7. On the 准备 (Setup) page choose 触发珍珠账号 on one and 搬运物资账号 on the other. They find each other within a few seconds
2. Pearl account: press 选珍珠点, right-click the sign of the chamber, check the pearl's coordinates and owner in the window, then confirm
3. Pearl account (optional): press 一个个选 and right-click the chests that should receive the boxes
4. Hauler: stand at the other base, press 一个个选 and right-click the double chests to empty
5. Open 总览 (Overview) and press 开始 (Start). **Pick only one chest the first time, and watch it**

![Setup](docs/setup.png)

Keys: F7 panel, F8 pause / resume, F9 stop. Both accounts always stop together.

## Get and build the source

```
git clone https://github.com/dadou250/dadou-banyun.git
cd dadou-banyun
./gradlew build
```

You need JDK 25. The jar ends up in `build/libs`. On Windows you can double-click `build.bat` instead: it downloads a portable JDK if you have none. Keep the folder path free of Chinese characters.

You can also fork this repository, allow Actions, run the workflow 编译插件, and download the jar from the Artifacts of that run.

`offline-test` holds tests that run without the game, against a fake server that drops packets, lags, disconnects, breaks beds and sends attackers:

```
offline-test/run.sh FlowTest 20
offline-test/run.sh DangerTest 40
offline-test/run.sh hunt.HuntTest 300
offline-test/run.sh hunt.RescueTest
offline-test/run.sh hunt.RouteTest 6000
```

## Good to know

- Hunting has flown a whole night on 2b2t: 7 hours, about 500,000 blocks, stuck 5 times and rescued each time. Hauling (2.1.3) has run a whole night on 2b2t, at about 64 seconds a trip
- **The nine new features of 2.2.0 were only tested in a separate 26.3 world** (the real game, two clients, 200 ms of lag). They have not run on 2b2t yet. After updating, pick one chest for the first run and watch it
- Flight rescue and staged flight need Singularity, which is not open source. None of its code is here; the addon only calls its public methods in the game. The same goes for Xaero's maps
- If the other base is in the Nether, the pearl has to bring the hauler back across dimensions. That works in the test world and is untested on 2b2t, so try it once with an empty inventory
- The hauler dies on every trip. Do not leave good armor on it
- 2b2t has no rules. Most other servers do not allow automation like this, so check before you use it there

## License

[GPL-3.0](LICENSE).

The hunting code is written from scratch. Before writing it I studied the ideas of these open-source addons, with thanks: HunterBuddy, Trace Scout, Tim, Stardust.

The panel uses Noto Sans SC and Fusion Pixel, both under SIL OFL 1.1.

It uses the interfaces of [Meteor Client](https://github.com/MeteorDevelopment/meteor-client) (GPL-3.0) and [Baritone](https://github.com/rfresh2/baritone) (LGPL-3.0). None of their code is included here.

This is a player-made addon. It is not connected with Mojang, Microsoft, 2b2t.org or Meteor.
