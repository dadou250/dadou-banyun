#!/usr/bin/env python3
"""
做「天然图鉴」：src/main/resources/assets/dadou-banyun/hunt/natural.txt

用法：natural.py 量出来的数据文件夹 游戏的 jar 输出文件

数据是让真的 26.3 自己生成世界量出来的，一行一个区块：
  {"d":"overworld","x":1,"z":2,"p":手放的树叶几块,"s":["village_plains"],"b":{"stone":12000,...},"h":{"oak_log":横着的几块,"double_chest":2}}
再和游戏 jar 里自带的建筑图纸（data/minecraft/structure 里的 nbt）对一遍，补上没量到的方块。
"""
import collections, glob, json, os, sys, zipfile, gzip, io

DATA, JAR, OUT = sys.argv[1:4]
LAND = [('village', 'VILLAGE'), ('stronghold', 'STRONGHOLD'), ('mineshaft', 'MINESHAFT'), ('fortress', 'FORTRESS'), ('bastion', 'BASTION'),
        ('end_city', 'END_CITY'), ('monument', 'MONUMENT'), ('mansion', 'MANSION'), ('trial_chambers', 'TRIAL'), ('ancient_city', 'ANCIENT'),
        ('desert_pyramid', 'DESERT'), ('jungle_pyramid', 'JUNGLE'), ('igloo', 'IGLOO'), ('swamp_hut', 'HUT'), ('ruined_portal', 'RUINED'),
        ('shipwreck', 'SHIPWRECK'), ('ocean_ruin', 'OCEAN_RUIN'), ('pillager_outpost', 'OUTPOST'), ('trail_ruins', 'TRAIL'), ('abandoned_camp', 'CAMP')]
BOOK = {'village': 'VILLAGE', 'bastion': 'BASTION', 'end_city': 'END_CITY', 'woodland_mansion': 'MANSION', 'trial_chambers': 'TRIAL', 'ancient_city': 'ANCIENT',
        'igloo': 'IGLOO', 'ruined_portal': 'RUINED', 'shipwreck': 'SHIPWRECK', 'underwater_ruin': 'OCEAN_RUIN', 'pillager_outpost': 'OUTPOST', 'trail_ruins': 'TRAIL', 'abandoned_camp': 'CAMP'}
DIMS = ['overworld', 'the_nether', 'the_end']


def land(s):
    for a, b in LAND:
        if s.startswith(a): return b


z = zipfile.ZipFile(JAR)
blocks = {n.split('/')[-1][:-5] for n in z.namelist() if n.startswith('assets/minecraft/blockstates/') and n.endswith('.json')}
rows = {}
for f in sorted(glob.glob(DATA + '/nat_*.jsonl')):
    for line in open(f, encoding='utf-8'):
        try: r = json.loads(line)
        except ValueError: continue
        if all(b in blocks for b in r['b']) and all(b in blocks or b == 'double_chest' for b in r['h']): rows[r['d'], r['x'], r['z']] = r

# ---- 荒野里的
DULL = {'nether_fossil', 'buried_treasure'}
wild, side, total = collections.defaultdict(collections.Counter), collections.defaultdict(collections.Counter), collections.Counter()
for r in rows.values():
    if [s for s in r['s'] if s not in DULL]: continue
    total[r['d']] += 1
    for b in r['b']: wild[r['d']][b] += 1
    for b in r['h']: side[r['d']][b] += 1
inside = set()
for r in rows.values():
    for s in r['s']:
        if land(s): inside.add(s)
# 建筑边上会漏出来几块，不能当成荒野的。只在建筑里才有、荒野里又很少见的，都算建筑的
LEAK = ('planks', 'fence', 'rail', 'torch', 'lantern', 'chain', 'copper', 'tuff_', 'trial', 'vault', 'hopper', 'wool', 'carpet', 'glazed', 'polished', 'deepslate_tile', 'deepslate_brick', 'cobbled_deepslate',
        'bricks', 'stairs', 'slab', 'wall', 'door', 'path', 'chest', 'furnace', '_bed', 'prismarine', 'sea_lantern', 'cut_sand', 'chiseled', 'candle', 'cobweb', 'bookshelf', 'farmland', 'crafting', 'glass',
        'iron_bars', 'button', 'ladder', 'barrel', 'suspicious', 'spawner', 'mud_brick', 'packed_mud', 'purpur', 'end_rod', 'gold_block', 'quartz', 'campfire', 'straw')
