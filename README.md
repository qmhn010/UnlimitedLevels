# UnlimitedLevels

一个在 **Spigot / Paper 1.8.8 ~ 1.12.2** 之间通用的 Minecraft 服务端插件，解决两件事：

1. **突破原版等级上限** —— 用一套自定义的等级 / 经验体系取代原版经验，等级上限可配置为「无限」；
2. **两种接管原版经验条的方式**（可切换）：
   * `HIDDEN`：把原版经验条压成空槽，等级改用 ActionBar / 侧边栏显示；
   * `MIRROR`：**直接用原版经验条显示自定义等级**，几万级也能正常画出来。

另外可选：**PlaceholderAPI 占位符**（`%ul_level%` 等）供聊天/计分板/全息等插件调用，详见第 9 节。

构建产物：`target/UnlimitedLevels-1.0.0.jar`

---

## 1. 三种做法怎么选（重点）

| 方案 | 原版经验条 | 能否显示高等级 | 附魔 / 铁砧 | AttributePlus / ILS 经验加成 |
| --- | --- | --- | --- | --- |
| **A. HIDDEN + INTERCEPT**（默认） | 空槽 | 靠 ActionBar 显示 | ❌ 用不了（原版等级为 0） | ⚠️ 只有监听优先级早于 MONITOR 的插件能吃到 |
| **B. MIRROR + INTERCEPT** | 直接显示真实等级 | ✅ | ✅ 可用，但附魔扣的等级会被同步回来（可配成扣自定义等级） | ⚠️ 同上 |
| **C. MIRROR + PASSTHROUGH** | 直接显示真实等级 | ✅ | ✅ | ✅ 全兼容，推荐 |

**如果你就是想要「原版经验条显示突破上限的等级 + 吃到属性插件的经验加成」，抄这份配置就行：**

```yaml
vanilla:
  manage-exp-bar: true
  bar-mode: MIRROR        # 原版经验条 = 真实等级
  xp-flow: PASSTHROUGH    # 让属性插件先改经验，我们再读
  zero-death-drop: true
  enchant-cost: true      # 想让附魔依然花等级就开；想免费附魔就关
display:
  mode: NONE              # 只用原版经验条，不要 ActionBar
leveling:
  base-exp: 100
  exp-multiplier: 1.0     # 想看到几万级就用线性；1.08 那种指数曲线等级涨得极慢
  max-level: -1
```

> 想同时保留「xxx / yyy 经验」的数字条，把 `display.mode` 改成 `ACTIONBAR` 即可，两者不冲突。

---

## 2. 为什么 1.8~1.12 能显示超过 32767 的等级

很多人以为原版等级上限是 32767，**那个限制是 1.7 的**（协议里等级用 short 写）。1.8 之后：

* `PacketPlayOutExperience` 用 **VarInt** 传等级，`EntityPlayer.experienceLevel` 是 `int`；
* 客户端 `GuiIngame` 只是把等级数字当字符串画出来，没有做任何上限判断；
* 经验条填充比例来自 `experience` 这个 **0~1 的 float**，与服务端怎么算经验完全无关。

所以**「显示」从来不是问题**，真正会炸的是原版自己那套经验数学：

| 隐患 | 说明 | 本插件的处理 |
| --- | --- | --- |
| `experienceTotal` 是 `int` | 约 21 亿经验后溢出成负数 | 每 tick 钉死为 0，经验只存在插件里 |
| 原版升级公式会溢出 | 等级很高时 `xpBarCap()` 等计算失真 | 不用原版公式，等级/进度直接由插件写入 |
| 死亡掉落 `等级 × 7` 经验球 | 10 万级死亡会瞬间刷出上百个经验球 | `zero-death-drop` 清零 |
| 附魔台会扣等级 | 扣完下一 tick 就被同步回来（等于免费附魔） | `enchant-cost: true` 改为扣自定义等级 |

