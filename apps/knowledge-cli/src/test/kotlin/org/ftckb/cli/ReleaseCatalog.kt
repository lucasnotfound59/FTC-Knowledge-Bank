package org.ftckb.cli

import org.ftckb.domain.KnowledgeRule
import org.ftckb.domain.RuleStatus
import org.junit.jupiter.api.Assertions.assertEquals

/** One release snapshot for every independent loader, fixture and documentation check. */
internal object ReleaseCatalog {
    const val version="V1.7.0"
    const val approved=52
    const val candidates=32
    const val total=approved+candidates
    const val summary="$total（$approved 已批准 + $candidates 候选）"

    fun assertCounts(rules:List<KnowledgeRule>) {
        assertEquals(total,rules.size)
        assertEquals(approved,rules.count { it.status==RuleStatus.APPROVED })
        assertEquals(candidates,rules.count { it.status==RuleStatus.CANDIDATE })
        assertEquals(total,rules.map { it.id }.distinct().size)
    }
}
