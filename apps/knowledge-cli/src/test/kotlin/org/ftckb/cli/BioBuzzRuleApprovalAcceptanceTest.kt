package org.ftckb.cli

import java.nio.file.Path
import org.ftckb.domain.ApproverRole
import org.ftckb.domain.PolicyLevel
import org.ftckb.domain.RuleAuthority
import org.ftckb.domain.RuleContext
import org.ftckb.domain.RuleResolver
import org.ftckb.domain.RuleStatus
import org.ftckb.knowledge.FileKnowledgeRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BioBuzzRuleApprovalAcceptanceTest {
    @Test
    fun `BioBuzz approvals stay within the team season and declared profiles`() {
        val prefix = "team-20827.biobuzz-"
        val general = setOf(
            "field-points", "point-read-timing", "java-naming", "java-formatting", "vendor-tuning-provenance"
        )
        val command = setOf(
            "source-layout", "solverslib-hardware-ownership", "drivetrain-stages", "follower-update-owner",
            "mechanism-tuning", "shoot-feed-gating", "autonomous-composition", "live-controls"
        )
        val all = general + command
        val knowledge = FileKnowledgeRepository.load(Path.of("..", "..", "knowledge"))
        assertTrue(knowledge.violations.isEmpty(), knowledge.violations.joinToString())
        val approved = knowledge.rules.filter { it.id.startsWith(prefix) }
        assertEquals(all, approved.map { it.id.removePrefix(prefix) }.toSet())
        for (rule in approved) {
            assertEquals(RuleStatus.APPROVED, rule.status, rule.id)
            assertEquals(RuleAuthority.TEAM, rule.authority, rule.id)
            assertEquals(PolicyLevel.LOCAL, rule.policyLevel, rule.id)
            assertEquals(setOf("20827"), rule.applicability.teams, rule.id)
            assertEquals(setOf("2026-2027"), rule.applicability.seasons, rule.id)
            val profiles = if (rule.id.removePrefix(prefix) in command) setOf("command-based") else emptySet()
            assertEquals(profiles, rule.applicability.profiles, rule.id)
            assertEquals(ApproverRole.TEAM_SOFTWARE_LEAD, rule.approval?.role, rule.id)
            assertEquals("20827", rule.approval?.team, rule.id)
            assertTrue(rule.checks.isEmpty() && rule.reviewTriggers.isNotEmpty(), rule.id)
        }

        val cases = listOf(
            RuleContext("20827", "2026-2027", emptySet()) to general,
            RuleContext("20827", "2026-2027", setOf("command-based")) to all,
            RuleContext("20827", "2026-2027", setOf("ftclib-command")) to all,
            RuleContext("20827", "2026-2027", setOf("simple-opmode")) to general,
            RuleContext("20827", "2026-2027", setOf("rookiebot")) to general,
            RuleContext("16093", "2026-2027", setOf("command-based")) to emptySet(),
            RuleContext("20827", "2025-2026", setOf("command-based")) to emptySet()
        )
        for ((context, expected) in cases) {
            val result = RuleResolver.resolve(knowledge.rules, context)
            assertTrue(result.conflicts.isEmpty(), context.toString())
            val active = result.activeRules.map { it.id }.filter { it.startsWith(prefix) }
            assertEquals(expected, active.map { it.removePrefix(prefix) }.toSet(), context.toString())
        }
    }
}
