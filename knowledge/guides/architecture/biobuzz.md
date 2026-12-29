# BIOBUZZ 赛季对照：一次射击从按键到送料

同样按住右扳机，为什么一台机器人关着门也会慢速预送，另一台已经开门却还没送球？先看门的判据，再看谁在什么时刻给传送电机写指令。这两个动作在两队代码里都可以分开。

本文对照 [20827 的 `0960355`](https://github.com/lucasnotfound59/FTC20827-BioBuzz/tree/0960355129f6b69ead06b3bd1d54d16702d8f855) 和 [16093 的 `ecdce2e`](https://github.com/lucasnotfound59/FTC16093-BioBuzz/tree/ecdce2eeb7671debcead4d54bb753ac1fe20176d)。这两个 2026-2027 赛季的代码快照提供了 26 条队内候选。它们尚未获批。比赛现场的设置、接线和实际运动仍需在各自的机器人上确认。

## 先追一次控制循环

| 观察点 | 20827 的 BaseDriveTeleOp | 16093 的 TeleOpSolo |
| --- | --- | --- |
| 开门条件 | 按住射击，飞轮达到判据，且目标在云台范围内 | 按住射击且没有反转请求。是否还要求瞄准锁定及射手就绪，由 `REQUIRE_READY_TO_SHOOT` 控制，快照默认关闭 |
| 开门后 | 进入射击送料，分别向采集和预送机构发出指令 | 记录首次开门时间，等 `GATE_TO_FEED_DELAY` 到期才送料。关门后重置计时 |
| 未就绪 | 关门。若同时按住预旋，仍可能进入慢速持球分支 | 先核对就绪开关。左肩键要求反转时优先处理反转 |
| 要查的代码 | [输入和执行顺序](https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/teleops/BaseDriveTeleOp.java#L67-L124) | [判据、开门时间和传送状态](https://github.com/lucasnotfound59/FTC16093-BioBuzz/blob/ecdce2eeb7671debcead4d54bb753ac1fe20176d/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/opmodes/teleop/TeleOpSolo.java#L171-L206) |

**调试时在同一时间轴记录输入、就绪条件、门指令、传送状态和最终输出。** 区分“请求射击”“允许开门”“真正开始送料”。例如 20827 的 [AUTO 射击窗口](https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/autos/BaseAuto.java#L409-L461) 从首次就绪后开始计时。之后掉速会暂停送料，窗口仍继续计时。16093 的 `TeleOpSolo` 则需要检查开门后的等待是否被中途关门重置。不要在两台机器人之间复制时间和速度阈值。

## 拿一行改动试跑候选

以下补丁是专为检查器编写的合成样例，行号只对应补丁。无需克隆机器人项目、配置模型或写入审批。从知识库根目录运行下面的命令，先用 20827 项目声明的 profile，再用 generic 演示 16093 不限架构的候选。

```sh
./gradlew :apps:knowledge-cli:installDist
ftckb=apps/knowledge-cli/build/install/ftckb/bin/ftckb

"$ftckb" candidates knowledge --preview --team 20827 --season 2026-2027 \
  --profile command-based --diff fixtures/candidates/feed-20827.patch \
  --id team-20827.biobuzz-shoot-feed-gating

"$ftckb" candidates knowledge --preview --team 16093 --season 2026-2027 \
  --generic-profile --diff fixtures/candidates/feed-16093.patch \
  --id team-16093.biobuzz-gate-feed-timing
```

两次输出都应在补丁的第 35 行得到 `add/conditional_soft`。第一份补丁新增 `canOpenGate()`，第二份读取 `gateOpenTime`。试着把第一条的 `--profile command-based` 换成 `--generic-profile`，仍然指定同一 ID。这时会看到 `out_of_scope` 和 `profile`，即当前选择不满足这条命令架构候选的要求。

去掉 `--id` 可以一次查看同一补丁会触发的其他候选。试跑将每一条单独与已批准规则比较，不会修改知识库，也不能替代正式的 `resolve` 和 `check`。要了解审核、拒绝或按版本批准的流程，见[候选审阅指南](../../../docs/candidate-extraction.md)。

## 切换项目时要重新确认的四件事

1. **谁更新机构和定位。** 两队都在 TeamCode 中声明了 SolversLib 0.3.6。20827 复用命令框架和 Pedro 驱动。16093 的自动程序还涉及 Ivy 编排。沿生命周期逐项找出命令、Follower、云台和电机的更新者，核实中断后最后一次写入。库名本身不能说明资源是否互斥。参阅 [SolversLib 使用说明](../setup/solverslib.md)。
2. **云台的读数表示什么。** 20827 区分手动角、自瞄偏移、限位后的舵机指令和当前 CELL。16093 还要区分选点滞回、云台可达范围、底盘锁向和出球时刻预测。定位间歇跳变时，分别记录同一周期的目标、车体位姿、原始角、限位后角度和实测位置，再判断异常先出现在哪一步。
3. **视觉定位器有没有被调用。** 16093 有 HIVE 解算和多帧纠偏实现。该快照的两个 Solo 入口都没有创建或更新 `LimelightLocalizer`。接入前核对相机帧时刻、云台角、里程计写回开关，以及一帧是否被重复计数。
4. **哪些要求真的生效。** 20827 的配置固定了旧提交并明确指定 `command-based`。16093 的参考提交没有项目接入配置，示例没有替它选择项目架构。它的 `util/` 是历史路径，触及该目录仍会命中现行 `global.test-utility-layout`。先核对项目真实配置和裁决结果，再规划迁移。

## 继续查代码

| 目录 | 内容 |
| --- | --- |
| [20827 的 17 条候选](../../teams/20827/README.md) | 比赛路径、云台模式、射速标定、可选硬件和固定行号 |
| [16093 的 9 条候选](../../teams/16093/README.md) | 双调度边界、路径时限、位姿交接、视觉接入与传送时序 |
| [独立项目检查](../../../docs/ci-gate.md) | 已提交补丁、工作区检查和退出码 |
