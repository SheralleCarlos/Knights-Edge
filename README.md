<p align="center">
  <img src="assets/cover.png" alt="Knight's Edge" width="720" />
</p>

<h1 align="center">骑士之锋 · Knight's Edge (KSE)</h1>

<p align="center">
  <strong>Minecraft 1.20.1 · Forge 47.4.10+ · Version <code>1.20.1-1.0.1-beta</code></strong><br/>
  一款注重真实冷兵器攻防博弈、速度动能结算、淬毒消耗与多方块深板岩铸造体系的原创玩法模组。<br/>
  <em>A Minecraft 1.20.1 (Forge) gameplay mod focused on grounded cold-weapon combat, shield counterplay, velocity kinetics, venom tempering, and a multiblock deepslate casting foundry.</em>
</p>

<p align="center">
  <a href="https://modrinth.com/mod/knights-edge">Modrinth</a> ·
  <a href="https://www.curseforge.com/minecraft/mc-mods/knights-edge">CurseForge</a> ·
  <a href="https://github.com/SheralleCarlos/Knights-Edge/releases">Releases</a> ·
  <a href="https://github.com/SheralleCarlos/Knights-Edge/issues">Issue Tracker</a>
</p>

---

## 核心玩法与实机展示 · Gameplay Showcase

### 1. 盾反攻防与蓄力架势 · Shield Counterplay & Charged Stance
副手举盾稳稳格挡重击的同时，无需收盾即可直接贴盾反击；搭配破盾连击节奏与大范围蓄力「架势」清场，打造兼具距离感与博弈感的近战体验。

<p align="center">
  <img src="assets/screenshots/01_shield_duel.jpg" alt="Shield Counterplay Duel" width="720" />
</p>

### 2. 速度动能与立体骑空作战 · Velocity Kinetics, Cavalry & Aerial Combat
将速度与相对动量融入战斗反馈：冲刺突进、骑乘高速冲锋与双侧横扫、鞘翅高空俯冲突袭无缝衔接，彻底打破站桩互砍。

<p align="center">
  <img src="assets/screenshots/02_cavalry_slash.jpg" alt="Mounted Cavalry Combat" width="49%" />
  <img src="assets/screenshots/03_elytra_dive.jpg" alt="Elytra Aerial Dive Strike" width="49%" />
</p>

### 3. 腐液淬毒与多方块深板岩铸造 · Venom Tempering & Multiblock Deepslate Foundry
通过腐液炼药锅浸锅淬毒持续压血，并亲手搭建多高度深板岩铸造炉，体验石板刻模、鼓风控温、液压测压、铜阀浇注与合金强化的完整铸造工艺；原生可选兼容 **JEI / EMI / REI** 三大配方管理器。

<p align="center">
  <img src="assets/screenshots/04_venom_cauldron.jpg" alt="Caustic Poison Cauldron" width="49%" />
  <img src="assets/screenshots/05_deepslate_foundry.jpg" alt="Multiblock Deepslate Casting Foundry" width="49%" />
</p>

### 4. 游戏内图文兵典与 3D 锻造炉思索 · Illustrated Handbook & 3D Furnace Ponder
内置按步战、骑空、淬附、锻铸与实战流派分类的双页图文图鉴，内置机械动力思索风格 **3D 交互式锻造炉搭建引导**（支持 H2/H3/H4 炉高切换、分步动画与自由拖拽旋转），并完整支持 **10 国语言**（简中/繁中/文言文/英/日/韩/德/法/意/西）。

<p align="center">
  <img src="assets/screenshots/06_illustrated_handbook.jpg" alt="In-Game Illustrated Handbook" width="49%" />
  <img src="assets/screenshots/07_furnace_ponder_3d.jpg" alt="Interactive 3D Casting Furnace Ponder" width="49%" />
</p>

---

## 环境要求与许可协议 · Requirements & License

- **Minecraft**: `1.20.1`
- **Mod Loader**: `Forge 47.4.10+`
- **Optional Recipe Viewers**: `JEI` / `EMI` / `REI` (zero hard dependencies)
- **Java**: `JDK 17`
- **License**: **`CC BY-NC-SA 4.0`** (see [`LICENSE.txt`](LICENSE.txt))
  - ✅ 允许署名后原样收录进**非盈利**整合包免费分发
  - ✅ 允许非商业二创/衍生开发，但**衍生作品必须以相同协议开源公开完整源码**
  - ❌ **严禁第三方用于任何商业盈利、付费分发或未经授权的商业平台搬运**
  - 🛡️ 著作权人（Sheralle）保留全部独家商业权利

```bash
./gradlew build
```

Built JARs are emitted to `build/libs/`.