结论：`MIRROR` 模式把「原版经验条」当成一个纯显示器用，等级数字和进度条都由插件写，原版那套数学全部绕开。

### 2.1 那本插件自己的硬上限在哪？（999 万级算不算问题）

**不算。** 999 万（9,990,000）只占理论容量的 0.47%：

| 环节 | 实际上限 | 999 万级时的情况 |
| --- | --- | --- |
| 等级存储 `PlayerData.level` | **2,147,483,647**（`int`） | 占 0.47% |
| 单级所需经验 / 累计经验 | **9.22×10¹⁸**（`long`） | 线性累计约 4.99×10¹⁴，占 0.005% |
| 原版协议传等级 | VarInt（`int`） | 无 32767 限制 |
| 经验条画等级数字 | 客户端画字符串，条宽 182px | `9990000` 七位数约 42px，放得下 |
| 单次经验换算 | 线性曲线走**二分（O(log n)）** | 一次给满 999 万经验耗时 **0 ms** |

> 注：累计经验公式用 `double` 计算，在 9×10¹⁵（约 1.3 亿级以内）都是精确整数；再往上属于理论区间，剩余经验可能有微小误差。

#### 症状对照表

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| 设到某个值就上不去（例如 `/ul set 10000000` 结果还是 9,999,999） | **`max-level` 就写成了那个值**。注意 999 万 = 9,990,000，而 9,999,999 是「999.9999 万」，不是 1000 万 | 改成 `max-level: -1`，或写成你真正的目标上限（如 `10000000`） |
| 等级数字在 N 和 N+1 之间反复横跳，停不下来 | 满级时经验条被写成 `1.0`，命中原版 `giveExp` 的 `while (exp >= 1.0F)` 升级判定；而经验球是**无条件**调用 `giveExp`，所以每捡一颗球就被原版「升一级」，下一 tick 又被同步回来 | 已修复：经验条封顶 0.9999，且满级时直接拦掉原版经验 |
| 一次 `/ul set` 到很高的等级时服务器卡住好几秒 | 逐级触发 `UnlimitedLevelUpEvent`，几十万次事件会把主线程堵死 | 已修复：单次变化超过 100 级时只发最后一个升级事件 |

推荐配置：

```yaml
leveling:
  base-exp: 100
  exp-increment: 10
  exp-multiplier: 1.0
  max-level: 9990000     # 不写 -1 也没问题，写死一个上限反而能防止数值溢出到奇怪的地方
```

> **已修复的一个坑**：旧版本 `advance()` 是逐级循环，内层有「单次最多升 100 万级」的保险丝。
> 也就是说一次给够 999 万级的经验，会停在 100 万级，看起来就像「等级上限只有 100 万」。
> 现在线性曲线改成用「累计经验公式 + 二分」直接求解，这个伪上限已经不存在了
> （指数曲线仍然走循环，但指数曲线本来就升不了几级，不会触发）。

真正需要留意的是**付出曲线**而不是等级上限：`base-exp: 100` + 每级 +10 时，练到 999 万级需要约 4.99×10¹⁴ 经验。
想让它「练得到」，把 `base-exp` / `exp-increment` 调小，或者干脆用 `/ul setexp` 给。

---

## 3. 属性插件的经验加成怎么才能吃到

Bukkit 里能改写经验数量的入口只有两个：

1. `EntityDeathEvent#setDroppedExp()` —— 改怪物掉落的经验球面额；
2. `PlayerExpChangeEvent#setAmount()` —— 改玩家实际获得的那一份（捡球、经验瓶、`giveExp()` 都会走这里）。

两者的加成最终都会体现在 `PlayerExpChangeEvent` 的 `amount` 上。所以关键在于**我们用哪个优先级去读这个 `amount`**：

