# Aero Waystones · 航空学 × 传送石碑联动

为 **Minecraft 1.21.1 / NeoForge 21.1.228** 制作的桥接模组，把 **Create Aeronautics（机械动力：航空学，依赖 Sable）**
的结构系统与 **Waystones（传送石碑）** 连起来。

## 三个功能

### 1. 石碑名称随航空学结构名称变化

- 石碑放在结构（飞船/飞行器）上之后，**石碑名称与结构名称双向同步**：
  - 在石碑上改名（**潜行 + 右键** 打开石碑设置界面，直接改名字）→ 结构名称立即跟着变；
  - 用**铭牌**（Simulated 的 Nameplate）、`/sable` 命令或 ComputerCraft 外设改结构名 → 石碑名称也跟着变。
- 放置时如果结构已经有名字，石碑会自动采用结构名；如果结构还没名字，石碑的名字会成为结构名
  （所以不再强制需要铭牌）。
- 即使结构没被加载，你在远处通过石碑列表改了石碑名，名字也会被记住，等结构下次加载时自动应用。

### 2. 石碑仅限放置者使用

以下行为对**非放置者**全部拒绝，并给出提示：

| 行为 | 结果 |
| --- | --- |
| 右键石碑（打开界面 / 激活） | 拒绝 |
| 破坏石碑 | 拒绝 |
| 传送（作为目标或起点，含传送卷轴、背包按钮、传送列表） | 拒绝 |

说明：
- “放置者” = 石碑被放下时记录的所有者（Waystones 原有机制）。
- **创造模式玩家**视为所有者（与 Waystones 自身的权限模型一致，方便管理员）。
- 没有所有者的石碑（例如自然生成、命令放置）保持所有人可用。

### 3. 自动登记结构到列表文件

石碑**放置并且命名**、或**改名**之后，其所在结构会自动登记到：

```
<存档目录>/aeronautics-structures.json
```

文件包含 **结构名称** 和 **航空学结构代码编号**（`structureCode`，即 Sable 子世界的 UUID，
也就是 `/sable info`、`/sable forceload` 里显示、可点击复制的那个结构代码），另外附带结构所在
plot 网格坐标和石碑信息，方便你写脚本或用其它系统对接。

示例：

```json
{
  "mod": "aero_waystones",
  "description": "Aeronautics structures registered through waystones. structureCode is the Sable sub-level UUID of the structure.",
  "updatedAt": "2026-12-12T01:20:00Z",
  "structureCount": 1,
  "structures": [
    {
      "structureName": "云舟号",
      "structureCode": "3f2b8c1e-6a4d-4c2e-9b1a-0d5e7f8a9b0c",
      "dimension": "minecraft:overworld",
      "plot": { "x": 12, "z": 3, "index": 219 },
      "waystones": [
        {
          "waystoneUid": "1a2b3c4d-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
          "waystoneName": "云舟号",
          "dimension": "minecraft:overworld",
          "pos": [12345, 70, 67890],
          "owner": "玩家名",
          "ownerUid": "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"
        }
      ]
    }
  ]
}
```

> 石碑在结构里时的坐标是 Sable 的 plot 空间坐标，所以 `pos` 看起来会很大，这是正常的。

## 依赖

| 模组 | 版本 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.228+ |
| Waystones | 21.1.x |
| Balm | 21.0.x |
| Sable | 2.0.x |

（Create Aeronautics 本身不是硬依赖，但结构系统由 Sable 提供，实际使用需要航空学。）

## 安装

把 `aero_waystones-1.0.0.jar` 放进整合包的 `mods` 文件夹即可，客户端与服务端都需要。

## 使用流程

1. 在结构上放一块石碑（结构已命名 → 石碑自动跟随结构名；结构没命名 → 石碑名稍后会成为结构名）。
2. 潜行 + 右键石碑打开设置界面，改个名字。
3. 聊天栏会提示「已登记结构「xxx」（结构代码：xxx）」，同时写入存档目录下的 `aeronautics-structures.json`。
4. 之后无论从石碑改名、还是用铭牌/命令改结构名，两边都会保持同步，列表文件也会同步更新。

## 日志

启动时日志会打印列表文件位置：

```
Aero Waystones: Aeronautics structure list: ...\saves\<存档>\aeronautics-structures.json (N registered structure(s))
```

## 已知限制

- 结构被**拆解**后，石碑会随方块回到普通世界，此时不再与结构绑定；重新装上结构后会重新登记。
- 用“精准采集”搬走石碑不会触发“移除登记”（Waystones 本身不会删除该石碑数据），
  重新放置后会自动更新到新结构 / 新位置。
- 列表文件**每个存档一份**，位于 `<存档目录>/aeronautics-structures.json`，切换存档互不影响。

## 兼容性修复（v1.0.1）

启动时如果其它 Create 附属在**并行加载**阶段同时创建贴图精灵，Catnip 的
`StitchedSprite.ALL`（普通 HashMap）会被多线程同时写入，抛出
`ConcurrentModificationException`，导致「机械动力：铁路导航」等模组构造失败、
游戏打不开（日志：`Failed to wait for future Mod Construction`）。

本模组内置一个防御性 Mixin 修复该并发问题（把该表的写入串行化并使用同步列表），
不改动任何玩法逻辑；未安装 Create / Ponder 时自动不生效。

## 更新记录

- **v1.0.2**：登记文件从实例级 `config/aeronautics-structures.json` 改为**每个存档一份**：`<存档目录>/aeronautics-structures.json`（与 `level.dat` 同级）。首次启动新版本时会自动把旧的 `config/aeronautics-structures.json` 内容迁移进当前存档，原文件保留不删。
- **v1.0.1**：修复 Create 附属并行加载时 Catnip `StitchedSprite` 的并发崩溃。

## 从源码构建

1. 安装 JDK 21，克隆本仓库；
2. 按 [`libs/README.md`](libs/README.md) 把 5 个依赖 jar 放进 `libs/`（仓库不包含它们，因为许可是 All Rights Reserved / PolyForm Shield 等）；
3. 在仓库根目录运行：

```bash
./gradlew build
```

产物在 `build/libs/aero_waystones-1.0.0.jar`。
