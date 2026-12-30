# 20827 BIOBUZZ 队内规则

[17 条正式规则](biobuzz-2026-2027.yaml)取自 [FTC20827-BioBuzz 的固定提交 `0960355`][team]。本次保留 13 个原有 ID，补充 4 条带正反例的规则。证据记录完整提交、文件和行号，Java 证据还标注对应符号。它们只描述该提交里的实现和队内要求，不推广机器人的参数。

范围限定为 20827 队的 2026-2027 赛季，来源为 `team`，策略层级为 `local`。全部已由 `lead-20827` 按[本队软件负责人权限](../../../docs/handbook/approval.md)批准，状态为 `approved`，匹配时产生条件式 soft 提醒。目录中的“不限”表示未限制架构，队号和赛季仍须匹配。

## 先核对容易误读的行为

- **驱动方式。** 两个比赛 TeleOp 与 AUTO 都经 [Constants.createDrivetrain()][factory] 创建 [VelocityMecanum][drive]，用编码器目标速度驱动。直接用功率的 `DriveCommand` 是另一条调试路径。空载轮速测试不能验证带载路径跟踪，也不能用它直接确定 `BaseAuto.PATH_SPEED_FRACTION`。
- **射击与持球。** [TeleOp 循环][teleop] 同时检查 RT、飞轮速度和云台范围。RT 和 RB 同时按住且开门条件未满足时，门保持关闭，仍可执行 RB 持球分支。别从“关门”推断采集和预送都已停止。[AUTO][auto] 在首次就绪后才开始计算送料窗口，掉速或超界不会延长窗口。
- **设备名。** 队内说明的硬件表与代码有出入。[Intake][intake] 查找的是成对的 `splitterLeft`、`splitterRight`，[Shooter][shooter] 查找的是 `shooterLeft`、`shooterRight` 和 `preShooter`。飞轮可用性仅检查前两个引用，实际配置和接线仍需另核对。
- **云台诊断。** 比较选中 CELL、车体位姿、[手动角与自瞄微调][aim]、[限位后的指令角][turret]，再对照实测位置。目标换边、方位角跨过车尾和舵机死区是不同的检查项。单凭指令值或范围标志无法判断云台是否已到位，也无法确定实机异常原因。
- **射速标定。** [标定表][speed] 在该提交中为空，旧场地中心数据不可直接用于 CELL 距离。复核换目标的时序时，注意 TeleOp 在本轮 `updateTurret()` 前选取射速，AUTO 则在 `super.run()` 后更新瞄准和转速目标。
- **上游副本。** `pedro/procedures/` 中 ForesightTuner、MecanumTuner、OctoQuadTuner 和 Tests 的 Git 文件对象与 [Pedro Quickstart 的固定提交][quickstart] 逐一相同。本队的 `Constants`、`VelocityMecanum` 和 `DriveSpeed` 在该目录以外，须单独复核。

## 规则目录

下表的 ID 均以 `team-20827.biobuzz-` 开头，最后四项是本次新增。

| ID 后缀 | 复核重点 | Profile |
| --- | --- | --- |
| `source-layout` | 比赛入口、机构、命令、诊断和工具的目录 | command-based |
| `solverslib-hardware-ownership` | SolversLib 依赖、实际调度与硬件归属 | command-based |
| `drivetrain-stages` | 直接驱动、Pedro 速度控制与空载测试的边界 | command-based |
| `follower-update-owner` | INIT 和运行期间由谁更新 Follower | command-based |
| `field-points` | 坐标和角度单位、蓝方旋转与 CELL 半区交换 | 不限 |
| `point-read-timing` | INIT 读取、运行时延迟建路和 Panels 替换 | 不限 |
| `mechanism-tuning` | 机构共享参数和独立可调字段 | command-based |
| `shoot-feed-gating` | 飞轮及云台判断、预送、停车截止和中断 | command-based |
| `autonomous-composition` | 路径拼接、等待超时与实际停车起点 | command-based |
| `live-controls` | 两支手柄、长按和按下沿、AUTO 位姿交接 | command-based |
| `java-naming` | 速度与功率名称、单位和 `hMap` | 不限 |
| `java-formatting` | 队内 Java 风格与第三方副本边界 | 不限 |
| `vendor-tuning-provenance` | Pedro 调参工具的来源和本机配置 | 不限 |
| `cell-path-target` | B/X 的参考距离、选点滞回与 FOLLOW/HOLD 目标 | command-based |
| `turret-angle-state` | 手动角、自瞄微调、限位和舵机命令 | command-based |
| `shot-speed-calibration` | CELL 距离、分段插值与固定速度回退 | command-based |
| `optional-hardware` | 设备缺失时的逐机构处理 | command-based |

## 如何复核

在知识库根目录运行以下命令。最后一条检查示例补丁，在 `soft` 中可看到射击门控复核。

```bash
ftckb=apps/knowledge-cli/build/install/ftckb/bin/ftckb
"$ftckb" validate knowledge --json
"$ftckb" resolve knowledge --team 20827 --season 2026-2027 --profile command-based --json
"$ftckb" check . --knowledge knowledge --team 20827 --season 2026-2027 --profile command-based --diff fixtures/candidates/feed-20827.patch --json
```

上述裁决的 `activeRules` 包含 17 条本队规则。改用 generic 后保留 5 条，另 12 条因 `profile` 而排除。它们都使用条件式 `reviewTriggers`，没有硬检查。涉及具体文件的触发器可以只看路径，共用入口中的多项复核则依赖同一文件的新增行。仅删除代码可能不会触发新增行检查。检查结果不代表部署、标定或实机验证。

[team]: https://github.com/lucasnotfound59/FTC20827-BioBuzz/tree/0960355129f6b69ead06b3bd1d54d16702d8f855
[factory]: https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/pedro/Constants.java#L115-L117
[drive]: https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/pedro/VelocityMecanum.java#L47-L73
[teleop]: https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/teleops/BaseDriveTeleOp.java#L67-L124
[auto]: https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/autos/BaseAuto.java#L409-L461
[intake]: https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/subsystems/Intake.java#L38-L49
[shooter]: https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/subsystems/Shooter.java#L62-L101
[aim]: https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/teleops/PedroDriveTeleOp.java#L209-L254
[turret]: https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/subsystems/Turret.java#L149-L211
[speed]: https://github.com/lucasnotfound59/FTC20827-BioBuzz/blob/0960355129f6b69ead06b3bd1d54d16702d8f855/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/utils/ShotSpeedCalibration.java#L14-L51
[quickstart]: https://github.com/Pedro-Pathing/Quickstart/tree/9dc89787898fab6b5cd9095df38489a14bf51a95/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/pedro/procedures