| 做法 | 后果 |
| --- | --- |
| 在 `HIGHEST`/`NORMAL` 读，并且 `setAmount(0)` | 之后才执行的插件改的是 0，加成丢失 |
| 在 `MONITOR` 读，但 `setAmount(0)`（INTERCEPT） | 优先级 ≥ 我们的插件能生效，注册在我们之后的 MONITOR 监听器会被吃掉 |
| 在 `MONITOR` 读，**不改 amount**（PASSTHROUGH） | ✅ 所有插件的加成都已经算进 `amount`，我们读到的就是最终值 |

`PASSTHROUGH` 的具体流程：

```
玩家捡球 → 原版/属性插件修改 amount → 我们在 MONITOR 读最终 amount
        → 按 xp-gain-multiplier 换算后写入自定义经验
        → 下一 tick 把原版等级/经验条同步成插件自己的数值（原版多涨的那点被覆盖掉，不会重复计算）
```

> 一个小提醒：`PASSTHROUGH` 下，等级很低的玩家捡到经验球时，原版可能先自己升 1 级（因为 0 级的升级门槛只有 7 点），
> 客户端会有 **1 tick（约 50ms）** 的等级闪动，随后被同步回来。想要完全没有闪动就改用 `INTERCEPT`，
> 代价是注册在 MONITOR 之后的加成插件会被吃掉。

> **1.8.8 的实测细节**：`PlayerExpChangeEvent` 是在 `EntityExperienceOrb`（经验球）里触发的，
> 而且触发后是**无条件**调用 `EntityHuman.giveExp(amount)`（没有 `amount <= 0` 的提前返回）。
> 这对本插件有两个含义：
> 1. `setAmount(0)` 确实能拦住经验球收益 ✅；
> 2. 但**其它插件如果直接调用 `player.giveExp(int)`，在 1.8.8 上不经过任何事件**，
>    这部分经验本插件捕获不到，会被同步覆盖掉（不会重复计算，但也不会转成自定义经验）。
>    这类插件建议改用经验球，或走本插件的 API。

