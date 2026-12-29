package org.ftckb.cli

import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import org.ftckb.domain.CandidateEffect
import org.ftckb.domain.CandidateImpact
import org.ftckb.domain.RuleContext
import org.ftckb.domain.RuleContextException
import org.ftckb.domain.RuleIdentity
import org.ftckb.domain.RuleResolver
import org.ftckb.domain.RuleStatus
import org.ftckb.knowledge.KnowledgeWorkspace
import org.ftckb.standardizer.Standardizer

internal const val CANDIDATE_PREVIEW_USAGE="usage: ftckb candidates <knowledge-root> --preview --team N "+
    "--season YYYY-YYYY (--profile NAME [--profile NAME ...] | --generic-profile) --diff FILE [--id RULE_ID] [--json]"
private const val MAX_PATCH_BYTES=8*1024*1024
private const val MAX_OUTPUT_BYTES=1024*1024

private data class PreviewOptions(val context:RuleContext,val patch:Path,val id:String?)

private fun previewOptions(args:List<String>):PreviewOptions {
    require(args.isNotEmpty() && args.first().isNotBlank() && !args.first().startsWith("--"))
    val values=mutableMapOf<String,String>()
    val profileArgs=mutableListOf<String>()
    var i=1
    while (i<args.size) {
        val key=args[i++]
        require(key in setOf("--preview","--json","--generic-profile","--profile","--team","--season","--diff","--id"))
        val value=if (key in setOf("--preview","--json","--generic-profile")) "" else {
            require(i<args.size && args[i].isNotBlank() && !args[i].startsWith("--"))
            args[i++]
        }
        if (key=="--profile") {
            require(value !in profileArgs)
            profileArgs+=listOf(key,value)
        } else {
            require(values.put(key,value)==null)
            if (key=="--generic-profile") profileArgs+=key
        }
    }
    require("--preview" in values && "--diff" in values)
    require(RuleIdentity.isCanonicalTeam(values["--team"].orEmpty()))
    require(RuleIdentity.isCanonicalSeason(values["--season"].orEmpty()))
    values["--id"]?.let { require(Regex("[a-z0-9]+(?:[.-][a-z0-9]+)*").matches(it)) }
    val profiles=ProfileArguments.extract(profileArgs).requiredProfiles()
    return PreviewOptions(RuleContext(values["--team"],values["--season"],profiles),Path.of(values.getValue("--diff")),values["--id"])
}

private data class Location(val path:String?,val line:Int?,val check:String?=null,val detail:String?=null)
private data class PreviewRow(
    val ruleId:String,val title:String,val effect:String,val currentRuleId:String?,val exclusions:List<String>,
    val signal:String,val locations:List<Location>,val source:String?,val instruction:String
)

private fun trial(impact:CandidateImpact,changes:List<Standardizer.DiffChange>,source:String?):PreviewRow {
    val rule=impact.candidate
    fun row(signal:String,locations:List<Location> =emptyList())=PreviewRow(
        rule.id,rule.title,impact.effect.name.lowercase(),impact.currentRuleId,impact.exclusions,
        signal,locations,source,rule.instruction
    )
    if (impact.effect!=CandidateEffect.ADD && impact.effect!=CandidateEffect.REPLACE) return row("not_evaluated")
    if (rule.checks.isNotEmpty()) {
        val hits=Standardizer.evaluate(listOf(rule),changes).violations
            .sortedWith(compareBy({ it.path.orEmpty() },{ it.line ?: 0 },{ it.check },{ it.pattern }))
        return if (hits.isEmpty()) row("none")
            else row("hard",hits.map { Location(it.path,it.line,it.check,it.detail) })
    }
    if (rule.reviewTriggers.isEmpty()) return row("unconditional_soft")
    val hits=Standardizer.reviewLocations(rule,changes)
    return if (hits.isEmpty()) row("none") else row("conditional_soft",hits.map { Location(it.first,it.second) })
}

