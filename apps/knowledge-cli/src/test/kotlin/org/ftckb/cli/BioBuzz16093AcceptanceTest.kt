package org.ftckb.cli

import java.nio.file.Path
import org.ftckb.domain.ApproverRole
import org.ftckb.domain.GitRuleEvidence
import org.ftckb.domain.PolicyLevel
import org.ftckb.domain.RuleAuthority
import org.ftckb.domain.RuleContext
import org.ftckb.domain.RuleResolver
import org.ftckb.domain.RuleStatus
import org.ftckb.knowledge.FileKnowledgeRepository
import org.ftckb.standardizer.Standardizer
import org.ftckb.standardizer.Standardizer.DiffChange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BioBuzz16093AcceptanceTest {
    private val prefix = "team-16093.biobuzz-"
    private val javaRoot = "TeamCode/src/main/java/org/firstinspires/ftc/teamcode/"
    private val commandRules = setOf("auto-schedulers", "route-timeout")
    private val rules = FileKnowledgeRepository.load(Path.of("..", "..", "knowledge")).also {
        assertTrue(it.violations.isEmpty(), it.violations.joinToString())
    }.rules
    private val teamRules = rules.filter { it.id.startsWith(prefix) }
    private val probes = mapOf(
        "auto-schedulers" to change("opmodes/AutoCommandBase", "Scheduler.execute()"),
        "route-timeout" to change("opmodes/auto/TipAutoBase", "followWithTimeout(path, timeoutMs)"),
        "pose-handoff" to change("opmodes/teleop/TeleOpSolo093", "drive.restorePose()"),
        "gate-feed-timing" to change("opmodes/teleop/TeleOpSolo", "gateOpenTime = now"),
        "aim-hysteresis" to change("util/FieldConstants", "updateAimPointForY(y)"),
        "aim-ownership" to change("opmodes/teleop/TeleOpSolo093", "drive.unlockHeading()"),
        "shot-prediction" to change("subsystem/autoaim/TurretAimCalculator", "solveMovingShot("),
        "hive-vision-pose" to change("subsystem/vision/LimelightLocalizer", "turretAt(captureNanos)"),
        "vision-correction" to change("subsystem/vision/LimelightLocalizer", "computeSpread()")
    )

    private fun change(file: String, line: String) = DiffChange("$javaRoot$file.java", listOf(1 to line))

    @Test
    fun `approved team rules retain method evidence and no hard checks`() {
        assertEquals(probes.keys, teamRules.map { it.id.removePrefix(prefix) }.toSet())
        for (rule in teamRules) {
            val slug = rule.id.removePrefix(prefix)
            assertEquals(RuleStatus.APPROVED, rule.status, rule.id)
            val approval = requireNotNull(rule.approval)
            assertEquals("lead-16093", approval.approver, rule.id)
            assertEquals(ApproverRole.TEAM_SOFTWARE_LEAD, approval.role, rule.id)
            assertEquals("16093", approval.team, rule.id)
            assertEquals(RuleAuthority.TEAM, rule.authority, rule.id)
            assertEquals(PolicyLevel.LOCAL, rule.policyLevel, rule.id)
            assertEquals(setOf("16093"), rule.applicability.teams, rule.id)
            assertEquals(setOf("2026-2027"), rule.applicability.seasons, rule.id)
            val profiles = if (slug in commandRules) setOf("command-based") else emptySet()
            assertEquals(profiles, rule.applicability.profiles, rule.id)
            assertTrue(rule.checks.isEmpty() && rule.reviewTriggers.isNotEmpty(), rule.id)
            assertTrue(rule.evidence.isNotEmpty(), rule.id)
            assertTrue(rule.evidence.all {
                it is GitRuleEvidence && it.repository == "lucasnotfound59/FTC16093-BioBuzz" &&
                    it.commit == "ecdce2eeb7671debcead4d54bb753ac1fe20176d" &&
                    it.file.startsWith(javaRoot) && it.file.endsWith(".java") &&
                    !it.symbol.isNullOrBlank() && (it.line ?: 0) > 0
            }, rule.id)
        }
    }

    @Test
    fun `approval enables only matching team season and profile reminders`() {
        val command = setOf("command-based")
        val contexts = listOf(
            RuleContext("16093", "2026-2027", command),
            RuleContext("16093", "2026-2027", emptySet()),
            RuleContext("16093", "2026-2027", setOf("ftclib-command")),
            RuleContext("16093", "2026-2027", setOf("simple-opmode")),
            RuleContext("16093", "2026-2027", setOf("rookiebot")),
            RuleContext("20827", "2026-2027", command),
            RuleContext("16093", "2025-2026", command)
        )
        for (context in contexts) {
            val result = RuleResolver.resolve(rules, context)
            assertTrue(result.conflicts.isEmpty(), result.conflicts.joinToString())
            val baseline = RuleResolver.resolve(rules - teamRules.toSet(), context)
            assertEquals(baseline.activeRules, result.activeRules.filterNot { it.id.startsWith(prefix) })
            val excluded = result.excludedRules.associate { it.ruleId to it.reasons.toSet() }
            val active = mutableSetOf<String>()
            for (slug in probes.keys) {
                val reasons = buildSet {
                    if (context.team != "16093") add("team")
                    if (context.season != "2026-2027") add("season")
                    if (slug in commandRules && "command-based" !in result.profiles) add("profile")
                }
                if (reasons.isEmpty()) {
                    active += prefix + slug
                    assertNull(excluded[prefix + slug], slug)
                } else assertEquals(reasons, excluded[prefix + slug], slug)
            }
            assertEquals(active, result.activeRules.map { it.id }.filter { it.startsWith(prefix) }.toSet())
            val outcome = Standardizer.evaluate(result.activeRules, probes.values.toList())
            assertEquals(active, outcome.soft.map { it.first }.filter { it.startsWith(prefix) }.toSet())
            assertTrue(outcome.violations.none { it.ruleId.startsWith(prefix) })
            val unrelated = Standardizer.evaluate(result.activeRules, listOf(DiffChange("README.md", emptyList())))
            assertTrue(unrelated.soft.none { it.first.startsWith(prefix) })
            val oldPath = javaRoot + "util/FieldConstants.java"
            assertTrue(outcome.violations.any { it.ruleId == "global.test-utility-layout" && it.path == oldPath })
        }
    }

    @Test
    fun `review triggers distinguish individual changes in shared files without unrelated reminders`() {
        // Exercise the trigger matcher in isolation. Real checks consume only the resolved list above.
        fun hits(vararg changes: DiffChange) = Standardizer.evaluate(teamRules, changes.toList())
            .soft.map { it.first.removePrefix(prefix) }.toSet()

        for ((slug, probe) in probes) {
            assertEquals(setOf(slug), hits(probe), slug)
            val unrelated = probe.copy(addedLines = listOf(1 to "telemetry.update()"))
            val wrongFile = probe.copy(path = javaRoot + "tests/Unrelated.java")
            assertEquals(emptySet<String>(), hits(unrelated, wrongFile), slug)
        }
        assertEquals(setOf("aim-hysteresis"), hits(change("utils/FieldConstants", "AIM_SPLIT_Y")))
        assertEquals(setOf("vision-correction"), hits(change("subsystem/vision/LimelightConfig", "APPLY_IN_TELEOP")))
        assertEquals(setOf("aim-ownership"), hits(change("subsystem/autoaim/AutoAimConfig", "LOCK_MAX_RATE_ERROR_DEG")))
        assertEquals(setOf("vision-correction"), hits(change("opmodes/teleop/TeleOpSolo", "new LimelightLocalizer(")))
        assertEquals(setOf("hive-vision-pose"), hits(DiffChange(javaRoot + "subsystem/vision/HiveMath.java", emptyList())))
        assertEquals(emptySet<String>(), hits(change("opmodes/teleop/TeleOpSolo", "restorePosePreview()")))
    }
}
