package org.ftckb.cli

import com.fasterxml.jackson.databind.json.JsonMapper
import java.io.PrintStream
import java.nio.file.Path
import org.ftckb.domain.Approver
import org.ftckb.domain.ApproverRole
import org.ftckb.domain.RuleStatus
import org.ftckb.knowledge.FileKnowledgeRepository
import org.ftckb.knowledge.KnowledgeMutationException
import org.ftckb.knowledge.KnowledgeWorkspace
import org.ftckb.knowledge.RuleMutationAction
import org.ftckb.knowledge.RuleMutationRequest

/**
 * Approval flow for candidate rules: list candidates, approve (candidate ->
 * approved with an authorization-checked approval block), reject.
 * Dashboard and CLI use the same versioned, full-library write transaction.
 */
internal fun runApprovalCommand(command:String,args:List<String>,out:PrintStream):Int {
    return when (command) {
        "candidates" -> runCandidates(args,out)
        "approve" -> runApproveReject(args,out,approve=true)
        "reject" -> runApproveReject(args,out,approve=false)
        else -> error("unreachable approval command: $command")
    }
}

private fun runCandidates(args:List<String>,out:PrintStream):Int {
    if ("--preview" in args) return runCandidatePreview(args,out)
    if ("--details" in args) return runCandidateReviewExport(args,out)
    if (args==listOf("--help")) {
        out.println("usage: knowledge-cli candidates <knowledge-root> [--details [--id RULE_ID]] [--json]")
        out.println(CANDIDATE_PREVIEW_USAGE)
        out.println("default: brief candidate list; --details: complete read-only review; --id requires --details or --preview")
        out.println("details uses one safe snapshot and rejects symbolic links; missing source is exported as null")
        return 0
    }
    val optionArgs=args.drop(1).filterNot { it=="--json" }
    if (args.isEmpty()) {
        out.println("missing <knowledge-root>")
        return 64
    }
    if (optionArgs.isNotEmpty()) {
        out.println("candidates accepts exactly one knowledge root")
        return 64
    }
    val loaded=try {
        FileKnowledgeRepository.load(Path.of(args[0]))
    } catch (exception:Exception) {
        val detail=exception.message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
        out.println("error loading knowledge: ${detail.ifEmpty { exception.javaClass.simpleName }}")
        return 2
    }
    if (loaded.violations.isNotEmpty()) {
        loaded.violations.sortedWith(compareBy({ it.ruleId },{ it.field })).forEach {
            out.println("error rule=${it.ruleId} field=${it.field} message=${it.message}")
        }
        return 2
    }
    val candidates=loaded.rules.filter { it.status==RuleStatus.CANDIDATE }.sortedBy { it.id }
    val jsonMode=args.contains("--json")
    if (jsonMode) {
        val mapper=JsonMapper.builder().build()
        val root=mapper.createObjectNode()
        root.put("schemaVersion",1)
        root.put("command","candidates")
        root.put("ok",true)
        val array=root.putArray("candidates")
        candidates.forEach { candidate ->
            array.addObject().apply {
                put("id",candidate.id)
                put("topic",candidate.topic)
                put("title",candidate.title)
                put("authority",candidate.authority.name.lowercase())
            }
        }
        out.println(mapper.writeValueAsString(root))
    } else {
        out.println("candidates=${candidates.size}")
        candidates.forEach { candidate ->
            out.println("candidate ${candidate.id} topic=${candidate.topic} title=${candidate.title}")
        }
    }
    return 0
}

private fun runApproveReject(args:List<String>,out:PrintStream,approve:Boolean):Int {
    val verb=if (approve) "approve" else "reject"
    if (args==listOf("--help")) {
        out.println("usage: knowledge-cli $verb <knowledge-root> --id RULE_ID --approver NAME "+
            "--role team_software_lead|overall_software_lead [--team N] [--expected-version SHA256]")
        out.println("Use knowledge.version from candidates --details or knowledgeVersion from candidates --preview to require the reviewed snapshot.")
        return 0
    }
    if (args.isEmpty()) {
        out.println("missing <knowledge-root>")
        return 64
    }
    val pairs=args.drop(1)
    if (pairs.size%2!=0) {
        out.println("$verb options must be flag-value pairs")
        return 64
    }
    val optionPairs=pairs.chunked(2)
    val allowed=setOf("--id","--approver","--role","--team","--expected-version")
    val unknown=optionPairs.firstOrNull { it[0] !in allowed }
    if (unknown!=null) {
        out.println("unknown $verb option: ${unknown[0]}")
        return 64
    }
    val duplicate=optionPairs.groupBy { it[0] }.entries.firstOrNull { it.value.size>1 }
    if (duplicate!=null) {
        out.println("duplicate $verb option: ${duplicate.key}")
        return 64
    }
    if (args.first().isBlank() || args.first().startsWith("--") || optionPairs.any { it[1].startsWith("--") }) {
        out.println("$verb requires a knowledge root and a value for each option")
        return 64
    }
    val values=optionPairs.associate { it[0] to it[1] }
    listOf("--id","--approver","--role").forEach { required ->
        if (required !in values) {
            out.println("missing $required")
            return 64
        }
    }
    if (values.getValue("--approver").isBlank()) {
        out.println("empty value for --approver")
        return 64
    }
    val role=when (values.getValue("--role")) {
        "overall_software_lead" -> ApproverRole.OVERALL_SOFTWARE_LEAD
        "team_software_lead" -> ApproverRole.TEAM_SOFTWARE_LEAD
        else -> {
            out.println("invalid value for --role: expected team_software_lead or overall_software_lead")
            return 64
        }
    }
    if (values["--team"]!=null && !org.ftckb.domain.RuleIdentity.isCanonicalTeam(values.getValue("--team"))) {
        out.println("invalid value for --team: expected digits only")
        return 64
    }
    val expectedVersion=values["--expected-version"]
    if (expectedVersion!=null && !Regex("[0-9a-f]{64}").matches(expectedVersion)) {
        out.println("invalid value for --expected-version: expected 64 lowercase hexadecimal characters")
        return 64
    }
    val id=values.getValue("--id")
    val approver=Approver(values.getValue("--approver"),role,values["--team"])
    val action=if (approve) RuleMutationAction.APPROVE else RuleMutationAction.REJECT
    fun refuse(reason:String):Int {
        out.println("$verb refused: $reason")
        return 2
    }
    val stale="knowledge changed; review the current rule before retrying"
    try {
        val workspace=KnowledgeWorkspace(Path.of(args.first()))
        val snapshot=workspace.snapshot()
        if (expectedVersion!=null && expectedVersion!=snapshot.version) return refuse(stale)
        if (!snapshot.valid) return refuse("invalid knowledge library; run ftckb validate before retrying")
        val rule=snapshot.rules.singleOrNull { it.id==id } ?: return refuse("rule not found: $id")
        if (rule.status!=RuleStatus.CANDIDATE) {
            return refuse("rule is not a candidate (status=${rule.status.name.lowercase()})")
        }
        val preview=workspace.preview(RuleMutationRequest(action,id,snapshot.version,approver=approver))
        workspace.apply(preview.previewId)
    } catch (failure:KnowledgeMutationException) {
        return refuse(when(failure.code) {
            "approval_denied" -> "approval is not authorized for rule authority and teams"
            "stale_preview" -> stale
            else -> "${failure.code}: ${failure.message}"
        })
    } catch (_:java.nio.file.InvalidPathException) {
        out.println("invalid <knowledge-root>")
        return 64
    }
    out.println(if (approve) "approved=$id" else "rejected=$id")
    return 0
}
