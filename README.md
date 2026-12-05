# Space-Time Rewind（时空回溯）

[![Minecraft](https://img.shields.io/badge/Minecraft-1.20.1-62b47a.svg)](https://www.minecraft.net/)
[![Fabric](https://img.shields.io/badge/Fabric-0.15.0%2B-dbd0b4.svg)](https://fabricmc.net/)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Build](https://github.com/lwhhan/Space-Time-Rewind/actions/workflows/build.yml/badge.svg)](https://github.com/lwhhan/Space-Time-Rewind/actions/workflows/build.yml)

Minecraft **1.20.1 / Fabric 双端模组**：持续记录玩家周围 **3×3 共 9 个区块**内由生物造成的方块破坏，默认保留 **60 秒**，在聊天框弹出可点击的“点击回退”，点一下就把该区块恢复成破坏前的样子——**连箱子、熔炉里的物品和炸出来的掉落物一起恢复**。

典型场景：苦力怕在你家旁边炸了一个坑，箱子被炸开、东西撒了一地，聊天框出现提示，点一下坑填回去、箱子里的东西也回来了、地上的掉落物被清掉。

---

## 一、环境要求

| 项目 | 版本 |
| --- | --- |
| Minecraft | 1.20.1 |
| Fabric Loader | ≥ 0.15.0 |
| Fabric API | 0.92.x+1.20.1（客户端和服务端都必须装） |
| Java | 17 |
| 运行端 | **双端**（`environment = "*"`），客户端和服务端都要放这个模组 |

---

## 二、功能

1. **自动检测**：拦截世界的方块更新，只挑出“原来有方块、现在变成空气或被替换”的破坏类变化。
2. **生物判定**：变化点周围 `creatureRadius`（默认 24 格）内存在生物（`MobEntity`）才记录，过滤掉区块加载、服务器同步等噪声。
3. **9 区块范围**：以玩家所在区块为中心，`chunkRadius = 1` 即 3×3 = 9 个区块；改成 2 就是 5×5 = 25 个。
4. **60 秒窗口**：超过 `retentionSeconds` 的记录自动丢弃，只保留最近 60 秒。
5. **聊天提示 + 一键回退**：
   ```
   [时空回溯] 检测到方块被破坏 27 块（区块(12, -3) 方块(195, 64, -45)）  [点击回退]
   ```
   提示里带一个具体方块坐标，方便直接跑过去看现场。一次爆炸常常同时波及 2~4 个区块，服务端会把同一批破坏合并成**一条**提示发过来，聊天框只弹一次（多区块时显示「3 个区块，首个方块(...)」）；点击绿色 `[点击回退]` 执行 `/strewind undo-multi <区块key列表>`，把涉及的区块一起恢复，结果也合并成一条汇总。
6. **容器内容恢复**：箱子、熔炉、漏斗、发射器等任何实现了 `Inventory` 的方块实体，在方块被破坏前会抓一份 NBT 快照，回退时连物品带槽位一起还原。
7. **掉落物清理**：回退时把该区块里因破坏产生的掉落物实体一并清除，避免“方块回来了、东西还在地上”的重复刷物品。
8. **进世界自检**：加入世界 2 秒后自动检查服务端有没有装本模组，聊天框给出明确提示；服务端没装时，之后检测到生物破坏也不再弹回退提示（见第七节）。
9. **配置热重载**：改完 `config/spacetime_rewind.json`，游戏内 `/strewind reload` 立即生效，不用重启。
10. **不误伤玩家操作**：玩家自己挖的方块在服务端通过 `PlayerBlockBreakEvents.BEFORE` 提前登记，`setBlockState` 时直接跳过——**站在苦力怕旁边挖方块也不会被当成苦力怕破坏**；客户端另有 `ClientPlayerInteractionManager#breakBlock` 标记，用于本地降级模式。
11. **内存保护**：单区块记录上限 `maxRecordsPerChunk`（默认 4000 条），超出后从最早的记录开始丢弃。
12. **性能**：生物位置按 `creatureScanIntervalTicks`（默认 10 tick = 0.5 秒）缓存一份坐标快照，一次爆炸里上百个方块变化不再各自遍历一遍实体列表；掉落物扫描改成一个大 Box 覆盖整个 3×3 区域，而不是逐区块查 9 次。

---

## 三、安装

### 单人游戏
1. 安装 Fabric Loader 0.15.0+ 和 Fabric API（1.20.1 对应版本）。
2. 把 `spacetime-rewind-1.0.6.jar` 放进 `.minecraft/mods/`。
3. 启动游戏，首次进入世界会在 `.minecraft/config/spacetime_rewind.json` 生成默认配置。

单人游戏的内置服务端会自动加载本模组的服务端部分，**开箱即用，不需要额外配置**。

### 多人服务器
1. **服务端**：把同一个 jar 放进服务器的 `mods/`，同时服务端也要装 Fabric API。
2. **客户端**：每个想用回退功能的玩家，本地 `mods/` 里也放同一个 jar + Fabric API。
3. 服务端首次启动会生成 `config/spacetime_rewind.json`，服务端那份配置决定**记录什么、保留多久**；客户端那份配置决定**提示怎么显示**。

> 服务端没装模组也能进服，但无法真正回退：进世界时会红字提示一次，之后检测到生物破坏也不再弹回退提示。

---

## 四、配置

文件位置：`.minecraft/config/spacetime_rewind.json`（服务端是服务器根目录下的 `config/spacetime_rewind.json`）。仓库内 `config-example.json` 是同样内容的示例。

```json
{
  "retentionSeconds": 60,
  "checkIntervalTicks": 10,
  "chunkRadius": 1,
  "creatureRadius": 24.0,
  "creatureScanIntervalTicks": 10,
  "chatNotify": true,
  "joinNotify": true,
  "notifyCooldownSeconds": 3,
  "maxRecordsPerChunk": 4000,
  "restoreBlockEntity": true,
  "removeDroppedItemsOnUndo": true,
  "scanDroppedItems": true,
  "debugLog": false
}
```

| 配置项 | 默认 | 范围 | 生效端 | 说明 |
| --- | --- | --- | --- | --- |
| `retentionSeconds` | 60 | 5–600 | 双端 | 记录保留秒数，也就是可回退的时间窗口 |
| `checkIntervalTicks` | 10 | 1–200 | 双端 | 每隔多少 tick 处理一次检测队列（20 tick = 1 秒），越大越省性能、提示越延迟 |
| `chunkRadius` | 1 | 0–4 | 双端 | 检测半径，1 = 3×3 = 9 个区块，2 = 5×5 = 25 个 |
| `creatureRadius` | 24.0 | 4–64 | 双端 | 变化点周围多少格内有生物才判定为“生物破坏” |
| `creatureScanIntervalTicks` | 10 | 1–100 | 服务端 | 生物位置缓存的刷新间隔，越大越省性能、判定越滞后（10 tick = 0.5 秒） |
| `chatNotify` | true | — | 客户端 | 是否在聊天框弹“方块被破坏”提示 |
| `joinNotify` | true | — | 客户端 | 加入世界时是否提示当前服务端能否真正回退 |
| `notifyCooldownSeconds` | 3 | 0–60 | 双端 | 同一区块两次提示的最短间隔，防止刷屏 |
| `maxRecordsPerChunk` | 4000 | 100–20000 | 双端 | 单区块记录上限，防止大规模爆炸撑爆内存 |
| `restoreBlockEntity` | true | — | 服务端 | 回退时是否恢复箱子/熔炉等容器内的物品 |
| `removeDroppedItemsOnUndo` | true | — | 服务端 | 回退时是否清除该区块的掉落物实体 |
| `scanDroppedItems` | true | — | 服务端 | 是否扫描并记录掉落物（关掉后 `removeDroppedItemsOnUndo` 无效） |
| `debugLog` | false | — | 双端 | 输出调试日志 |

配置超出范围会被自动夹到合法区间，不会因为手改写错导致模组崩溃。

---

## 五、命令

| 命令 | 作用 |
| --- | --- |
| `/strewind undo <区块X> <区块Z>` | 把指定区块恢复到记录中最早的方块状态 |
| `/strewind undo-multi <区块key列表>` | 一次回退多个区块，key 为 `ChunkPos.toLong()`，逗号分隔；聊天框的“点击回退”就是执行它 |
| `/strewind list` | 列出当前有记录的区块及条数 |
| `/strewind status` | 查看当前模式（服务端权威 / 回退不可用）与关键配置 |
| `/strewind reload` | 重新读取配置文件 |
| `/strewind clear` | 清空所有记录（不影响世界方块） |

区块坐标 = 方块坐标 >> 4，例如站在 x=200, z=-50，所在区块是 (12, -4)。

---

## 六、工作原理（技术说明）

```
世界发生方块变化
        │
        ▼
World#setBlockState（Mixin 注入 HEAD，先拿到 oldState）
        │
        ├── instanceof ClientWorld → RewindManager（客户端）
        └── instanceof ServerWorld → ServerRewindManager（服务端）
                    │
                    ▼
        过滤：是否在玩家 9 区块内 / 是否破坏类变化 / 附近 24 格是否有生物
                    │ 是
                    ▼
        破坏前抓容器快照（InventorySnapshot.capture → NbtList）
                    │
                    ▼
        按玩家归属记入 PlayerRewindTracker（每玩家独立）
                    │
                    ├─ 超过 retentionSeconds 自动清理
                    └─ 同一批待通知区块合并成一条 S2C 包 REWIND_NOTICE → 客户端只弹一条提示
                                    │
                                    ▼
                    点击 → C2S 逐区块发 REWIND_REQUEST → 服务端执行回退
                                    │
                                    ▼
        清掉落物 → setBlockState 还原 → 恢复容器物品 → markDirty → 回执 REWIND_RESULT（客户端合并成一条汇总）
```

关键文件：

| 文件 | 职责 |
| --- | --- |
| `SpaceTimeRewind.java` | 通用入口，服务端：注册 C2S 接收、服务端 tick、断线清理 |
| `SpaceTimeRewindClient.java` | 客户端入口，注册 tick、S2C 接收、进世界自检、命令 |
| `net/RewindNetworking.java` | 三个通道 ID + 服务端发包（不引用客户端类，专用服务端安全） |
| `net/ChunkNotice.java` | 一条区块破坏摘要（区块 X/Z + 块数），用于多区块合并通知 |
| `net/ClientRewindNetworking.java` | 客户端收发 + `hasServerSupport()` 判定 |
| `record/RewindManager.java` | 客户端：服务端通知处理、聊天提示、进世界自检（本地降级代码保留但默认关闭） |
| `record/ChunkRewindData.java` | 单区块记录缓冲区 |
| `record/BlockChange.java` | 一条变化记录（坐标 / 旧状态 / 新状态 / 时间 / 是否生物 / 容器快照） |
| `record/InventorySnapshot.java` | 容器内容 NBT 快照与恢复 |
| `server/ServerRewindManager.java` | 服务端权威记录、掉落物扫描、回退请求处理 |
| `server/PlayerRewindTracker.java` | 每个玩家独立的记录、掉落物表、回退逻辑 |
| `config/RewindConfig.java` | JSON 配置读写与范围限制 |
| `mixin/ServerWorldMixin.java` | 拦截 `World#setBlockState`，只对 `ServerWorld` 生效 |
| `mixin/ClientWorldMixin.java` | 拦截 `World#setBlockState`，只对 `ClientWorld` 生效 |
| `mixin/ClientPlayerInteractionManagerMixin.java` | 标记玩家自己挖的方块，避免误判 |

> `ServerWorldMixin` 放在通用 `mixins` 列表而不是 `server` 列表——单人游戏内置服务端的进程环境是 `CLIENT`，放 `server` 列表会导致单人模式不记录。

---

## 七、服务器行为说明（重要）

### 7.1 两种模式

| 场景 | 记录方 | 回退效果 |
| --- | --- | --- |
| 单人游戏 | 内置服务端 | ✅ 真正回滚，容器物品和掉落物一起处理 |
| 多人服，服务端 + 客户端都装 | 服务端 | ✅ 真正回滚，所有玩家都能看到结果 |
| 多人服，只有客户端装 | 不记录 | ❌ 无法回退。进世界时红字说明一次，之后检测到生物破坏也**不弹**“点击回退” |

### 7.2 进世界提示

加入世界 2 秒后（等服务端通道注册完成），聊天框会自动给出提示：

- 服务端装了模组：
  ```
  [时空回溯] 服务端已启用，可回退最近 60 秒内的生物破坏     （绿色）
  ```
- 服务端没装模组：
  ```
  [时空回溯] 当前服务端未安装本模组，无法回退方块。之后检测到生物破坏也不会提示回退。   （红色）
  ```

不想要这个提示，把配置里的 `joinNotify` 改成 `false`。

### 7.3 服务端没装时不再弹回退提示

回退靠的是服务端执行 `ServerWorld#setBlockState`。服务端没装模组时，客户端改方块只会改本机画面，服务器下一次同步立刻覆盖，弹“点击回退”纯属误导。

所以现在的行为是：

- 进世界时红字提示一次“无法回退”；
- 之后即使检测到苦力怕爆炸等生物破坏，**也不记录、不弹任何回退提示**；
- 手动 `/strewind undo` 会直接报错“当前服务端未安装本模组，无法回退方块”；
- `/strewind status` 显示红色“回退不可用”。

> 旧版的客户端本地“假回退”代码仍保留在 `RewindManager`，由常量 `LOCAL_FALLBACK_ENABLED = false` 关闭。真要恢复旧行为，把它改成 `true` 即可。

### 7.4 “每个玩家的区块由自己电脑处理”

服务端的记录按玩家分桶：`PlayerRewindTracker` 每个玩家一份，只记录**以该玩家为中心 9 区块内**、且归属最近的破坏。玩家下线后其记录随之清理，不会无限累积。客户端仍然负责渲染提示、接收点击、发起请求，所以“谁看到、谁点、谁那块恢复”的体验是每个玩家独立的。

### 7.5 权限

回退请求在服务端校验：请求的区块必须在发起者当前位置 `chunkRadius + 2` 范围内，防止伪造坐标远程回滚别人地盘。

---

## 八、注意事项与已知限制

1. **只记录“破坏”，不记录“放置”**：末影人放下的方块不会被记录，回退时也不会被移除。
2. **生物判定是范围判定**：附近 24 格内有任何 `MobEntity` 就会认为可能是生物破坏。如果你和僵尸缠斗时自己挖了方块，理论上可能被误记，所以额外加了玩家挖掘标记来排除。
3. **爆炸量大时**：一次苦力怕爆炸约几十到上百个方块，记录量很小；大规模 TNT 连锁或凋灵破坏会接近 `maxRecordsPerChunk` 上限，超出部分从最早记录开始丢弃。
4. **回退是“恢复到最早状态”**：同一坐标在 60 秒内被破坏多次，回退取的是这段时间里第一次变化前的状态，不是最后一次。
5. **容器快照是破坏瞬间的状态**：如果箱子在爆炸前就已经被玩家搬空，回退恢复的是“被炸掉那一刻”的内容。
6. **掉落物清理是区块级**：回退时会清掉该区块里记录的掉落物，包括爆炸瞬间弹出去又落回本区块的部分；已经被玩家捡走或飘到别的区块的物品不会追回。
7. **不兼容点**：如果其他模组也 Mixin 了 `World#setBlockState` 并改变了调用链，可能影响捕获；光影、优化类模组（Sodium、Iris 等）不影响本模组逻辑。
8. **不要在服务器上用这个模组做“防熊”**：只覆盖生物破坏，玩家手动破坏不会记录。
9. **中文编码**：源码包含中文字符串，构建时 `build.gradle` 已强制 UTF-8；用 IDE 打开出现乱码时把项目编码设为 UTF-8。

---

## 九、编译

需要 JDK 17。

```bash
cd spacetime_rewind
./gradlew build          # Windows 用 gradlew.bat build
```

产物：`build/libs/spacetime-rewind-1.0.6.jar`（同一个 jar 客户端和服务端通用）。

国内网络如果卡在依赖下载，可参考 `gradle/wrapper/gradle-wrapper.properties` 里的腾讯云 Gradle 镜像，并在 `build.gradle` 的 `repositories` 里加阿里云 Maven 镜像。

常见坑：

- Gradle 版本必须 ≥ 8.8（Loom 1.7 要求），本项目用 8.10。
- 项目路径不要带中文，Windows 下 Loom 会映射失败。
- 必须装 Fabric API 才能运行，`fabric.mod.json` 里已声明依赖。

---

## 十、目录结构

```
spacetime_rewind/
├── build.gradle
├── settings.gradle
├── gradle.properties
├── gradlew / gradlew.bat
├── gradle/wrapper/
├── config-example.json
├── LICENSE
├── README.md
├── CHANGELOG.md
├── CONTRIBUTING.md
├── .gitignore / .gitattributes / .editorconfig
├── .github/
│   ├── workflows/
│   │   ├── build.yml                      # push / PR 自动构建
│   │   └── release.yml                    # 推 tag 自动发 Release
│   └── ISSUE_TEMPLATE/
├── artwork/                               # 图标与封面素材
│   ├── mod_icon.png                       # 2048×2048 源图
│   ├── mod_icon_512.png                   # 512×512 上传用
│   ├── icon_128x128.png / icon_32x32.png  # MC百科图标规格
│   ├── cover_modrinth.png                 # Modrinth 封面 16:9
│   └── cover_mcmod.png / cover_mcmod_240x150.png   # MC百科封面
└── src/main/
    ├── java/com/jiudu/spacetime/
    │   ├── SpaceTimeRewind.java              # 通用入口（服务端）
    │   ├── SpaceTimeRewindClient.java        # 客户端入口
    │   ├── config/RewindConfig.java
    │   ├── net/RewindNetworking.java
    │   ├── net/ClientRewindNetworking.java
    │   ├── net/ChunkNotice.java
    │   ├── record/BlockChange.java
    │   ├── record/ChunkRewindData.java
    │   ├── record/InventorySnapshot.java
    │   ├── record/RewindManager.java
    │   ├── server/ServerRewindManager.java
    │   ├── server/PlayerRewindTracker.java
    │   ├── mixin/ServerWorldMixin.java
    │   ├── mixin/ClientWorldMixin.java
    │   └── mixin/ClientPlayerInteractionManagerMixin.java
    └── resources/
        ├── fabric.mod.json
        ├── spacetime_rewind.mixins.json
        └── assets/spacetime_rewind/icon.png
```

---

## 十一、相关链接

- 源码仓库：[github.com/lwhhan/Space-Time-Rewind](https://github.com/lwhhan/Space-Time-Rewind)
- 问题反馈：[Issues](https://github.com/lwhhan/Space-Time-Rewind/issues)
- 变更记录：[CHANGELOG.md](CHANGELOG.md)
- 参与开发：[CONTRIBUTING.md](CONTRIBUTING.md)

### 构建与发版

仓库已配置 GitHub Actions：

- 推送到 `main` / `master` 或提 PR，会自动构建并上传 jar 作为构建产物
- 推送形如 `v1.0.6` 的 tag，会自动构建并创建 Release，jar 作为附件发布

手动发版流程：

```bash
# 1. 改 gradle.properties 里的 mod_version
# 2. 在 CHANGELOG.md 顶部加一节
git add .
git commit -m "chore: 发布 v1.0.6"
git push
git tag v1.0.6
git push origin v1.0.6
```