另外关于 AttributePlus：2.x 的属性表里**并没有内置「经验加成」**（[属性列表](https://ersha.gitbook.io/attributeplus/ji-chu-jiao-cheng/shu-xing-jie-shao-bu-fen-shuo-ming.md) 只有伤害/防御/几率类），
这类加成一般来自 [AttributeExtension](https://archives.mcbbs.co/read.php?tid=1076846) 扩展、3.x 或别的经济/等级插件；
而 ItemLoreStats 是有 EXP 属性的。不管来源是什么，只要它最终改的是上面那两个入口，`PASSTHROUGH` 都能吃到。

---

## 4. 实现原理

### 4.1 数据

每个玩家的等级（`int`）与经验（`long`）保存在 `plugins/UnlimitedLevels/players.yml`，
等级上限由 `leveling.max-level` 决定（`-1` = 无限），升级曲线由 `base-exp` / `exp-multiplier` 决定。

### 4.2 经验条接管

| 时机 | HIDDEN | MIRROR |
| --- | --- | --- |
| 进服 / 重生 / 换世界 | `setLevel(0)` + `setExp(0)` | 写入自定义等级与进度 |
| 捡经验球 / 经验瓶 | 读走 amount，按配置决定是否清零 | 同左，然后同步回来 |
| 其它来源改了原版等级 | 下一 tick 压回 0 | 下一 tick 同步回自定义等级 |
| 兜底校正 | 每 `enforce-interval-ticks`（默认 20 = 1 秒）全量校正 | 同左 |
| 原版 `/xp` | 默认拦截（`unlimitedlevels.bypass` 可绕过） | 同左 |

### 4.3 跨版本显示

1.8.8 ~ 1.12.2 的 NMS 包名（`v1_8_R3` ~ `v1_12_R1`）和 `PacketPlayOutChat` 构造器都不一样，
ActionBar 用**纯反射**处理，编译期只依赖 1.8.8 的 API：

* 1.8 ~ 1.11：`PacketPlayOutChat(IChatBaseComponent, byte)`，`byte = 2`；
* 1.12：`PacketPlayOutChat(IChatBaseComponent, ChatMessageType)`，取 `ChatMessageType.GAME_INFO`；
* 再兜底 `(IChatBaseComponent, boolean)`；
* 全部失败则降级成普通聊天栏消息，**不会报错也不会崩服**。

`MIRROR` 模式只用 Bukkit 原生 API（`setLevel` / `setExp`），天然跨版本。

---

## 5. 编译

需要 **JDK 8** 与 **Maven**：

```bash
cd UnlimitedLevels
mvn clean package
```

产物：`target/UnlimitedLevels-1.0.0.jar`（无第三方依赖；PlaceholderAPI 是 `provided`，不会被打进 jar）。

编译期依赖：

| 依赖 | 作用域 | 说明 |
| --- | --- | --- |
| `org.spigotmc:spigot-api:1.8.8-R0.1-SNAPSHOT` | provided | 用 1.8.8 API 编译，1.8.8 ~ 1.12.2 都能跑 |
| `me.clip:placeholderapi:2.11.6` | provided | 只用于编译占位符扩展，运行时有就生效 |

> 仓库需要能访问 `hub.spigotmc.org` 与 `repo.extendedclip.com`。
> 实测编译/运行用的是 PlaceholderAPI **2.9.2**（插件只用到 `getIdentifier/getAuthor/getVersion/onRequest/persist/register`
> 这些 2.9 ~ 2.11 都存在的稳定方法），所以这两个版本区间都能正常工作。

> 首次编译会从 `hub.spigotmc.org` 拉取 `spigot-api:1.8.8-R0.1-SNAPSHOT`。

---

## 6. 安装

1. 把 jar 放进服务端 `plugins/` 目录；
2. 重启服务端；
3. 编辑 `plugins/UnlimitedLevels/config.yml` 后执行 `/ul reload`（`bar-mode` / `xp-flow` 修改后建议 `reload` 一次即可生效）。

首次启动会自动生成 `config.yml`（UTF-8）与 `players.yml`。

---

## 7. 命令与权限

主命令 `/ul`（别名 `unlimitedlevels`、`ulevel`、`ulevels`）。

| 命令 | 说明 | 权限 |
| --- | --- | --- |
| `/ul info [玩家]` | 查看等级与经验（离线玩家也可查） | `unlimitedlevels.use` / `admin` |
| `/ul set <玩家> <等级>` | 设置等级（经验清零） | `unlimitedlevels.admin` |
| `/ul add <玩家> <等级>` | 增加等级 | `unlimitedlevels.admin` |
| `/ul take <玩家> <等级>` | 扣除等级 | `unlimitedlevels.admin` |
| `/ul setexp <玩家> <经验>` | 设置当前等级的经验（超出自动折算升级） | `unlimitedlevels.admin` |
| `/ul addexp <玩家> <经验>` | 增加经验（自动连续升级） | `unlimitedlevels.admin` |
| `/ul reset <玩家>` | 重置等级与经验 | `unlimitedlevels.admin` |
| `/ul bar <玩家> <on\|off>` | 开关本插件对该玩家经验条的接管 | `unlimitedlevels.admin` |
| `/ul save` | 立即保存玩家数据 | `unlimitedlevels.admin` |
| `/ul reload` | 热重载配置 | `unlimitedlevels.admin` |

| 权限 | 默认 | 说明 |
| --- | --- | --- |
| `unlimitedlevels.admin` | OP | 全部管理命令 |
| `unlimitedlevels.use` | 所有人 | 查看自己的等级 |
| `unlimitedlevels.bypass` | OP | 本插件不接管其经验条，`/xp` 也不拦截（调试用） |

---

## 8. 配置说明

```yaml
leveling:
  base-exp: 100          # 0 级升 1 级所需经验
  exp-increment: 0       # 每升一级，所需经验额外增加的固定值（线性）
  exp-multiplier: 1.08   # 每级需求的乘法倍率（指数），1.0 = 不额外乘
  max-level: -1          # -1 = 无上限
  max-exp-per-level: 0   # 单级需求上限，0 = 不限制
  xp-gain-multiplier: 1.0# 经验球换算倍率
  level-up-sound: true
```

**公式**：`第 n 级升到 n+1 级所需经验 = (base-exp + exp-increment × n) × exp-multiplier ^ n`

| 目标 | 配置 | 效果 |
| --- | --- | --- |
| **每级要的经验 +10** | `base-exp: 100`、`exp-increment: 10`、`exp-multiplier: 1.0` | 100、110、120、130… |
| 每级固定值 | `base-exp: 100`、`exp-increment: 0`、`exp-multiplier: 1.0` | 100、100、100… |
| 想看「几万级、几十万级」 | 同上（线性），`base-exp` 调小 | 1 亿经验 = 100 万级 |
| 想要养成曲线 | `exp-multiplier: 1.02 ~ 1.10` | 等级越高越难；1.08 时 1 亿经验约到 146 级 |
| 线性 + 指数叠加 | `exp-increment: 10`、`exp-multiplier: 1.1` | 100、121、145、175… |

> 指数模式下等级涨得慢是**数学结果**：倍率大于 1 时，即使给满 `Long.MAX_VALUE` 经验，1.08 倍率也只能到 500 多级。
> 想要大数字就把倍率调到 1.0 ~ 1.02。

```yaml
vanilla:
  manage-exp-bar: true          # 是否接管经验条（单个玩家可用 /ul bar 关掉）
  bar-mode: HIDDEN              # HIDDEN = 空槽 + ActionBar；MIRROR = 原版经验条显示真实等级
  xp-flow: INTERCEPT            # INTERCEPT = 读走后清零；PASSTHROUGH = 放行后再读（属性插件兼容）
  zero-death-drop: true         # MIRROR 下清掉死亡掉落的经验球
  enchant-cost: false           # MIRROR 下是否按自定义等级扣附魔等级
  enforce-interval-ticks: 20    # 兜底校正间隔
  block-vanilla-xp-command: true# 拦截 /xp
  resource-pack: ""             # 可选资源包（HIDDEN 模式下可用来彻底藏掉空槽）
display:
  mode: ACTIONBAR               # ACTIONBAR / SCOREBOARD / BOTH / NONE（MIRROR 时常用 NONE）
  interval-ticks: 10
  group-digits: true            # 1,234,567
```

显示格式支持：`%player%` `%level%` `%exp%` `%required%` `%percent%` `%bar%` `%max-level%`。

---

## 9. 给其它插件用：占位符 / Java API

### 9.1 PlaceholderAPI（装了才生效，无需配置）

只要服务端装了 PlaceholderAPI，本插件启用时会自动注册扩展（`plugin.yml` 里已声明 `softdepend: [PlaceholderAPI]` 保证加载顺序）。
**两个前缀都能用**：`%ul_xxx%` 和 `%unlimitedlevels_xxx%`。

| 占位符 | 含义 | 示例输出 |
| --- | --- | --- |
| `%ul_level%` | 等级 | `100000` |
| `%ul_exp%` | 当前等级内的经验（带千位分隔符） | `1,234` |
| `%ul_exp_raw%` | 同上，不带分隔符 | `1234` |
| `%ul_required%` | 升到下一级需要的经验（满级为 `MAX`） | `500` |
| `%ul_remaining%` | 还差多少经验升级 | `128` |
| `%ul_percent%` | 当前等级进度百分比 0-100 | `73` |
| `%ul_bar%` | 彩色进度条（长度/颜色由 `display.bar` 控制） | `§a§7▮▮▮▯▯` |
| `%ul_max_level%` | 等级上限，无上限时为 `MAX` | `MAX` |
| `%ul_player%` | 数据里记录的玩家名 | `Steve` |

别名：`%ul_lvl%`、`%ul_progress%`、`%ul_need%`、`%ul_left%`、`%ul_name%` 等价。

* 在线玩家取实时数据，离线玩家读 `players.yml` 缓存；查不到数据时返回空串（不会在聊天里露出 `%ul_level%` 原文）。
* 未知参数（如 `%ul_abc%`）返回 null，PlaceholderAPI 会原样保留，方便你发现拼写错误。
* **没装 PlaceholderAPI 时，占位符相关代码根本不会加载**，插件照常运行，不需要改配置。

使用示例：

```yaml
# 计分板 / Tab / 全息插件里
- "等级: %ul_level%"
- "经验: %ul_exp% / %ul_required%"
- "%ul_bar%"
```

```yaml
# 聊天格式插件里
formats:
  default: "&7[&6%ul_level%&7级] &f{player}&7: {message}"
```

### 9.2 事件

`com.unlimitedlevels.api` 下有两个事件：

* `UnlimitedLevelChangeEvent` —— 等级/经验即将变化，**可取消**，含 `getReason()`（`exp`/`set`/`take`/`reset`…）；
* `UnlimitedLevelUpEvent` —— 升了一级，用于发奖。

```java
@EventHandler
public void onLevelUp(UnlimitedLevelUpEvent event) {
    event.getPlayer().sendMessage("恭喜升到 " + event.getNewLevel() + " 级");
}
```

### 9.3 静态 API（不想依赖 PlaceholderAPI 时）

```java
int level   = UnlimitedLevelsAPI.getLevel(player);
long exp    = UnlimitedLevelsAPI.getExp(player);
long need   = UnlimitedLevelsAPI.getRequiredExp(player);
int percent = UnlimitedLevelsAPI.getPercent(player);

UnlimitedLevelsAPI.addExp(player, 500);   // 会自动连续升级并触发事件
UnlimitedLevelsAPI.setLevel(player, 80);

if (UnlimitedLevelsAPI.isAvailable()) { ... }   // 插件没装/没启用时所有方法安全返回 0
```

---

## 10. 已知限制

1. `MIRROR` 模式下原版等级是真实等级，所以**附魔台扣的等级**会被同步回来；不想免费附魔就开 `enchant-cost: true`。
2. `MIRROR` + `PASSTHROUGH` 时，低等级玩家捡经验球可能出现 **1 tick 的原版等级闪动**（约 50ms）。
3. **侧边栏模式每行最多 16 + 16 个字符**（1.8 ~ 1.12 的队伍前缀/后缀限制），超长会被截断；ActionBar 没有这个限制。
4. **修改等级需要玩家在线**（要触发事件、刷新显示）；`/ul info` 支持离线查询。
5. 数据保存在 `players.yml`，默认每 5 分钟 + 玩家退出 + 关服时保存。
6. `HIDDEN` 模式下原版经验条只能变成**空槽**，无法用插件彻底移除；要完全隐藏请配合 `resource-pack`。

---

## 11. 本项目已做的验证

| 验证项 | 方式 | 结果 |
| --- | --- | --- |
| 编译 | `mvn clean package`（JDK 8，spigot-api 1.8.8） | ✅ BUILD SUCCESS，Java 8 字节码 |
| 真实服务端加载（HIDDEN） | Spigot 1.8.8 启动加载 | ✅ 无异常、无警告 |
| 真实服务端加载（MIRROR + PASSTHROUGH） | 同上，预置 MIRROR 配置 | ✅ 日志输出 `经验条: MIRROR \| 经验来源: PASSTHROUGH` |
| 命令实测 | RCON 执行 `/ul reload`、`/ul info`、`/ul set`、`/ul help` | ✅ 中文与颜色代码全部正确 |
| NMS 反射链 | 对真实 `spigot-1.8.8.jar` 校验 `PacketPlayOutChat(IChatBaseComponent, byte)`、`EntityPlayer.playerConnection`、`Connection.sendPacket`、`CraftPlayer.getHandle` | ✅ REFLECT CHECK PASSED |
| 逻辑与公式 | `verify/LogicCheck.java`（62 项断言） | ✅ ALL CHECKS PASSED |
| 999 万级 | 一次给满 999 万级经验；上限夹取；差 1 点经验停在前一级 | ✅ 直达 9990000，耗时 0 ms |
| MIRROR 写入 | 用动态代理伪造 `Player`，断言等级 100000 / 进度 0.75 / total 归零被正确写入 | ✅ 通过 |
| 中文配置编码 | 系统默认编码为 GBK 的 Windows 上启动 | ✅ 无 `misread config.yml` 警告 |
| **占位符注册** | Spigot 1.8.8 + PlaceholderAPI 2.9.2，`papi list` | ✅ `[unlimitedlevels, ul]` 两个标识符均注册 |
| **占位符解析** | 用一个探针插件调用 `PlaceholderAPI.setPlaceholders(offlinePlayer, "%ul_level%")` | ✅ `100000` / `75` / `MAX` / 颜色进度条全部正确，未知参数原样保留 |

> 过程中修复的真实缺陷：① GBK 系统下 jar 内 `config.yml` 默认值被误读（`awareness: [!@UTF8]` + 显式 UTF-8 读取）；
> ② 侧边栏后缀拼颜色代码后超出 16 字符被截断；③ 命令参数校验顺序导致打印两条报错；
> ④ `PlayerExpChangeEvent` 在 HIGHEST 清零会吃掉后置优先级的经验加成（改为 MONITOR + PASSTHROUGH）；
> ⑤ 线性曲线逐级循环 + 100 万级保险丝导致「单次给满 999 万级经验只升到 100 万级」的伪上限（改为累计公式 + 二分，O(log n)）；
> ⑥ 满级时经验条被写成 `1.0`，命中原版 `addExperience` 的 `exp >= 1.0F` 判定，导致捡经验球时等级在 N / N+1 之间反复横跳（封顶 0.9999 + 满级拦截原版经验）；
> ⑦ `/ul set` 到高等级时逐级触发升级事件，几十万次事件把主线程卡死（超过 100 级只发最后一个事件）。

复跑逻辑校验：

```bash
javac -encoding UTF-8 -cp "target/classes;<spigot-api.jar>;<snakeyaml.jar>;<guava.jar>" -d out verify/LogicCheck.java
java -cp "out;target/classes;<spigot-api.jar>;<snakeyaml.jar>;<guava.jar>" com.unlimitedlevels.display.LogicCheck src/main/resources/config.yml
```

---

## 12. 目录结构

```
UnlimitedLevels/
├── pom.xml
├── verify/LogicCheck.java              # 离线逻辑校验（不打包）
└── src/main/
    ├── resources/
    │   ├── plugin.yml                  # 含 awareness: [!@UTF8]
    │   └── config.yml                  # 全中文注释配置
    └── java/com/unlimitedlevels/
        ├── UnlimitedLevelsPlugin.java  # 主类 / UTF-8 配置加载 / 自动保存 / 占位符注册
        ├── api/                        # 两个事件 + UnlimitedLevelsAPI 静态门面
        ├── command/                    # /ul 命令 + Tab 补全
        ├── config/Settings.java        # 配置（支持热重载，含 bar-mode / xp-flow）
        ├── data/                       # PlayerData / DataStore
        ├── display/                    # DisplayManager（HIDDEN/MIRROR 同步）/ ScoreboardDisplay
        ├── hook/PlaceholderHook.java   # PlaceholderAPI 扩展（%ul_xxx%）
        ├── level/LevelManager.java     # 等级经验核心逻辑
        ├── listener/PlayerListener.java# 原版经验拦截 / 死亡掉落 / 附魔扣费
        └── util/                       # ActionBar（反射）/ Messages
```
