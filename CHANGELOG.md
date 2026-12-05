# CHANGELOG

## v1.0.7 — 2026-12-05

### 修复
- **GitHub Actions 构建失败**：`gradle/actions/setup-gradle` 依赖 Actions Cache 提供 Gradle 发行版，缓存服务故障时（日志中大量 `缓存服务响应 400` / `我们的服务目前不可用`）恢复发行版失败，`gradle` 命令不可用，`gradle build` 直接以退出码 1 结束。现改为使用项目自带的 `gradlew`，并在构建前 `chmod +x`（从 Windows 上传会丢失执行权限），不再依赖 Actions 缓存。
- `gradle/wrapper/gradle-wrapper.properties` 的 `distributionUrl` 由腾讯云镜像改为 Gradle 官方源，避免海外 runner 访问国内镜像超时；`networkTimeout` 从 60 秒放宽到 120 秒。
- `actions/setup-java` 由 v4 升级到 v5。

### 变更
- 移除 `org.gradle.parallel=true`，避免 Loom 任务依赖在并行调度下偶发顺序问题。
- `org.gradle.jvmargs` 由 `-Xmx2G` 提升到 `-Xmx3G`，Loom 处理 Minecraft 时 2G 堆容易 OOM。
- 构建产物文件名更新为 `spacetime-rewind-1.0.7.jar`。

## v1.0.6 — 2026-12-05

### 变更
- 补齐 GitHub 仓库工程文件，便于公开托管与自动构建：
  - `.gitattributes`：统一换行符，`gradlew` 保持 LF、`*.bat` 保持 CRLF，二进制文件不参与文本转换。
  - `.editorconfig`：统一 UTF-8 编码与缩进风格。
  - `.github/workflows/build.yml`：push / PR 时用 JDK 17 + Gradle 8.10 自动构建并上传 jar 产物。
  - `.github/workflows/release.yml`：推送 `v*` tag 时自动构建并创建 Release。
  - `.github/ISSUE_TEMPLATE/`：Bug 反馈与功能建议模板。
  - `CONTRIBUTING.md`：构建方式、代码结构、提交规范、发版流程。
- `.gitignore` 补充 IDE、系统文件、运行目录、本地 `config/` 等忽略项。
- `fabric.mod.json` 补全 `contact` 字段（homepage / sources / issues 指向 GitHub 仓库）。
- README 顶部增加版本、许可证与构建状态徽章，修正安装与编译章节里的产物文件名。

## v1.0.5 — 2026-12-05

### 变更
- 替换模组图标：`src/main/resources/assets/spacetime_rewind/icon.png` 改为 128×128 青蓝沙漏 + 逆时针回溯箭头像素图标，原占位图标备份在项目 `artwork/icon-original.png`。
- 新增 `artwork/` 素材目录：`mod_icon.png`（2048×2048 源图）、`mod_icon_512.png`（512×512 上传用）、`cover_mcmod.png`、`cover_modrinth.png`（2816×1584 封面）。

## v1.0.4 — 2026-12-05

### 修复
- **玩家挖方块被误判为生物破坏**：站在苦力怕旁边挖方块时，此前会被记录成“苦力怕破坏”，回退时连玩家自己挖的方块一起还原。现在服务端通过 `PlayerBlockBreakEvents.BEFORE`（在 `setBlockState` 之前触发）登记玩家要挖的坐标，`ServerRewindManager.onBlockChanged` 消费该标记后直接跳过；标记 5 秒后自动清理。

### 变更
- 聊天提示增加一个具体方块坐标，方便定位现场：
  - 单区块：`检测到方块被破坏 27 块（区块(12, -3) 方块(195, 64, -45)）`
  - 多区块：`检测到方块被破坏 87 块（3 个区块，首个方块(195, 64, -45)）`
- `ChunkNotice` 增加 `blockX/blockY/blockZ` 字段，`REWIND_NOTICE` 包体相应扩展；`PlayerRewindTracker` 按区块记录第一个待通知坐标作为样本。

## v1.0.3 — 2026-12-05

### 变更
- **提示合并**：一次爆炸常常同时波及 2~4 个区块，此前按区块各发一条，聊天框瞬间刷屏。现在服务端把同一批待通知区块合并成一条 `REWIND_NOTICE`（携带区块列表），客户端只弹一条提示：
  `[时空回溯] 检测到方块被破坏 87 块（3 个区块）  [点击回退]`
