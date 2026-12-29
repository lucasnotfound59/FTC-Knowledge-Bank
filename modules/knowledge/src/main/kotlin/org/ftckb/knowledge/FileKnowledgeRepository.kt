package org.ftckb.knowledge

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import org.ftckb.domain.KnowledgeRule
import org.ftckb.domain.RuleValidator
import org.ftckb.domain.RuleViolation

data class KnowledgeLoadResult(val rules:List<KnowledgeRule>,val violations:List<RuleViolation>)

object FileKnowledgeRepository {
    fun load(root:Path):KnowledgeLoadResult {
        require(Files.isDirectory(root)) { "knowledge root is not a directory: $root" }
        // isDirectory follows a root alias, but walk does not. Resolve the explicitly supplied
        // root once, then refuse nested links rather than silently dropping a rule subtree.
        val files=Files.walk(root.toRealPath()).use { paths ->
            paths.filter {
                val ruleFile=it.extension=="yaml" || it.extension=="yml"
                if (Files.isSymbolicLink(it)) {
                    require(!ruleFile && !Files.isDirectory(it)) { "symbolic link in rule tree: $it" }
                    false // An unrelated file such as a linked Markdown guide is not a rule input.
                } else ruleFile && Files.isRegularFile(it,LinkOption.NOFOLLOW_LINKS)
            }
                .sorted()
                .toList()
        }
        val rules=files.flatMap { RuleYamlCodec.decode(it.readText()) }
        val duplicateViolations=rules.groupBy { it.id }
            .filterValues { it.size>1 }
            .keys
            .sorted()
            .map { RuleViolation(it,"id","duplicate rule id") }
        return KnowledgeLoadResult(rules,duplicateViolations+rules.flatMap(RuleValidator::validate))
    }
}
