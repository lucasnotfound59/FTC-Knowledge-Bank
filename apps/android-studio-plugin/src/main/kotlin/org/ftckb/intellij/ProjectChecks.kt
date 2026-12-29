package org.ftckb.intellij

import java.nio.file.Path
import org.ftckb.agent.edit.EditGateNotice
import org.ftckb.domain.RuleContext
import org.ftckb.domain.RuleResolver
import org.ftckb.knowledge.KnowledgeWorkspace
import org.ftckb.standardizer.Standardizer

/** This post-edit scan covers the whole checkout, including existing project changes. */
internal data class ProjectChecks(val notices:List<EditGateNotice>,val error:String?=null) {
    companion object {
        fun run(root:Path,knowledge:Path,context:RuleContext):ProjectChecks {
            try {
                val snapshot=KnowledgeWorkspace(knowledge).snapshot()
                if (!snapshot.valid || snapshot.rules.isEmpty()) return ProjectChecks(emptyList(),"知识库无效或没有规则")
                val resolved=RuleResolver.resolve(snapshot.rules,context)
                if (resolved.conflicts.isNotEmpty()) return ProjectChecks(emptyList(),"规则存在冲突")
                if (resolved.activeRules.isEmpty()) return ProjectChecks(emptyList(),"当前项目没有生效规则")
                val result=Standardizer.evaluate(resolved.activeRules,Standardizer.worktreeChanges(root))
                val hard=result.violations.sortedWith(compareBy({ it.ruleId },{ it.path.orEmpty() },{ it.line ?: 0 })).map {
                    EditGateNotice("hard",it.ruleId,it.check,it.path,it.line,it.detail)
                }
                val soft=result.soft.map { (id,detail) -> EditGateNotice("soft",id,null,null,null,detail) }
                return ProjectChecks(hard+soft)
            } catch (failure:Exception) {
                return ProjectChecks(emptyList(),"无法读取知识库或 Git 工作区（${failure.javaClass.simpleName}）")
            }
        }
    }
}

internal fun EditGateNotice.describe()=buildString {
    append("[$kind] ")
    ruleId?.let { append(it) }
    check?.let { append(" ($it)") }
    path?.let { append(" @$it") }
    line?.let { append(":$it") }
    append("  $detail")
}
