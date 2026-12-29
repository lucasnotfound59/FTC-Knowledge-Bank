package org.ftckb.cli

import com.fasterxml.jackson.databind.json.JsonMapper
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import org.ftckb.domain.Approver
import org.ftckb.domain.ApproverRole
import org.ftckb.domain.RuleStatus
import org.ftckb.knowledge.FileKnowledgeRepository
import org.ftckb.knowledge.KnowledgeMutationException
import org.ftckb.knowledge.KnowledgeWorkspace
import org.ftckb.knowledge.RuleMutationAction
import org.ftckb.knowledge.RuleMutationRequest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ApprovalTransactionTest {
    @TempDir lateinit var temp:Path
    private val id="team-20827.handoff"
    private val lead="审阅人 \"A\" \\ B's"
    private fun root(name:String="knowledge")=Files.createDirectory(temp.resolve(name)).toRealPath()
    private fun rule(ruleId:String=id,version:Int=4):String {
        val level=if (version==4) "    policyLevel: local\n" else ""
        val profiles=if (version==4) "      profiles: [command-based]\n" else ""
        val type=if (version==1) "" else "type: git, "
        return """
            - id: $ruleId
              topic: handoff
              title: 交接位置 🧭
              instruction: |-
                这些文字是样例。
                status: candidate
                - id: team-20827.handoff
              rationale: 只消费一次。
              status: candidate
              authority: team
        """.trimIndent().prependIndent("  ")+"\n"+level+
            "    applicability:\n      teams: ['20827']\n      seasons: ['2026-2027']\n"+profiles+
            "    evidence:\n      - {${type}repository: owner/repo, commit: abcdef1, file: src/Robot.java, line: 1}\n"
    }
    private fun document(version:Int=4)="schemaVersion: $version\nrules:\n"+rule(version=version)
    private fun decide(root:Path,action:String,team:String="20827",name:String=lead,options:List<String> =emptyList()):Pair<Int,String> {
        val out=ByteArrayOutputStream()
        val code=runCli(listOf(action,root.toString(),"--id",id,"--approver",name,
            "--role","team_software_lead","--team",team)+options,PrintStream(out))
        return code to out.toString()
    }

    @Test fun `approval targets only the exact rule ID and status field while retaining bytes and comments`() {
        val root=root()
        val prefix="# 头部\nschemaVersion: 4\nrules:\n"+rule(id.replace('.','-'))+"\n# 这一段需要审批\n"
        val middle=rule().replace("    status: candidate\n    authority","    status: \"candidate\" # 原注释\n    authority")
        val suffix="\n# 独立规则\n"+rule("team-20827.next").trimEnd()
        val original=(prefix+middle+suffix).replace("\n","\r\n")
        val file=Files.writeString(root.resolve("rules.yaml"),original)
        val before=FileKnowledgeRepository.load(root).rules
        assertEquals(0 to "approved=$id\n",decide(root,"approve"))
        val after=FileKnowledgeRepository.load(root)
        assertTrue(after.violations.isEmpty())
        val approval=after.rules[1].approval!!
        assertEquals(lead,approval.approver)
        assertEquals("20827",approval.team)
        assertEquals(before.map { if(it.id==id) it.copy(status=RuleStatus.APPROVED,approval=approval) else it },after.rules)
        val expected=original.replace("status: \"candidate\" # 原注释","status: approved # 原注释")
        val changed=Files.readString(file)
        val start=changed.indexOf("    approval:\r\n")
        assertTrue(start>=0)
        assertEquals(expected,changed.removeRange(start,changed.indexOf("    authority:",start)))
    }

    @Test fun `decisions on schema versions one to four preserve the original schema and body`() {
        for (version in 1..4) for (action in listOf("approve","reject")) {
            val root=root("$version-$action")
            val original=document(version)
            val file=Files.writeString(root.resolve("rules.yml"),original)
            val before=FileKnowledgeRepository.load(root).rules.single()
            assertEquals(2,decide(root,action,"16093").first)
            assertEquals(original,Files.readString(file))
            val (code,message)=decide(root,action)
            assertEquals(0,code,message)
            val after=FileKnowledgeRepository.load(root)
            assertTrue(after.violations.isEmpty())
            val updated=after.rules.single()
            val status=if(action=="approve") RuleStatus.APPROVED else RuleStatus.REJECTED
            assertEquals(before.copy(status=status,approval=updated.approval),updated)
            val saved=Files.readString(file)
            assertTrue(saved.startsWith("schemaVersion: $version\n"))
            if (action=="reject") {
                assertNull(updated.approval)
                assertEquals(original.replace("\n    status: candidate","\n    status: rejected"),saved)
            } else assertEquals(lead,updated.approval!!.approver)
            assertEquals(2,decide(root,action).first)
            assertEquals(saved,Files.readString(file))
        }
    }

    @Test fun `invalid sibling duplicate ID and unreadable YAML refuse both decisions without edits`() {
        val original=document()
        val root=root()
        val file=Files.writeString(root.resolve("rules.yaml"),original)
        val sibling=root.resolve("other.yml")
        for (invalid in listOf(original,original.replace(id,"team-20827.other").replace("交接位置 🧭","''"),"rules: [broken")) {
            Files.writeString(sibling,invalid)
            for (action in listOf("approve","reject")) {
                assertEquals(2,decide(root,action).first)
                assertEquals(original,Files.readString(file))
                assertEquals(invalid,Files.readString(sibling))
            }
        }
    }

    @Test fun `symlinks and missing identity arguments never change the knowledge library`() {
        val root=root()
        val path=Files.writeString(root.resolve("rules.yaml"),document())
        val alias=Files.createSymbolicLink(temp.toRealPath().resolve("alias"),root)
        for (action in listOf("approve","reject")) {
            assertEquals(2,decide(alias,action).first)
            assertEquals(64,decide(root,action,name="--role").first)
            assertEquals(document(),Files.readString(path))
        }
        val link=Files.createSymbolicLink(root.resolve("alias.yml"),path)
        for (action in listOf("approve","reject")) {
            assertEquals(2,decide(root,action).first)
            assertTrue(Files.isSymbolicLink(link))
            assertEquals(document(),Files.readString(path))
        }
    }

    @Test fun `approval preview becomes stale even when an unrelated file changes between steps`() {
        val root=root()
        val file=Files.writeString(root.resolve("rules.yaml"),document())
        val workspace=KnowledgeWorkspace(root)
        val preview=workspace.preview(RuleMutationRequest(RuleMutationAction.APPROVE,id,
            workspace.snapshot().version,approver=Approver(lead,ApproverRole.TEAM_SOFTWARE_LEAD,"20827")))
        assertTrue(preview.canApply)
        Files.writeString(root.resolve("new.yml"),document().replace(id,"team-20827.other"))
        assertEquals("stale_preview",assertThrows(KnowledgeMutationException::class.java) {
            workspace.apply(preview.previewId)
        }.code)
        assertEquals(document(),Files.readString(file))
    }

    @Test fun `a status alias pointing to another field cannot corrupt the candidate`() {
        val root=root()
        val original=document().replace("title: 交接位置 🧭","title: &value candidate")
            .replace("\n    status: candidate","\n    status: *value")
        val file=Files.writeString(root.resolve("rules.yaml"),original)
        assertTrue(FileKnowledgeRepository.load(root).violations.isEmpty())
        for (action in listOf("approve","reject")) {
            assertEquals(2,decide(root,action).first)
            assertEquals(original,Files.readString(file))
        }
    }

    @Test fun `review exports bind decisions to the complete library across CLI calls`() {
        val patch=Files.writeString(temp.resolve("review.patch"),"")
        for (action in listOf("approve","reject")) {
            val root=root(action)
            val file=Files.writeString(root.resolve("rules.yaml"),document())
            val sibling=Files.writeString(root.resolve("second.yml"),document().replace(id,"team-20827.other"))
            fun version():String {
                val out=ByteArrayOutputStream()
                val args=if (action=="approve") listOf("--details") else listOf("--preview","--team","20827",
                    "--season","2026-2027","--profile","command-based","--diff",patch.toString())
                val code=runCli(listOf("candidates",root.toString(),"--id",id,"--json")+args,PrintStream(out))
                assertEquals(0,code,out.toString())
                val response=JsonMapper.builder().build().readTree(out.toString())
                return if (action=="approve") response["knowledge"]["version"].asText() else response["knowledgeVersion"].asText()
            }
            val reviewed=listOf("--expected-version",version())
            val renamed=Files.move(sibling,root.resolve("moved.yml"))
            assertEquals(2,decide(root,action,options=reviewed).first)
            Files.move(renamed,sibling)
            Files.writeString(sibling,Files.readString(sibling)+"# added after review\n")
            assertEquals(2,decide(root,action,options=reviewed).first)
            val updated=listOf("--expected-version",version())
            val edited="# changed after review\n"+document()
            Files.writeString(file,edited)
            assertEquals(2,decide(root,action,options=updated).first)
            assertEquals(edited,Files.readString(file))
            assertEquals(0,decide(root,action,options=listOf("--expected-version",version())).first)
        }
    }

    @Test fun `an invalid or repeated expected version never falls back to current contents`() {
        val root=root()
        val file=Files.writeString(root.resolve("rules.yaml"),document())
        val option="--expected-version"
        val valid=KnowledgeWorkspace(root).snapshot().version
        val invalid=listOf(listOf(option),listOf(option,""),listOf(option," "),listOf(option,"A".repeat(64)),
            listOf(option,"a".repeat(63)),listOf(option,"g".repeat(64)),listOf(option,valid,option,valid))
        for (action in listOf("approve","reject")) for (args in invalid) {
            assertEquals(64,decide(root,action,options=args).first)
            assertEquals(document(),Files.readString(file))
        }
    }
}
