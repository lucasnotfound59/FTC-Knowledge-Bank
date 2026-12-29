# 16093 BIOBUZZ 队内候选

[9 条候选规则](biobuzz-2026-2027.yaml)取自 [FTC16093-BioBuzz 的固定提交 `ecdce2e`](https://github.com/lucasnotfound59/FTC16093-BioBuzz/tree/ecdce2eeb7671debcead4d54bb753ac1fe20176d)。每条证据都给出仓库、完整提交、源码路径、方法名与声明行号。这里只记录该提交的实现和待审阅建议，不推断实车效果，也不把队内参数推广到其他机器人。

范围限定为 16093 队的 2026-2027 赛季，来源为 `team`，策略层级为 `local`。全部是 `candidate`，未经[本队软件负责人审批](../../../docs/handbook/approval.md)，不会进入 `activeRules` 或产生检查提醒。前两条要求 `command-based`，其余不限制架构。下表的 ID 均以 `team-16093.biobuzz-` 开头。

| ID 后缀 | 改动位置 | 复核重点 |
| --- | --- | --- |
| `auto-schedulers` | CommandOpModeEx、AutoCommandBase、自动流程 | SolversLib 和 Ivy 由谁调用，是否重复更新机构或 Follower |
| `route-timeout` | TipAutoBase、自动路径和时限 | 整段超时与终点约束，计时先结束时是否停止跟随 |
| `pose-handoff` | PPDriveSubsystem、Auto 与 Solo 入口 | 位姿是否只恢复一次，起点回退和云台编码器基准是否一致 |
| `gate-feed-timing` | Auto 与 Solo 的闸门和传送 | 开门等待、送球时长、反转优先级及秒与毫秒的转换 |
| `aim-hysteresis` | FieldConstants、Auto 与 Solo 入口 | 初次选点与后续越界切换，分界附近如何保留上次选择 |
| `aim-ownership` | 云台控制和两种 Solo 入口 | 云台角可达性、固定角与底盘锁向分别如何判断 |
| `shot-prediction` | 运动预测、移动射击和出球参数 | 当前轴心与预计出球时刻的轴心，速度继承与延迟是否重复计算 |
| `hive-vision-pose` | HiveMath、LimelightLocalizer 和视觉配置 | 标记是否可合并解算，是否使用拍摄时刻的云台角 |
| `vision-correction` | 视觉纠偏、配置和调用处 | 是否按不同帧确认，写回开关、暂停与自瞄重置是否接好 |

## 容易误读的地方

- 该提交没有 `.ftckb/project.yaml`。两套调度器的调用关系只描述已有代码，不授权用 Ivy 替代 SolversLib。若接入时选择命令架构，需按实际裁决复核机构归属和中断清理。[TransferSubsystem.stop()](https://github.com/lucasnotfound59/FTC16093-BioBuzz/blob/ecdce2eeb7671debcead4d54bb753ac1fe20176d/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/subsystem/TransferSubsystem.java#L62-L64) 只设置状态，电机输出在 [periodic()](https://github.com/lucasnotfound59/FTC16093-BioBuzz/blob/ecdce2eeb7671debcead4d54bb753ac1fe20176d/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/subsystem/TransferSubsystem.java#L109-L112) 写入。退出前应检查最后一次写入是否执行。
- [传送电机名称](https://github.com/lucasnotfound59/FTC16093-BioBuzz/blob/ecdce2eeb7671debcead4d54bb753ac1fe20176d/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/subsystem/TransferSubsystem.java#L21)和[云台编码器名称](https://github.com/lucasnotfound59/FTC16093-BioBuzz/blob/ecdce2eeb7671debcead4d54bb753ac1fe20176d/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/subsystem/autoaim/AutoAimConfig.java#L15)都默认为 `preshooter`。[云台初始化](https://github.com/lucasnotfound59/FTC16093-BioBuzz/blob/ecdce2eeb7671debcead4d54bb753ac1fe20176d/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/subsystem/autoaim/AutoAimSubsystem.java#L80-L85)会配置电机模式并写入功率。需对照实际端口、接线与当前设置确认控制权，默认名称相同不足以断定接线错误。
- [VISION.md](https://github.com/lucasnotfound59/FTC16093-BioBuzz/blob/ecdce2eeb7671debcead4d54bb753ac1fe20176d/VISION.md#using-it-in-teleop) 描述了 TeleOp 自动纠偏和手动请求。该提交的 [TeleOpSolo](https://github.com/lucasnotfound59/FTC16093-BioBuzz/blob/ecdce2eeb7671debcead4d54bb753ac1fe20176d/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/opmodes/teleop/TeleOpSolo.java) 与 [TeleOpSolo093](https://github.com/lucasnotfound59/FTC16093-BioBuzz/blob/ecdce2eeb7671debcead4d54bb753ac1fe20176d/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/opmodes/teleop/TeleOpSolo093.java) 都没有创建或更新 `LimelightLocalizer`。前者的方向键上用于重设位姿。视觉候选只覆盖定位器的实现和将来接入时应检查的条件。
- 两个 Solo 入口的 `REQUIRE_READY_TO_SHOOT` 初始值都是 `false`。应分别核对实际配置和就绪判据。不能直接套用 [20827 的送球约定](../20827/README.md)。
- 当前源码的 `util/FieldConstants.java` 是证据路径。跨赛季硬规则 `global.test-utility-layout` 要求可复用工具放入 `utils/`，触及旧 `util/` 路径时连删除或重命名也会被检查。旧路径的迁移须与规则维护者核对，并如实报告拦截。此候选不豁免全局规则。

## 如何复核

以下命令在知识库根目录运行，用两个独立场景检查候选范围。它们不会替 16093 选定项目配置。

```bash
ftckb=apps/knowledge-cli/build/install/ftckb/bin/ftckb
"$ftckb" validate knowledge --json
"$ftckb" resolve knowledge --team 16093 --season 2026-2027 --generic-profile --json
"$ftckb" resolve knowledge --team 16093 --season 2026-2027 --profile command-based --json
```

两种场景都应在 `excludedRules` 看到 9 条因 `status` 排除的候选，generic 对前两条还会列出 `profile`。这些规则只有条件式 `reviewTriggers`，没有硬检查。审批后，触及 CommandOpModeEx、ChassisMotionPredictor 或 HiveMath 即可触发各自的复核，其他触发器还要求同一文件的新增行匹配相应标识符。仅删除相关代码可能不会触发新增行检查，仍需人工复核。
