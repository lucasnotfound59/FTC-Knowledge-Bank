package org.ftckb.cli

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.json.JsonMapper
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CandidatePreviewAcceptanceTest {
    @TempDir lateinit var temp:Path
    private val mapper=JsonMapper.builder().build()
    private val root=Path.of("..","..").toRealPath()
    private val knowledge=root.resolve("fixtures/candidates/preview")
    private val gate20827="team-20827.example-feed"
    private val gate16093="team-16093.example-feed"
    private val common=listOf("--team","20827","--season","2026-2027","--profile","command-based")
    private fun call(arguments:List<String>,exit:Int=0):String {
        val bytes=ByteArrayOutputStream()
        val code=runCli(arguments,PrintStream(bytes),auditDirectory=temp.resolve("audit"))
        val text=bytes.toString(Charsets.UTF_8)
        assertEquals(exit,code,text.take(1000))
        return text
    }
    private fun args(team:String="20827",base:Path=knowledge,patch:Path=root.resolve("fixtures/candidates/feed-$team.patch"))=
        listOf("candidates",base.toString(),"--preview","--team",team,"--season","2026-2027",
            "--profile","command-based","--diff",patch.toString())
    private fun json(arguments:List<String>,exit:Int=0):JsonNode {
        val text=call(arguments+"--json",exit)
        assertEquals(1,text.trimEnd().lines().size)
        val result=mapper.readTree(text)
        assertEquals("ftckb-candidate-preview",result["format"].asText())
        assertEquals(1,result["formatVersion"].asInt())
        assertEquals(exit==0,result["ok"].booleanValue())
        assertTrue(result["readOnly"].booleanValue())
        assertFalse(result["enforced"].booleanValue())
        assertFalse(result.has("schemaVersion"))
        return result
    }

    @Test fun `season examples report the right team's line without exposing patch text or approving anything`() {
        for ((team,id) in listOf("20827" to gate20827,"16093" to gate16093)) {
            val input=args(team)
            val first=json(input)
            assertEquals(first,json(input))
            val row=first["candidates"].single { it["ruleId"].asText()==id }
            assertEquals("add",row["effect"].asText())
            assertEquals("conditional_soft",row["signal"].asText())
            assertEquals(35,row["locations"].single()["line"].asInt())
            assertTrue(row["source"].asText().startsWith("teams/$team/"))
            assertEquals(first["candidates"].count { it["signal"].asText()=="conditional_soft" },first["matchedRules"].asInt())
            assertTrue(first["candidates"].none { it["ruleId"].asText().startsWith("team-") && !it["ruleId"].asText().startsWith("team-$team.") })
            assertFalse(first.toString().contains("readyForFeed"))
            assertFalse(first.toString().contains("elapsedSinceOpen"))
            val details=mapper.readTree(call(listOf("candidates",knowledge.toString(),"--details","--json","--id",id)))
            assertEquals(details["knowledge"]["version"],first["knowledgeVersion"])
            assertEquals("candidate",details["candidates"].single()["rule"]["status"].asText())
            val human=call(input+listOf("--id",id))
            assertTrue(human.contains("只读") && human.contains(id) && human.contains(":35"))
        }
        assertFalse(Files.exists(temp.resolve("audit")))
    }

    @Test fun `production team rules require a real check and cannot be decided a second time`() {
        val real=root.resolve("knowledge")
        val listed=mapper.readTree(call(listOf("candidates",real.toString(),"--details","--json")))
        assertTrue(listed["ok"].booleanValue())
        assertTrue(listed["candidates"].isEmpty)
        for ((team,id) in listOf("20827" to "team-20827.biobuzz-shoot-feed-gating",
            "16093" to "team-16093.biobuzz-gate-feed-timing")) {
            val input=args(team,real)
            assertEquals("not-candidate",json(input+listOf("--id",id),2)["error"]["code"].asText())
            val check=mapper.readTree(call(listOf("check",root.toString(),"--knowledge",real.toString())+input.drop(3)+"--json"))
            assertTrue(check["ok"].booleanValue())
            assertEquals(1,check["soft"].count { it["ruleId"].asText()==id })
            assertTrue(check["soft"].none { it["ruleId"].asText().contains(".example-") })
        }
    }

    @Test fun `selection explains mismatches and inherited command profiles`() {
        val selected=args()+listOf("--id",gate20827)
        val wrong=json(args("16093")+listOf("--id",gate20827))
        val row=wrong["candidates"].single()
        assertEquals("out_of_scope",row["effect"].asText())
        assertEquals(listOf("team"),row["exclusions"].map { it.asText() })
        assertEquals("not_evaluated",row["signal"].asText())
        val legacy=json(selected.map { if (it=="command-based") "ftclib-command" else it })
        assertEquals(listOf("command-based","ftclib-command"),legacy["profiles"].map { it.asText() })
        assertEquals(1,legacy["matchedRules"].asInt())
        val generic=json(selected.filterNot { it=="--profile" || it=="command-based" }+"--generic-profile")
        assertEquals(listOf("profile"),generic["candidates"].single()["exclusions"].map { it.asText() })
        assertEquals(0,generic["matchedRules"].asInt())
    }

    private fun synthetic(id:String,status:String="candidate",checks:Boolean=true):String {
        val rule="""
            schemaVersion: 4
            rules:
              - id: shared.$id
                topic: one-topic
                title: Example
                instruction: Review the test change.
                rationale: Fixture for individual comparison.
                status: $status
                authority: shared
                policyLevel: shared
                applicability: {teams: [], seasons: [], profiles: []}
                evidence:
                  - {type: git, repository: example/repo, commit: abcdef1, file: Demo.java, line: 1}
        """.trimIndent()+"\n"
        val approval=if (status=="approved") "    approval: {approver: reviewer, role: overall_software_lead, approvedAt: 2026-01-01T00:00:00Z}\n" else ""
        val check=if (checks) "    checks:\n      - {kind: path-forbidden, pattern: 'TeamCode/**', note: Review TeamCode.}\n" else ""
        return rule+approval+check
    }

    @Test fun `hard trials stay suggestions and a real conflict stops the entire preview`() {
        val base=Files.createDirectory(temp.resolve("library")).toRealPath()
        val initial=synthetic("first")
        val file=Files.writeString(base.resolve("first.yaml"),initial)
        val input=args(base=base)
        val hard=json(input)
        assertEquals("hard",hard["candidates"].single()["signal"].asText())
        assertEquals("path-forbidden",hard["candidates"].single()["locations"].single()["check"].asText())
        val check=mapper.readTree(call(listOf("check",root.toString(),"--knowledge",base.toString())+common+input.takeLast(2)+"--json"))
        assertTrue(check["ok"].booleanValue())
        assertTrue(check["violations"].isEmpty)
        Files.writeString(base.resolve("approved.yaml"),synthetic("existing","approved"))
        val tied=json(input)["candidates"].single()
        assertEquals("conflict",tied["effect"].asText())
        assertEquals("shared.existing",tied["currentRuleId"].asText())
        assertEquals("not_evaluated",tied["signal"].asText())
        Files.writeString(base.resolve("other.yaml"),synthetic("other","approved"))
        assertEquals("conflict",json(input,2)["error"]["code"].asText())
        assertEquals(initial,Files.readString(file))
        Files.writeString(base.resolve("invalid.yaml"),"invalid: [")
        assertEquals("invalid-knowledge",json(input,2)["error"]["code"].asText())
    }

    @Test fun `unconditional advice is separate from patch matches including an empty patch`() {
        val base=Files.createDirectory(temp.resolve("library")).toRealPath()
        Files.writeString(base.resolve("always.yaml"),synthetic("always",checks=false))
        val empty=Files.writeString(temp.resolve("empty.patch"),"")
        val result=json(args(base=base,patch=empty))
        assertEquals(0,result["matchedRules"].asInt())
        assertEquals(0,result["changedFiles"].asInt())
        assertEquals("unconditional_soft",result["candidates"].single()["signal"].asText())
    }

    @Test fun `malformed options invalid scopes and unreadable patches fail without partial output`() {
        val a=args()
        listOf(a.dropLast(2),a+"--preview",a+"--details",a+"--json",a+"--generic-profile",
            a+listOf("--profile","command-based"),a+listOf("--id","../rule"),a+listOf("--team","16093"),
            a+listOf("--work-mode","dev"),a.map { if (it=="2026-2027") "2026-2028" else it }
        ).forEach { assertEquals("usage",json(it,64)["error"]["code"].asText()) }
        assertEquals("context-required",json(a.filterNot { it=="--profile" || it=="command-based" },2)["error"]["code"].asText())
        assertEquals("invalid-context",json(a+listOf("--profile","rookiebot"),2)["error"]["code"].asText())
        assertEquals("not-found",json(a+listOf("--id","unknown.rule"),2)["error"]["code"].asText())
        assertEquals("not-candidate",json(args(base=root.resolve("knowledge"))+listOf("--id","global.test-utility-layout"),2)["error"]["code"].asText())
        val bad=temp.resolve("broken.patch")
        for (bytes in listOf(null,"private unparseable text".toByteArray(),byteArrayOf(0x80.toByte()),ByteArray(8*1024*1024+1))) {
            if (bytes!=null) Files.write(bad,bytes)
            val result=json(args(patch=bad),2)
            val expected=if (bytes!=null && bytes.size>8*1024*1024) "diff-too-large" else "invalid-diff"
            assertEquals(expected,result["error"]["code"].asText())
            assertFalse(result.has("candidates"))
            assertFalse(result.toString().contains("private unparseable text"))
        }
    }
}
