package org.ftckb.cli

import java.nio.file.Files
import java.nio.file.Path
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

class BioBuzz20827AcceptanceTest {
    private val root = Path.of("..", "..", "knowledge")
    private val prefix = "team-20827.biobuzz-"
    private val javaRoot = "TeamCode/src/main/java/org/firstinspires/ftc/teamcode/"
    private val pin = "0960355129f6b69ead06b3bd1d54d16702d8f855"
    private val rules = FileKnowledgeRepository.load(root).also {
        assertTrue(it.violations.isEmpty(), it.violations.joinToString())
    }.rules
    private val candidates = rules.filter { it.id.startsWith(prefix) }
    private val anyProfile = setOf(
        "field-points", "point-read-timing", "java-naming", "java-formatting", "vendor-tuning-provenance"
    )

    private fun change(file: String, line: String) = DiffChange("$javaRoot$file.java", listOf(1 to line))

    private val probes = mapOf(
        "source-layout" to change("NewEntry", "package org.firstinspires.ftc.teamcode;"),
        "solverslib-hardware-ownership" to change("subsystems/Shooter", "extends SubsystemBase"),
        "drivetrain-stages" to change("pedro/VelocityMecanum", "motor.setVelocity(target);"),
        "follower-update-owner" to change("teleops/PedroDriveTeleOp", "follower.update();"),
        "field-points" to change("utils/Alliance", "return headingFromBlue(radians);"),
        "point-read-timing" to change("autos/BlueCooperationDownParkAuto", "new DeferredCommand("),
        "mechanism-tuning" to change("subsystems/Shooter", "PRESHOOTER_POWER = Intake.SHOOT_INTAKE_POWER;"),
        "shoot-feed-gating" to change("teleops/BaseDriveTeleOp", "if (shooter.canOpenGate()) {"),
        "autonomous-composition" to change("autos/BlueFullAuto", "untilSecondsLeft(cycles, reserve)"),
        "live-controls" to change("teleops/FieldCentricDrive", "controls.isDriveModeToggleHeld()"),
        "java-naming" to change("subsystems/Intake", "public double getPower() {"),
        "java-formatting" to change("tests/OctoQuadTest", "telemetry.update();"),
        "vendor-tuning-provenance" to change("pedro/Tuning", "return new MecanumTuner();"),
        "cell-path-target" to change("teleops/PedroDriveTeleOp", "pathCell = cell;"),
        "turret-angle-state" to change("teleops/PedroDriveTeleOp", "turretManualDegrees = commanded;"),
        "shot-speed-calibration" to change("teleops/BaseDriveTeleOp", "ShotSpeedCalibration.targetVelocity(distance)"),
        "optional-hardware" to change("subsystems/Shooter", "if (!isAvailable()) {")
    )

    @Test
    fun `team candidates and catalog retain scoped evidence without granting approval`() {
        val catalog = Files.readString(root.resolve("teams/20827/README.md"))
        assertTrue(pin in catalog)
        assertEquals(probes.keys, candidates.map { it.id.removePrefix(prefix) }.toSet())
        for (rule in candidates) {
            val slug = rule.id.removePrefix(prefix)
            assertTrue("| `$slug` |" in catalog, slug)
            assertEquals(RuleStatus.CANDIDATE, rule.status, slug)
            assertNull(rule.approval, slug)
            assertEquals(RuleAuthority.TEAM, rule.authority, slug)
            assertEquals(PolicyLevel.LOCAL, rule.policyLevel, slug)
            assertEquals(setOf("20827"), rule.applicability.teams, slug)
            assertEquals(setOf("2026-2027"), rule.applicability.seasons, slug)
            val profiles = if (slug in anyProfile) emptySet() else setOf("command-based")
            assertEquals(profiles, rule.applicability.profiles, slug)
            assertTrue(rule.checks.isEmpty() && rule.reviewTriggers.isNotEmpty(), slug)
            assertTrue(rule.evidence.size >= 2, slug)
            for (entry in rule.evidence) {
                val git = entry as GitRuleEvidence
                assertEquals("lucasnotfound59/FTC20827-BioBuzz", git.repository, slug)
                assertEquals(pin, git.commit, slug)
                assertTrue((git.line ?: 0) > 0, slug)
                if (git.file.endsWith(".java")) {
                    assertTrue(git.file.startsWith(javaRoot) && !git.symbol.isNullOrBlank(), slug)
                } else {
                    assertTrue(git.file == javaRoot + "readme.md" || git.file == "TeamCode/build.gradle", slug)
                }
            }
        }
    }

    @Test
    fun `candidate status prevents checks even with matching team season and profile`() {
        val command = setOf("command-based")
        val contexts = listOf(
            RuleContext("20827", "2026-2027", command),
            RuleContext("20827", "2026-2027", emptySet()),
            RuleContext("20827", "2026-2027", setOf("simple-opmode")),
            RuleContext("20827", "2026-2027", setOf("ftclib-command")),
            RuleContext("20827", "2025-2026", command),
            RuleContext("16093", "2026-2027", command)
        )
        for (context in contexts) {
            val resolution = RuleResolver.resolve(rules, context)
            assertTrue(resolution.conflicts.isEmpty(), resolution.conflicts.joinToString())
            val baseline = RuleResolver.resolve(rules - candidates.toSet(), context)
            assertEquals(baseline.activeRules, resolution.activeRules)
            val exclusions = resolution.excludedRules.associate { it.ruleId to it.reasons.toSet() }
            for (slug in probes.keys) {
                val expected = buildSet {
                    add("status")
                    if (context.team != "20827") add("team")
                    if (context.season != "2026-2027") add("season")
                    if (slug !in anyProfile && "command-based" !in resolution.profiles) add("profile")
                }
                assertEquals(expected, exclusions[prefix + slug], slug)
            }
            val result = Standardizer.evaluate(resolution.activeRules, probes.values.toList())
            assertTrue(result.soft.none { it.first.startsWith(prefix) })
            assertTrue(result.violations.none { it.ruleId.startsWith(prefix) })
        }
    }

    @Test
    fun `review probes cover every trigger family and isolate shared files from copied procedures`() {
        // Isolate the matcher without mutating candidate status or the knowledge workspace.
        fun hits(vararg changes: DiffChange) = Standardizer.evaluate(candidates, changes.toList())
            .soft.map { it.first.removePrefix(prefix) }.toSet()

        for ((slug, probe) in probes) {
            assertTrue(slug in hits(probe), slug)
            assertTrue(hits(probe.copy(path = "example/Other.java")).isEmpty(), slug)
        }
        val formatting = setOf("java-formatting")
        for (slug in listOf("shoot-feed-gating", "cell-path-target", "turret-angle-state", "shot-speed-calibration", "optional-hardware")) {
            val probe = probes.getValue(slug)
            assertEquals(formatting + slug, hits(probe), slug)
            assertEquals(formatting, hits(probe.copy(addedLines = listOf(1 to "telemetry.update();"))), slug)
        }
        assertEquals(setOf("vendor-tuning-provenance"), hits(change("pedro/procedures/Tests", "public final class Tests {")))
        assertEquals(setOf("vendor-tuning-provenance"), hits(DiffChange(javaRoot + "pedro/procedures/Tests.java", emptyList())))
        assertEquals(setOf("solverslib-hardware-ownership"), hits(DiffChange("TeamCode/build.gradle", emptyList())))
        assertEquals(formatting, hits(change("tests/Unrelated", "shooter.canOpenGate();")))
    }
}
