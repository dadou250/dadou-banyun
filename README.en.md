# DaDou Hauler (大豆的物资搬运助手)

A Meteor Client addon that moves shulker boxes from one base to another with two accounts, trip after trip, until the chests you picked are empty.

- **Minecraft 26.3 (Fabric) + Meteor Client**, walking is done by rfresh2's Baritone
- Built around the rules of **2b2t.org (server 1.21.4)**
- The in-game panel is in Chinese. Press **F7** to open it
- Free and open source, GPL-3.0

[中文](README.md) ｜ [Download the jar](下载)

![Overview](docs/overview.png)

## What it does

One account stays next to a pearl stasis chamber at your base (**pearl account**, 触发珍珠账号). The other one runs back and forth (**hauler**, 搬运物资账号).

One trip:

1. The hauler fills its inventory (35 boxes) and an ender chest (27 boxes)
2. The pearl account closes the trapdoor, and the pearl brings the hauler home
3. The hauler throws a new pearl first, then unloads while both accounts watch that pearl
4. It opens one more chest to make sure the server agrees that it carries nothing
5. It uses `/kill` and wakes up in the bed at the other base

In my test world a trip takes about 53 seconds, which is roughly 4,200 boxes an hour. On 2b2t the three trips run so far took about 75 seconds each.

## Safety rules

- It only touches the one stasis chamber you confirmed. If the sign, the trapdoor or the owner of the pearl does not match, it does not pull
- It works out where a pearl will land before throwing it, then both accounts watch it for 6 seconds. If anything looks wrong, both accounts stop
- It never kills itself with boxes in the inventory
- Coordinates are never sent in whispers or phone messages

## When something goes wrong

| What happens | What it does |
|---|---|
| A player hits it | Goes home at once with the cargo, hides for 10 minutes, then returns. After 3 times in a row it stops |
| Low health, creeper, lava, walled in | Goes home at once, unloads, returns |
| Too hurt to survive the pearl (5 damage) | Does not pull. Dying next to the bed keeps the pearl, dying on the way wastes it |
| It dies | Respawns and picks up the boxes it dropped |
| A chest is blown up | Picks up the boxes from the ground |
| The bed is gone, blocked, or has lava next to it | Does not kill itself. Uses another bed within 32 blocks, or waits for you to place one |
| The respawn anchor runs low | Charges it with glowstone from a shulker box next to it |
| Disconnected or kicked | Reconnects, waits in the queue, and carries on once both accounts are back |
| The game crashes | Restart, press 继续 (Resume), and it carries on |
| The server lags | It measures time by the server's clock and slows down with it |

It can also send a message to your phone through [ntfy](https://ntfy.sh), Bark, ServerChan or a Discord webhook. This is off by default.

## Install

Put these three into `mods`:

1. Meteor Client for 26.3
2. rfresh2's Baritone for Fabric 26.3: <https://maven.2b2t.vc/releases/com/github/rfresh2/baritone-fabric/26.3-SNAPSHOT/>
3. [`下载/dadou-banyun-1.0.8.jar`](下载)

## First run

At the base you take from: sleep in a bed there with the hauler (use a respawn anchor in the nether). An ender chest there is a good idea.

At your base: double chests with free space, an ender chest, a bubble-column stasis chamber (at least 6 blocks of water), and a shulker box with ender pearls **placed on the ground** next to it.

1. Join with both accounts and press F7. On the 准备 (Setup) page choose 触发珍珠账号 on one and 搬运物资账号 on the other. They find each other within a few seconds
2. Pearl account: press 选珍珠点, right-click the sign of the chamber, check the pearl's coordinates and owner in the window, then confirm
3. Pearl account (optional): press 一个个选 and right-click the chests that should receive the boxes
4. Hauler: stand at the other base, press 一个个选 and right-click the double chests to empty
5. Open 总览 (Overview) and press 开始 (Start). **Pick only one chest the first time, and watch it**

Keys: F7 panel, F8 pause / resume, F9 stop. Both accounts always stop together.

## Get and build the source

```
git clone https://github.com/dadou250/dadou-banyun.git
cd dadou-banyun
./gradlew build
```

You need JDK 25. The jar ends up in `build/libs`. On Windows you can double-click `build.bat` instead: it downloads a portable JDK if you have none. Keep the folder path free of Chinese characters.

You can also fork this repository, allow Actions, run the workflow, and download the jar from the Artifacts of that run.

`offline-test` holds tests that run without the game, against a fake server that drops packets, lags, disconnects, breaks beds and sends attackers:

```
offline-test/run.sh FlowTest 20
offline-test/run.sh DangerTest 40
```

## Good to know

- Version 1.0.6 finished 175 boxes in 3 trips on 2b2t without stopping. Everything new in 1.0.8 was played through in a separate 26.3 world, but **not on 2b2t yet**
- If the other base is in the nether, the pearl has to bring the hauler back across dimensions. That works in the test world and is untested on 2b2t, so try it once with an empty inventory
- The hauler dies on every trip. Do not leave good armor on it
- 2b2t has no rules. Most other servers do not allow automation like this, so check before you use it there

## License

[GPL-3.0](LICENSE). The panel uses Noto Sans SC and Fusion Pixel, both under SIL OFL 1.1.

It uses the interfaces of [Meteor Client](https://github.com/MeteorDevelopment/meteor-client) (GPL-3.0) and [Baritone](https://github.com/rfresh2/baritone) (LGPL-3.0). None of their code is included here.

This is a player-made addon. It is not connected with Mojang, Microsoft, 2b2t.org or Meteor.