# 名字里带着这些字、但确实是地形的
KEEP = {'copper_ore', 'deepslate_copper_ore', 'raw_copper_block', 'nether_quartz_ore', 'pale_moss_carpet', 'moss_carpet'}
# 是从别处漏进来的
DROP = {'overworld': {'netherrack'}, 'the_nether': set(), 'the_end': set()}
# 天然会有、但是要碰运气才量得到的：蘑菇岛、干死的珊瑚、水火相遇、时间久了长出来的
ALSO = {'overworld': '''air water lava bubble_column cobblestone obsidian stone basalt fire ice frosted_ice snow snow_block powder_snow mycelium red_mushroom brown_mushroom red_mushroom_block brown_mushroom_block mushroom_stem
 turtle_egg frogspawn cactus_flower wither_rose moving_piston open_eyeblossom closed_eyeblossom resin_clump creaking_heart golden_dandelion torchflower_ sculk sculk_vein sculk_sensor sculk_shrieker sculk_catalyst
 mossy_cobblestone nether_portal_ infested_stone infested_deepslate spore_blossom azalea flowering_azalea azalea_leaves flowering_azalea_leaves rooted_dirt hanging_roots moss_block moss_carpet cave_vines cave_vines_plant
 big_dripleaf big_dripleaf_stem small_dripleaf amethyst_block budding_amethyst amethyst_cluster small_amethyst_bud medium_amethyst_bud large_amethyst_bud calcite smooth_basalt raw_iron_block raw_copper_block
 pointed_dripstone dripstone_block magma_block bone_block coal_block_ mangrove_roots muddy_mangrove_roots mangrove_propagule bamboo bamboo_sapling melon pumpkin cocoa sweet_berry_bush bee_nest vine glow_lichen
 packed_ice blue_ice podzol coarse_dirt red_sand red_sandstone terracotta white_terracotta orange_terracotta yellow_terracotta brown_terracotta red_terracotta light_gray_terracotta sea_pickle sponge_ kelp kelp_plant
 dead_tube_coral dead_brain_coral dead_bubble_coral dead_fire_coral dead_horn_coral dead_tube_coral_block dead_brain_coral_block dead_bubble_coral_block dead_fire_coral_block dead_horn_coral_block
 dead_tube_coral_fan dead_brain_coral_fan dead_bubble_coral_fan dead_fire_coral_fan dead_horn_coral_fan dead_tube_coral_wall_fan dead_brain_coral_wall_fan dead_bubble_coral_wall_fan dead_fire_coral_wall_fan dead_horn_coral_wall_fan
 tube_coral brain_coral bubble_coral fire_coral horn_coral tube_coral_block brain_coral_block bubble_coral_block fire_coral_block horn_coral_block tube_coral_fan brain_coral_fan bubble_coral_fan fire_coral_fan horn_coral_fan
 tube_coral_wall_fan brain_coral_wall_fan bubble_coral_wall_fan fire_coral_wall_fan horn_coral_wall_fan''',
        'the_nether': 'air cave_air lava fire soul_fire bone_block dried_ghast magma_block obsidian_ glowstone basalt blackstone nether_sprouts twisting_vines twisting_vines_plant weeping_vines weeping_vines_plant wither_rose moving_piston red_mushroom brown_mushroom',
        'the_end': 'air end_stone chorus_plant chorus_flower obsidian bedrock end_gateway end_portal dragon_egg fire iron_bars wall_torch end_crystal_ moving_piston'}
natural = {}
for d in DIMS:
    s = {b for b, n in wild[d].items() if n >= 2 and (b in KEEP or not any(k in b for k in LEAK))}
    natural[d] = (s | {b for b in ALSO[d].split() if b in blocks}) - DROP[d]

