<img src="docs/banner.svg" alt="CTCS Train Control" width="100%">

# CTCS Train Control

**Minecraft 1.21.1 · NeoForge · Create 6.0.10**

给 Create 的列车加一套“驾驶室”：风格速度表、逐车可调的牵引参数、贴在车厢里的常驻信息屏，以及一套会替你看前车的 ATP 防护系统。

> 设计取向不是“再加一个挡视线的 HUD”，而是把运行信息放到**车内的屏幕上**——像真实动车组那样，抬头就能看见，不占用视野中央。

[功能](#功能) · [安装](#安装) · [使用](#使用) · [配置](#配置) · [构建](#从源码构建) · [许可](#许可) · [致谢](#致谢与参考项目)

---

## 功能

### 1. 方块表面常驻显示（默认工作方式）

两块 2 像素厚的薄屏，文字由 `BlockEntityRenderer` 直接画在面板上，**没有 GUI、没有右键弹窗**，放上去就一直显示。

| 方块 | ID | 显示内容 |
| --- | --- | --- |
| 列车显示屏 | `cstc:train_display` | 列车名、车速（km/h 大字）、限速 `LIM`、ATP 状态、下一站、站距、下一岔口距离 |
| 下一站显示屏 | `cstc:station_display` | `NEXT STATION`、站名大字、剩余米数、到站告警 |

屏幕布局：

```
┌──────────────────────────┐
│  CTCS EXPRESS            │  ← 列车名
│                          │
│   96  km/h               │  ← 车速，超大字号
│                          │
│  LIM 120      ATP OK     │  ← 超速变红；OK / SLOW / BRK / OFF
│                          │
│  > 中央车站              │  ← 下一站
│    1320 m                │
│                          │
│  JCT 480 m               │  ← 到下一个岔口 / 线路尽头
└──────────────────────────┘
```

- **装在车上**：作为列车结构的一部分被组装（超级胶 / 动力轴承），跟着车跑，实时刷新；
- **放在地上**：服务端每 10 tick 找最近的列车推送数据（站内 32 格、其他位置 48 格），无人值守的站台屏也能用；
- 没有数据时显示 `CTCS / NO SIGNAL`，表示还没连上车，而不是方块坏了；
- 夜间可读：渲染使用满亮度光照，不吃方块光照等级。

### 2. 逐车参数：列车电脑

`cstc:train_computer`，装在车上后**直接在车上右键**打开这台车的调参界面，只影响这一列车：

| 参数 | 单位 | 说明 |
| --- | --- | --- |
| 加速度 | m/s² | 1.0 – 5.0 比较合理，Create 默认约 3.0 |
| 最高速度 | km/h | 换算为 `kmh / 72` blocks/tick 后写入 |
| 起步声音 | — | 无 / 内燃机 / 电机 |
| 运行声音 | — | 游戏原声 / 电机 / 内燃机 / 蒸汽机 / 自定义；选“电机”或起步音选“电机”会启用分层 VVVF 音效 |
| 自定义音效 ID | — | 选中“自定义”时生效，填命名空间 ID，如 `mymod:train_loop` |
| 优先级 | 0–9 | 默认 5；**数字越小越优先**，两车相遇时低优先级的一方让行 |

参数存在 `config/cstc_train_profiles.json`，按列车 UUID 索引，退出重进、重启服务器都保留。

### 3. ATP 自动防护

- **门禁**：只有这列车在组装时真的带了 `cstc:atp_module`，列车电脑里的加速度/限速才会解锁，ATP 才会工作；
- **前车检测**：沿轨道图向前扫描，取最近的前车与本车距离；
- **制动曲线**：安全速度按 `v = sqrt(2 · a · d · k)` 计算（`k` 为安全系数，默认 0.85），据此给出目标速度；
- **线路尽头**：轨道图前方无可行线路时也会按制动曲线减速（HUD 显示“线路尽头”）；如果尽头就是目的地车站，则交给 Create 自己的进站停车逻辑，不会在站台前 5 格突然刹停；
- **状态机**：`OK` → `SLOW`（进入减速区）→ `BRK`（紧急制动区），屏幕同步变色，接近车站时播放提示音；制动状态永远优先于 `YLD`/`SIDE` 显示；
- **右侧会让**：两列 ATP 车相遇时，优先级低的一方让行；优先方会请求对方在下一个岔口**右转进侧线**（`SIDE`），不是倒车。优先级相同则按列车 UUID 决出唯一让行方，避免“两车互等”死锁；
- **不夺权**：ATP 只做减速与提示，不会强行改变你的目的地或替你停车；超速兜底由列车电脑设定的限速负责。

### 4. ATP 启用条件（无绑定步骤）

**不需要任何连接器**。是否解锁 ATP 只看一件事：这列车的组装结构里有没有 `cstc:atp_module` 方块。

1. 把 **ATP 模块** 和 **列车电脑** 一起粘进车厢结构；
2. 组装成列车 → ATP 自动生效，列车电脑里的加速度/最高速度字段变为可编辑，屏幕和 HUD 开始显示 `ATP` 状态；
3. 想确认某一列车到底装没装，跑 `/ctcs fix`，它会逐车打印“ATP 是否装配”。

> 早期版本有一个 `cstc:train_linker` 连接器，要求手动把「ATP 模块 → 列车 → 屏幕」逐个右键绑定。车上组装后 ATP 方块无法右键、未组装时又无处可绑，实际根本走不通，已在 1.0.0 之后移除。屏幕绑定列车也不需要它——右键屏幕会自动绑定最近的列车（详见第 1 节）。


### 5. 驾驶室速度表（HUD，默认关闭）

`client/DashboardOverlay` 提供的圆形速度表 + 限速环，只在**真正坐在驾驶位**时绘制（通过 Create 的 `ControlsHandler` 判定），乘客看不到。
HUD 上会显示该车的 `P0–P9` 优先级与让行状态。因为多数人更喜欢屏幕方块，**默认关闭**；想要就改 `config/cstc.json` 里的 `hudEnabled`。

### 6. VVVF / 牵引电机音效

运行声音选「电机」（或起步音选「电机」）时，启用 8 段 VVVF 逆变音 + 2 段电机音，按速度分层切换并变频。音效来自
[CreateTrainControl](https://github.com/AndreaFrederica/CreateTrainControl)（MIT，许可见 `licenses/`），播放与清理逻辑为本项目改写。
每列车只播放一组音轨（取你乘坐或离你最近的那节车厢），以客户端位移测算车速并分层切换；走远、下车或换世界会立即停止，不会整列车叠加、也不会重进世界后残留。运行声音不再依赖坐在驾驶位或 Create 的内部音效钩子。

---

## 安装

### 依赖

| 组件 | 版本 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.248 及以上 |
| Create | 6.0.10 及以上（`6.0.10-281` 测试通过） |
| Java | **必须是 21**（不要使用 22/24/26 等更高版本） |

> Create 版本必须匹配：本项目有 5 个 Mixin 注入 Create / 原版渲染的内部方法，版本不符会在启动时直接崩溃并提示注入失败。

> **不要在游戏运行时替换 `cstc-1.0.0.jar`**：NeoForge 的 SecureJarHandler 会为 mod jar 保留文件句柄并缓存已读取的条目。游戏运行期间覆盖这个 jar，正在运行的 JVM 后续再去读取尚未加载的类就会失败，抛出 `java.lang.NoClassDefFoundError: com/cstc/...`（类名每次可能不同，例如 `TrainLookup`、`AtpController$TrackObstacle`、`AtpController`），整个服务器 tick 循环崩溃、存档退回主菜单。而 jar 文件本身完全正常，`unzip -t` 和 `javap` 都能读——所以很容易误判成「模组缺类」或「Java 版本不兼容」。**正确做法：完全退出游戏（确认任务管理器里没有 java 进程）→ 替换 jar → 重新启动。**
>
> 模组自身也做了两层防护：启动时 `ClassPreloader` 会把 jar 内所有类一次性加载完，运行期不再需要读 jar；`TrainMixin` / `NavigationMixin` 的每个注入点都包了 `Throwable` 兜底，万一仍然链接失败，只停用对应功能并在日志打印一次 `[CTCS] ... disabled`，不会崩服。
>
> Java 版本建议使用 **21**（1.21.1 官方支持范围），Java 22/24/26 不属于 NeoForge 1.21.1 的支持组合。

### 步骤

1. 安装 NeoForge 21.1.248+ 的 1.21.1 实例；
2. 把 `create-6.0.10-*.jar` 放进 `mods/`；
3. 把 `cstc-1.0.0.jar` 放进 `mods/`（客户端与服务端都要）；
4. **完全退出游戏**再启动（只退回主菜单不会重新加载 mixin）。

---

## 使用

### 物品一览

都在创造模式物品栏的独立标签 **「CTCS 列车控制」** 里：

- 列车电脑 `cstc:train_computer`
- ATP 模块 `cstc:atp_module`
- 列车显示屏 `cstc:train_display`
- 下一站显示屏 `cstc:station_display`

### 快速上手

1. 造一列车，把 **列车电脑**、**ATP 模块**、**显示屏** 用超级胶粘进车厢结构（屏幕建议贴内壁或车头，正面朝外）；
2. 组装成列车；
3. 上车右键 **列车电脑** → 设加速度 2.5、最高速度 120、运行声音“电机” → 应用；
4. 起步，看屏幕：速度、`LIM 120`、`ATP OK`、下一站和站距都会自己刷新。

### 岔口距离 `JCT`

从车头所在的 `TravellingPoint` 出发，沿 `TrackGraph` 向前走，累加轨道长度，直到遇到出口数 > 1 的节点（岔口）或 0（线路尽头）。
显示 `JCT --` 说明车头下方没识别到轨道边，把车往后推一点让车头踩稳轨道即可。

### 诊断命令 `/ctcs fix`

一条命令完成"重载 + 修复 + 报告"，结果直接发到聊天栏，不再往 `latest.log` 里刷诊断：

- 重新读取 `cstc_train_profiles.json`、`cstc_atp_links.json` 和 `cstc.json`；
- 重置客户端声音状态（停掉旧音轨、清空缓存并重新检测）；
- 列出服务器当前所有列车：名称、UUID、限速、加速度、优先级、运行音/起步音、ATP 模块是否装配；
- 客户端把识别到的列车、距离、车速、是否会播放音效汇报到聊天栏；
- 同时播放一次「到站提示音」做**音频自检**：听得到说明声音系统正常，听不到请检查游戏主音量与「中立」音量。

电力列车停稳时会保留一层很轻的逆变器底噪（表示列车带电），起步后按速度切换 VVVF 频段与电机音层。

进入游戏不再自动弹欢迎信息；需要查看状态时手动运行 `/ctcs fix`。
调试日志默认关闭，按 `/ctcs debug` 切换（会立刻写回 `config/cstc.json`），不要手改文件后再靠退出保存。

---

## 配置

`config/cstc.json`（首次启动自动生成）：

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `hudEnabled` | `false` | 是否显示驾驶室速度表 HUD |
| `atpEnabled` | `true` | ATP 总开关 |
| `maxScanDistance` | `160.0` | 前车扫描最大距离（格） |
| `slowdownDistance` | `70.0` | 进入减速区的距离 |
| `emergencyDistance` | `32.0` | 进入紧急制动区的距离 |
| `finalStopDistance` | `5.0` | 认为“已到站”的距离 |
| `safetyFactor` | `0.85` | 制动曲线安全系数，越小越保守 |
| `stationWarningDistance` | `30.0` | 到站提示音触发距离 |
| `passingSidingEnabled` | `true` | 是否启用低优先级列车右转进侧线的会让逻辑 |
| `debugLogging` | `false` | 输出 `[CTCS]` / `[ATP]` 调试日志；每车每秒最多 1 条，且**每会话最多 2000 行**，超预算自动关闭并写回 `false`。用 `/ctcs debug` 可即时开关，退出时不会再用旧内存值覆盖外部修改。 |

其他数据文件：`config/cstc_train_profiles.json`（逐车参数）。

---

## 从源码构建

```bash
# JDK 21
./gradlew build
# 产物：build/libs/cstc-1.0.0.jar
```

> 本仓库的 `build.gradle` 保留了作者本地网络环境的两处适配：NeoForge Maven 走 BMCLAPI 镜像、`localrepo/` 提供本地 shim。`localrepo/`、`tools/`、`refs/` 已在 `.gitignore` 中排除，不会随仓库分发。网络正常时把 `repositories` 里的镜像换回官方地址即可。

### 项目结构

```
src/main/java/com/cstc/
├── CSTCMod.java                 注册入口（方块/物品/方块实体/网络包）
├── block/                       方块、方块实体、屏幕 GUI
├── client/                      BER 渲染、HUD、客户端数据填充
├── mixin/                       Create 注入（速度、限速、交互、声音）
├── network/                     自定义包与快照下发
├── train/                       ATP 控制器、参数存储、轨道距离计算
└── config/CSTCConfig.java       cstc.json
```

---

## 已知限制

- 只在单人 / LAN 上完整测试过，专用服务器尚未充分验证；
- 列车参数按 **列车 UUID** 存在 `config/` 而不是存档里，换存档后同一列车 ID 才会串上；
- Mixin 绑定了 Create 6.0.10 的内部方法签名，升级 Create 大版本需要重新适配；
- 屏幕文字使用原版字体批量绘制，超长站名会自动截断。

---

## 许可

本项目本体采用 **GNU Affero General Public License v3.0 only**（SPDX: `AGPL-3.0-only`，OSI 认可的开源许可证，见 [LICENSE](LICENSE)）。

- 允许自由使用、修改与再分发，**包括商业用途**；但衍生作品必须以同一许可证开源，并保留版权与许可声明；
- **第 13 条（网络交互）**：如果你修改了本项目并通过网络与用户交互（例如运行修改版的专用服务器），必须向这些用户提供该修改版对应的完整源代码；
- 本项目的授权**仅为 AGPL v3.0**，不是 “or later”，也不附加任何额外限制；已发布版本不得改回其他许可证；
- 第三方 MIT 音效（CreateTrainControl、Wenting Zhang）按各自许可保留，MIT 条款与 AGPLv3 兼容，见 [NOTICE.md](NOTICE.md) 与 `licenses/`。

Copyright (C) 2026 CTCS Train Control contributors.

---

## 致谢与参考项目

实现过程中参考了下列项目的公开行为、API 语义与算法思路，**未复制其源码**（详见 [NOTICE.md](NOTICE.md)）：

- **[Create](https://github.com/Creators-of-Create/Create)** — 列车、轨道图、仪表盘的 API 基础；
- **[Create Railways Navigator](https://github.com/MisterJulsen/Create-Train-Navigator)**（LGPL-3.0）— 确认 `navigation.destination` / `distanceToDestination` 的语义，以及 `advanced_display` 这类“朝外面板”的呈现思路；
- **[Create Realism](https://github.com/stacode123/CreateRealism)**（MIT）— 制动曲线 `v = sqrt(2·a·d·k)` 与安全系数分级的设计思路；
- **[Create: Dynamic Blocking / Create_ATP](https://github.com/wess09/Create_ATP)** — 沿轨道图扫描前车、动态闭塞的思路；
- **[Create: Individual Train Speeds](https://modrinth.com/mod/create-individual-train-speeds)** — 逐车速度上限的产品思路参考。
- **[CreateTrainControl](https://github.com/AndreaFrederica/CreateTrainControl)**（MIT）— 8+2 段 VVVF/电机音效与速度分层思路；许可原文在 `licenses/`，上游致谢「和光 Channel」，第三方 Wenting Zhang 音效许可同样保留。

Create Realism 与 CreateTrainControl 的 MIT 许可原文按许可要求分别保留在 `NOTICE.md` 与 `licenses/` 中。

---

## 贡献者

- **wangming-tainanqile**（仓库所有者，[@wangming-tainanqile](https://github.com/wangming-tainanqile)）— 需求、设计取舍、测试与实机调参

问题与建议请开 Issue；源代码按 [AGPL-3.0-only](LICENSE) 提供。
