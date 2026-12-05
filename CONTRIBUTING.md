# 参与开发

这个模组是个人项目，欢迎提 Issue 和 PR。

## 构建

需要 JDK 17。

```bash
./gradlew build          # Windows 用 gradlew.bat build
```

产物在 `build/libs/`，同一个 jar 客户端和服务端通用。

国内网络下载依赖慢的话，`gradle/wrapper/gradle-wrapper.properties` 里已经配了腾讯云 Gradle 镜像；Maven 依赖可以在 `build.gradle` 的 `repositories` 里加阿里云镜像：

```groovy
maven { url 'https://maven.aliyun.com/repository/public' }
maven { url 'https://maven.aliyun.com/repository/gradle-plugin' }
```

常见坑：

- Gradle 版本必须 ≥ 8.8（Loom 1.7 要求），本项目用 8.10
- 项目路径不要带中文，Windows 下 Loom 会映射失败
- 源码含中文字符串，IDE 项目编码必须设为 UTF-8

## 代码结构

| 目录 | 职责 |
| --- | --- |
| `SpaceTimeRewind.java` | 通用入口，注册服务端事件与 C2S 接收 |
| `SpaceTimeRewindClient.java` | 客户端入口，注册 S2C 接收、tick、命令 |
| `config/` | JSON 配置读写与范围夹取 |
| `mixin/` | 拦截 `World#setBlockState`、玩家破坏事件 |
| `net/` | 网络通道与包体编解码 |
| `record/` | 单条变化记录、区块缓冲区、容器快照、客户端提示逻辑 |
| `server/` | 服务端权威记录、按玩家分桶、回退执行 |

改动前建议先读 README 第六节（工作原理）和第七节（服务器行为说明），里面写清了几个容易踩的设计取舍，比如 `ServerWorldMixin` 为什么必须放在通用 mixins 列表里。

## 提交规范

提交信息用 `<类型>: <简述>` 的形式：

```
fix: 玩家在苦力怕旁挖方块被误判为生物破坏
feat: 聊天提示里追加具体方块坐标
perf: 生物位置改为 tick 级缓存快照
docs: 补充服务器未安装模组时的行为说明
```

类型用 `feat` / `fix` / `perf` / `docs` / `refactor` / `build` / `chore`。

## 提交 PR 之前

1. 确认 `./gradlew build` 能通过
2. 如果改了行为，同步更新 `README.md` 和 `CHANGELOG.md`
3. 如果新增配置项，同步更新 `config-example.json` 和 README 的配置表
4. 如果改了网络协议，客户端与服务端必须同时改，并在 CHANGELOG 里标注不兼容

## 版本号

遵循 `1.x.y`：

- `x` 增加：新增功能或协议变更
- `y` 增加：修复与优化

每次发版在 `gradle.properties` 改 `mod_version`，在 `CHANGELOG.md` 顶部加一节，然后打 tag：

```bash
git tag v1.0.6
git push origin v1.0.6
```

tag 推上去后 GitHub Actions 会自动构建并创建 Release。