# ---- 建筑里的
most, turned, keep, chunks = collections.defaultdict(collections.Counter), collections.defaultdict(collections.Counter), collections.Counter(), collections.Counter()
twin = collections.Counter()
for r in rows.values():
    f = {land(s) for s in r['s']} - {None}
    if len(f) != 1: continue  # 两种叠在一起的分不清是谁的
    f = next(iter(f)); chunks[f] += 1
    for b, n in r['b'].items():
        if b not in natural[r['d']]: most[f][b] = max(most[f][b], n)
    for b, n in r['h'].items():
        if b == 'double_chest': twin[f] = max(twin[f], (n + 1) // 2)
        else: turned[f][b] = max(turned[f][b], n)
    keep[f] = max(keep[f], r['p'])

# ---- 图纸里有、但是没量到的，按图纸里一张最多几个来补
try:
    import nbtlib
    for n in z.namelist():
        if not n.startswith('data/minecraft/structure/') or not n.endswith('.nbt'): continue
        f = BOOK.get(n.split('/')[3].replace('.nbt', ''))
        if not f: continue
        t = nbtlib.File.parse(io.BytesIO(gzip.decompress(z.read(n))))
        pal = t.get('palette') or t['palettes'][0]
        c = collections.Counter(int(b['state']) for b in t['blocks'])
        one, tilt = collections.Counter(), collections.Counter()
        for i, s in enumerate(pal):
            b = str(s.get('id') or s.get('Name')).replace('minecraft:', ''); p = s.get('properties') or s.get('Properties') or {}
            one[b] += c[i]
            if 'axis' in p and str(p['axis']) != 'y': tilt[b] += c[i]
            if str(p.get('persistent', '')) == 'true': keep[f] = max(keep[f], c[i])
        for b, k in one.items():
            if b in blocks and not any(b in natural[d] for d in DIMS) and b not in ('air', 'cave_air', 'jigsaw', 'structure_block', 'structure_void'): most[f][b] = max(most[f][b], min(1024, k))
        for b, k in tilt.items(): turned[f][b] = max(turned[f][b], k)
except ImportError:
    print('没装 nbtlib，图纸没有对', file=sys.stderr)

# ---- 地狱里的废弃传送门用的是同一批图纸，生成的时候把石头那一套换成黑石那一套（照游戏自己的换法），铁栏杆换成锁链
DARK = {'cobblestone': 'blackstone', 'stone': 'polished_blackstone', 'stone_bricks': 'polished_blackstone_bricks', 'cobblestone_stairs': 'blackstone_stairs', 'stone_stairs': 'polished_blackstone_stairs',
        'stone_brick_stairs': 'polished_blackstone_brick_stairs', 'cobblestone_slab': 'blackstone_slab', 'smooth_stone_slab': 'polished_blackstone_slab', 'stone_slab': 'polished_blackstone_slab',
        'stone_brick_slab': 'polished_blackstone_brick_slab', 'stone_brick_wall': 'polished_blackstone_brick_wall', 'cobblestone_wall': 'blackstone_wall', 'chiseled_stone_bricks': 'chiseled_polished_blackstone',
        'cracked_stone_bricks': 'cracked_polished_blackstone_bricks', 'iron_bars': 'iron_chain'}
most['RUINED'].update({b: max(n, most['RUINED'][b]) for b, n in dict(stone_bricks=63, stone_brick_slab=40, stone_brick_stairs=20, obsidian=31, iron_bars=22, stone=7, chiseled_stone_bricks=6, stone_slab=10, smooth_stone_slab=10, gold_block=6).items()})
for b, d in DARK.items():
    if most['RUINED'][b] and d not in ('blackstone',): most['RUINED'][d] = max(most['RUINED'][d], most['RUINED'][b])

# ---- 老版本（1.13 以前）的村庄现在生成不出来了，照老代码写。没有床、没有钟、没有木桶，只有铁匠铺有一个箱子两个熔炉
most['OLD_VILLAGE'].update(chest=1, furnace=2, crafting_table=1, bookshelf=14, torch=10, wall_torch=12, cobblestone_stairs=40, oak_planks=260, oak_stairs=80, oak_slab=30, oak_fence=60, oak_door=4, oak_pressure_plate=4, glass_pane=24,
                           farmland=100, wheat=100, carrots=100, potatoes=100, beetroots=100, ladder=12, iron_bars=16, black_wool=6, smooth_stone_slab=40, stone_slab=30, stone_brick_slab=20, sandstone_stairs=80, sandstone_slab=60, cut_sandstone=120,
                           chiseled_sandstone=4, smooth_sandstone=260, acacia_planks=260, acacia_stairs=80, acacia_fence=60, acacia_door=4, spruce_planks=260, spruce_stairs=80, spruce_fence=60, spruce_door=4, dirt_path=184, cobweb=20)
turned['OLD_VILLAGE'].update(oak_log=60, acacia_log=60, spruce_log=60)
# 现在的村庄：地里种什么是碰运气的，僵尸村庄到处是蜘蛛网，量到的不一定是最多的
for b, n in dict(cobweb=30, wheat=100, carrots=60, potatoes=80, beetroots=40, farmland=100, cobblestone_stairs=40, oak_slab=30, smooth_stone_slab=40, glass_pane=24, iron_bars=16, torch=10).items(): most['VILLAGE'][b] = max(most['VILLAGE'][b], n)
# 地牢是地形的一部分，没有名字，照代码写：最多两个箱子、一个刷怪笼
most['DUNGEON'].update({'spawner': 1, 'chest': 2, 'cobblestone': 256, 'mossy_cobblestone': 256}); twin['DUNGEON'] = 1
twin['MANSION'] = 16  # 图纸 2x2_a2 一间屋子里就有 13 个大箱子
# 要塞、神殿的箱子位置是代码里写死的，量到的可能不够多
for f, b, n in (('STRONGHOLD', 'chest', 3), ('DESERT', 'chest', 4), ('JUNGLE', 'chest', 2), ('JUNGLE', 'dispenser', 2), ('VILLAGE', 'bell', 1), ('VILLAGE', 'furnace', 2), ('VILLAGE', 'brown_wall_banner', 24), ('STRONGHOLD', 'bookshelf', 240), ('MINESHAFT', 'spawner', 2), ('FORTRESS', 'spawner', 2), ('FORTRESS', 'chest', 3), ('BASTION', 'lantern', 24)):
    most[f][b] = max(most[f][b], n)

# 地牢会正好生成在别的建筑旁边，它的箱子和刷怪笼不能算到那种建筑头上
for f in list(most):
    if f not in ('STRONGHOLD', 'MINESHAFT', 'FORTRESS', 'BASTION', 'MANSION', 'DUNGEON'): most[f].pop('spawner', None)
for f, n in dict(HUT=0, MONUMENT=0, TRAIL=0, IGLOO=1, RUINED=1, OCEAN_RUIN=1, OUTPOST=1, JUNGLE=2, SHIPWRECK=3, DESERT=4).items():
    if n: most[f]['chest'] = n
    else: most[f].pop('chest', None)
    if f not in ('SHIPWRECK',): twin.pop(f, None)

if '-v' in sys.argv:
    for d in DIMS: print(d, '当成建筑漏出来的：', {b: n for b, n in wild[d].most_common() if b not in natural[d]})
out = ['// 天然图鉴。由 tools/natural.py 生成，不要手改。', f'// 量了 {len(rows)} 个区块：荒野 {sum(total.values())} 个，' + '、'.join(f'{f} {n}' for f, n in sorted(chunks.items()))]


def lines(l, width=170):
    b = ''
    for w in l:
        if len(b) + len(w) > width: out.append(b.strip()); b = ''
        b += w + ' '
    if b: out.append(b.strip())


for d in DIMS:
    out.append('@' + d); lines(sorted(natural[d]))
# ---- 老地形：2b2t 在 2023 年 8 月以前是 1.12，那时候生成的地方，0 格以上只会有老方块。
# 拿真的 1.8.9、1.9、1.12.2 存档让 26.3 升级，再数过一遍，除了和新地形挨着的那一圈，一个新方块都没有
YOUNG = {'overworld': 'amethyst azalea bamboo basalt bee_nest dripleaf blue_ice coral bubble_column calcite cave_vines cherry eyeblossom copper cornflower creaking deepslate dripstone frogspawn glow_lichen hanging_roots infested_deepslate kelp '
                      'lily_of_the_valley magma_block mangrove moss_block moss_carpet mud pale_ pink_petals powder_snow raw_ resin rooted_dirt sculk sea_pickle seagrass smooth_basalt spore_blossom sweet_berry tuff turtle_egg',
         'the_nether': 'ancient_debris basalt blackstone bone_block crimson nether_gold_ore nether_sprouts nether_wart_block shroomlight soul_soil twisting warped weeping dried_ghast'}
for d, q in YOUNG.items():
    q = q.split(); out.append(f'@{d}_old'); lines(sorted(b for b in natural[d] if not any(k in b for k in q)))
for f in [b for _, b in LAND] + ['OLD_VILLAGE', 'DUNGEON']:
    if not most[f]: continue
    out.append('#' + f)
    l = []
    for b, n in sorted(most[f].items()):
        if b in ('air', 'cave_air'): continue
        if b.endswith('_bed'): n = (n + 1) // 2
        l.append(f'{b}:{n}')
    if twin[f]: l.append(f'=chest:{twin[f]}')
    if keep[f]: l.append(f'=leaves:{keep[f]}')
    lines(l)
# 横着的另记一份，编号前面加个 ~
    lines([f'~{b}:{n}' for b, n in sorted(turned[f].items()) if b != 'bone_block'])
os.makedirs(os.path.dirname(OUT), exist_ok=True)
open(OUT, 'w', encoding='utf-8').write('\n'.join(out) + '\n')
print(len(rows), '个区块', dict(total), os.path.getsize(OUT), '字节')