/** No repository scan, model call, write, approval identity or kernel check receipt. */
internal fun runCandidatePreview(args:List<String>,out:PrintStream):Int {
    val json="--json" in args
    val mapper=DashboardJson.mapper
    fun envelope(ok:Boolean)=linkedMapOf<String,Any?>(
        "format" to "ftckb-candidate-preview","formatVersion" to 1,"command" to "candidates",
        "ok" to ok,"readOnly" to true,"enforced" to false
    )
    fun fail(code:String,message:String,exit:Int=2):Int {
        if (json) out.println(mapper.writeValueAsString(envelope(false).apply {
            put("error",mapOf("code" to code,"message" to message))
        })) else out.println("candidate-preview error=$code: $message")
        return exit
    }
    val options=try {
        previewOptions(args)
    } catch (exception:RuleContextException) {
        return fail(exception.code,"Select compatible profiles or --generic-profile")
    } catch (_:IllegalArgumentException) {
        return fail("usage",CANDIDATE_PREVIEW_USAGE,64)
    }
    val snapshot=try {
        KnowledgeWorkspace(Path.of(args.first())).snapshot()
    } catch (_:Exception) {
        return fail("load-error","Unable to read the knowledge snapshot safely")
    }
    if (!snapshot.valid) return fail("invalid-knowledge","Run validate to fix the knowledge library")
    if (options.id!=null) {
        val selected=snapshot.rules.singleOrNull { it.id==options.id }
            ?: return fail("not-found","Selected rule does not exist")
        if (selected.status!=RuleStatus.CANDIDATE) return fail("not-candidate","Selected rule is not a candidate")
    }
    val preview=RuleResolver.previewCandidates(snapshot.rules,options.context)
    if (preview.conflicts.isNotEmpty()) return fail("conflict","Resolve existing policy conflicts before previewing candidates")
    val changes=try {
        require(Files.isRegularFile(options.patch))
        val bytes=Files.newInputStream(options.patch).use { it.readNBytes(MAX_PATCH_BYTES+1) }
        if (bytes.size>MAX_PATCH_BYTES) return fail("diff-too-large","Select a patch no larger than 8 MiB")
        Standardizer.parsePatch(bytes.decodeToString(throwOnInvalidSequence=true))
    } catch (_:Exception) {
        return fail("invalid-diff","Expected a readable UTF-8 unified diff")
    }
    val rows=try {
        preview.impacts.filter { impact ->
            if (options.id!=null) impact.candidate.id==options.id else impact.effect!=CandidateEffect.OUT_OF_SCOPE
        }.map { trial(it,changes,snapshot.sources[it.candidate.id]?.path) }
    } catch (_:IllegalArgumentException) {
        return fail("invalid-diff","Unable to evaluate patch paths")
    }
    val hits=rows.count { it.signal=="conditional_soft" || it.signal=="hard" }
    val body=if (json) mapper.writeValueAsString(envelope(true).apply {
        put("team",options.context.team)
        put("season",options.context.season)
        put("profiles",preview.profiles.sorted())
        put("knowledgeVersion",snapshot.version)
        put("changedFiles",changes.map { it.path }.distinct().size)
        put("matchedRules",hits)
        put("candidates",rows)
    }) else buildString {
        appendLine("只读试跑 · 每条候选单独与已批准规则比较，未批准、未执行正式检查。")
        appendLine("队伍 ${options.context.team} · ${options.context.season} · ${preview.profiles.sorted().joinToString().ifEmpty { "generic" }}")
        appendLine("候选 ${rows.size} 条，补丁命中 $hits 条，无条件提醒 ${rows.count { it.signal=="unconditional_soft" }} 条。")
        val visible=rows.filter { options.id!=null || it.signal!="none" || it.effect!="add" }
        visible.sortedBy { it.signal=="unconditional_soft" }.forEach { row ->
            append("[${row.effect}/${row.signal}] ${row.ruleId}  ${row.title}")
            row.currentRuleId?.let { append("  同主题 $it") }
            if (row.exclusions.isNotEmpty()) append("  排除原因 ${row.exclusions.joinToString()}")
            appendLine()
            row.locations.forEach { location ->
                append("  ${location.path ?: "整个补丁"}")
                location.line?.let { append(":$it") }
                location.detail?.let { append("  $it") }
                appendLine()
            }
            if (row.signal=="hard" || row.signal=="conditional_soft" ||
                row.signal=="unconditional_soft" && options.id!=null) appendLine("  ${row.instruction}")
        }
        appendLine("knowledgeVersion=${snapshot.version}")
    }.trimEnd()
    if (body.toByteArray().size+1>MAX_OUTPUT_BYTES)
        return fail("output-too-large","Preview exceeds 1 MiB. Select one rule with --id or a smaller patch")
    out.println(body)
    return 0
}