- 新增客户端命令 `/strewind undo-multi <区块key列表>`（逗号分隔），聊天框“点击回退”改走它，一次把涉及的区块全部回退；多个回执在客户端合并成一条汇总。
- 新增 `net/ChunkNotice` 记录类型承载区块摘要。
- 新增配置项 `creatureScanIntervalTicks`（默认 10，范围 1–100）。

### 性能
- 服务端生物判定改为**坐标快照**：每 `creatureScanIntervalTicks` 遍历一次实体列表，`isCreatureNearby` 只做距离比较。此前一次爆炸的上百个方块变化各自调用 `world.getOtherEntities`，是主要卡顿源。
- 掉落物扫描由“逐区块查 9 次”改为“一个大 Box 覆盖整个 3×3 区域查 1 次”。
- 缓存未建立（刚启动/刚切维度）时仍退回实时查询，不影响判定正确性。

## v1.0.2 — 2026-12-04

### 变更
- 许可证署名改为 `lwhhan`（MIT 协议不变），`fabric.mod.json` 的 `authors` 同步更新。

## v1.0.1 — 2026-12-03

### 变更
- 服务端未安装本模组时，客户端**不再做本地记录**，也**不再弹“点击回退”提示**：本机画面回退会被服务器立刻覆盖，弹提示只会误导。
- 该场景下只保留进世界时的一次红字提示：“当前服务端未安装本模组，无法真正回退方块”。
- `/strewind undo` 在无服务端支持时直接报错；`/strewind status` 显示红色“回退不可用”；`/strewind list` 提示记录由服务端维护。
- `RewindManager.requestUndo` 返回值由 `void` 改为 `boolean`，命令层据此给出准确反馈。
- 旧版本地降级代码保留，由常量 `LOCAL_FALLBACK_ENABLED = false` 关闭，改 `true` 可恢复。

### 修复
- 服务端发 `REWIND_NOTICE` / `REWIND_RESULT` 前先检查 `ServerPlayNetworking.canSend`，避免客户端没装模组时 send 抛异常。
- `notifyChunk` 现在真正遵循 `chatNotify` 配置（此前服务端通知会绕过该开关）。
- 清理 `RewindManager` 中已无引用的 `dataView()` / `totalRecords()`，`/strewind clear` 文案改为“清空客户端本地缓存”。

## v1.0.0 — 2026-12-03

### 新增
- 双端支持：`environment = "*"`，客户端与服务端共用同一个 jar。
- 服务端权威记录：`ServerWorldMixin` 拦截 `World#setBlockState`，按玩家分桶记录（`PlayerRewindTracker`）。
- 容器内容恢复：`InventorySnapshot` 对实现 `Inventory` 的方块实体做 NBT 快照，回退时连槽位一起还原（箱子、熔炉、漏斗、发射器等）。
- 掉落物清理：服务端每 20 tick 扫描玩家 9 区块内的 `ItemEntity`，回退时清除记录的掉落物。
- 网络层：`RewindNetworking`（common，S2C 发包）+ `ClientRewindNetworking`（客户端，C2S 请求 / `hasServerSupport()`）。
- 进世界自检：加入世界 2 秒后判断服务端是否装了本模组，聊天框红/绿字提示能否真正回退。
- 新配置项：`joinNotify`、`restoreBlockEntity`、`removeDroppedItemsOnUndo`、`scanDroppedItems`。
- 回退请求服务端校验：目标区块必须在请求者 `chunkRadius + 2` 范围内。

### 修复
- `ServerWorldMixin` 从 mixins.json 的 `server` 列表移到通用 `mixins` 列表——单人游戏内置服务端进程环境为 `CLIENT`，放 `server` 列表会导致单人模式完全不记录。
- `RewindNetworking` 拆分，避免专用服务端加载时解析 `ClientPlayNetworking` 触发 `NoClassDefFoundError`。

### 说明
- 源码交付，未编译（按用户要求）。
- 客户端降级模式保留：服务端没装模组时仍能本地记录，但回退只影响本机画面，容器与掉落物无法恢复。
