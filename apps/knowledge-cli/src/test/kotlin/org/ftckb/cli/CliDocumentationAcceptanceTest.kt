package org.ftckb.cli

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import org.ftckb.model.ProviderConfigLoader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CliDocumentationAcceptanceTest {
    @Test
    fun `dashboard recommendations use protected complete distributions with explicit boundaries`() {
        val root=Path.of("..","..").normalize()
        listOf("README.md","AGENTS.md","docs/dashboard.md").forEach { file ->
            val text=Files.readString(root.resolve(file))
            listOf("dashboard_runtime.py","--distribution","--knowledge","POSIX").forEach {
                assertTrue(text.contains(it),"$file: $it")
            }
            val commands=text.lineSequence().filter { it.trimStart().startsWith("apps/knowledge-cli/build/install/ftckb/bin/ftckb dashboard") }.toList()
            assertTrue(commands.isEmpty(),"$file still recommends a mutable launcher")
        }
        val guide=Files.readString(root.resolve("docs/dashboard.md"))
        listOf("SIGKILL","0700","NoClassDefFoundError","60284","不构建","不改配置/pin").forEach {
            assertTrue(guide.contains(it),it)
        }
        listOf(".agents/skills/ftckb-integrate/SKILL.md",
            ".agents/skills/ftckb-integrate/assets/project-skill/SKILL.md",
            ".agents/skills/ftckb-integrate/assets/AGENTS.block.md","docs/project-integration.md").forEach { file ->
            val text=Files.readString(root.resolve(file))
            listOf("nextSteps","helper","旧 pin").forEach { assertTrue(text.contains(it),"$file: $it") }
        }
    }

    @Test
    fun `AI workflow documentation uses CLI acceptance and optional human dashboard`() {
        val root=Path.of("..","..").normalize()
        listOf("README.md","AGENTS.md","docs/getting-started.md","docs/project-integration.md",
            ".agents/skills/ftckb-integrate/SKILL.md",
            ".agents/skills/ftckb-integrate/assets/project-skill/SKILL.md",
            ".agents/skills/ftckb-integrate/assets/AGENTS.block.md").forEach { file ->
            val text=Files.readString(root.resolve(file))
            assertTrue(text.contains("CLI"),file)
            assertTrue(text.contains("人"),file)
            assertFalse(text.contains("doctor → Dashboard 已连接"),file)
            assertFalse(text.contains("prepare → 目标实际 Dashboard 页面已连接"),file)
            assertFalse(text.contains("必须启动或复用当前知识库的 Dashboard"),file)
        }
    }

    @Test
    fun `public entry documentation uses v2 fields and explicit profile commands`() {
        val root=Path.of("..","..").normalize()
        for (file in listOf("docs/cli-agent.md","docs/handbook/installation.md")) {
            val text=Files.readString(root.resolve(file))
            listOf("--generic-profile","--profile command-based","不需要 API key","Robot Controller","Driver Station")
                .forEach { assertTrue(text.contains(it),"$file: $it") }
            val commands=text.lineSequence().filter { line ->
                line.contains("--team") && Regex("\\b(chat|serve|resolve|check)\\b").containsMatchIn(line)
            }.toList()
            assertTrue(commands.isNotEmpty(),file)
            commands.forEach { line ->
                assertTrue(line.contains("--profile ") || line.contains("--generic-profile"),"$file: $line")
            }
        }
        val cli=Files.readString(root.resolve("docs/cli-agent.md"))
        listOf("schemaVersion=2","profiles","excludedRules","overriddenRules","policyLevel",
            "effectiveLevel","authorities","winnerIds","context-required","invalid-context","ftckb check")
            .forEach { assertTrue(cli.contains(it),it) }
        listOf("schemaVersion（当前 1）","topic + authority + ruleIds")
            .forEach { assertFalse(cli.contains(it),it) }
    }

    @Test
    fun `installation profile counts match both teams current resolution`() {
        val root=Path.of("..","..").normalize()
        val text=Files.readString(root.resolve("docs/handbook/installation.md"))
        assertTrue(text.contains(ReleaseCatalog.summary))
        assertTrue(text.contains("validation=ok rules=${ReleaseCatalog.total}"))
        val mapper=ObjectMapper()
        for ((profile,counts) in mapOf("generic" to listOf(32,26,28,3),"simple-opmode" to listOf(32,26,28,3),
            "command-based" to listOf(44,47,39,4),"rookiebot" to listOf(44,38,40,3),"ftclib-command" to listOf(44,47,39,4))) {
            assertTrue(text.contains("| $profile | ${counts.joinToString(" | ")} |"),profile)
            val selections=if (profile=="generic") listOf("--generic-profile") else listOf("--profile",profile)
            for ((index,season) in listOf("2025-2026","2026-2027").withIndex()) {
                val activeByTeam=listOf("20827","16093").mapIndexed { teamIndex,team ->
                    val out=ByteArrayOutputStream()
                    assertEquals(0,runCli(listOf("resolve",root.resolve("knowledge").toString(),
                        "--team",team,"--season",season,"--json")+selections,PrintStream(out)))
                    val result=mapper.readTree(out.toString())
                    assertEquals(2,result["schemaVersion"].asInt())
                    assertEquals(if (index==0) counts[0] else counts[teamIndex+1],result["activeRules"].size(),"$profile/$team/$season")
                    if (index==1) assertEquals(counts[3],result["activeRules"].count { !it["checks"].isEmpty })
                    result["activeRules"].map { it["id"].asText() }
                }
                if (index==0) assertEquals(activeByTeam[0],activeByTeam[1],profile)
                else {
                    assertEquals(activeByTeam[0].filterNot { it.startsWith("team-") },
                        activeByTeam[1].filterNot { it.startsWith("team-") },profile)
                    for ((i,team) in listOf("20827","16093").withIndex()) {
                        val local=activeByTeam[i].filter { it.startsWith("team-") }
                        assertTrue(local.isNotEmpty() && local.all { it.startsWith("team-$team.biobuzz-") },profile)
                    }
                }
            }
        }
        listOf("rules=43","37 条 active","16093 为 31")
            .forEach { assertFalse(text.contains(it),it) }
    }

    @Test
    fun `release documents publish all version axes and profile aware governance`() {
        val root=Path.of("..","..").normalize()
        val readme=Files.readString(root.resolve("README.md"))
        listOf("**版本：${ReleaseCatalog.version}**",ReleaseCatalog.summary,"CLI 2.2.0","YAML v4","kernel JSON v2","项目接入协议 v2").forEach {
            assertTrue(readme.contains(it),it)
        }
        listOf("AGENTS.md","docs/kernel-contract.md","docs/handbook/resolution.md").forEach { file ->
            val text=Files.readString(root.resolve(file))
            listOf("OFFICIAL > GLOBAL > LOCAL > SHARED","--generic-profile","--profile command-based","excludedRules","overriddenRules").forEach {
                assertTrue(text.contains(it),"$file: $it")
            }
        }
        val schema=Files.readString(root.resolve("docs/handbook/rule-schema.md"))
        listOf("YAML v4","policyLevel","profiles","reviewTriggers").forEach { assertTrue(schema.contains(it),it) }
        val triggerSemantics=listOf(
            "空 `addedLinePatterns` 使 trigger 仅按路径触发",
            "多个 trigger 之间为 OR",
            "单个 trigger 内，路径约束和新增行模式约束必须同时满足"
        )
        listOf("docs/kernel-contract.md" to Files.readString(root.resolve("docs/kernel-contract.md")),
            "docs/handbook/rule-schema.md" to schema).forEach { (file,text) ->
            triggerSemantics.forEach { phrase -> assertTrue(text.contains(phrase),"$file: $phrase") }
        }
        val approval=Files.readString(root.resolve("docs/handbook/approval.md"))
        listOf("team→global","新的总软件负责人审批","旧审批","迁移台账").forEach { assertTrue(approval.contains(it),it) }

        val currentReleaseDocuments=listOf(
            "README.md","AGENTS.md","todolist.md","docs/project-integration.md",
            "docs/kernel-contract.md","docs/standardizer-check.md","docs/cli-agent.md",
            "docs/handbook/installation.md","docs/handbook/resolution.md","docs/handbook/rule-schema.md","docs/handbook/troubleshooting.md",
            "docs/website/integration-and-checks.md"
        )
        currentReleaseDocuments.forEach { file ->
            assertTrue(Files.readString(root.resolve(file)).contains(ReleaseCatalog.version),"$file: ${ReleaseCatalog.version}")
        }
        val properties=java.util.Properties()
        Files.newInputStream(root.resolve("gradle.properties")).use(properties::load)
        assertEquals(ReleaseCatalog.version,"V"+properties.getProperty("ftckbReleaseVersion"))
        val packagedReadme=Files.readString(Path.of("src/distribution/README.md"))
        assertTrue(ReleaseCatalog.version in packagedReadme)
        assertTrue("CLI $FTCKB_VERSION" in packagedReadme)
        assertTrue("${ReleaseCatalog.total} 条规则" in packagedReadme)
        val conditionalSoftText=currentReleaseDocuments.joinToString("\n") { file ->
            Files.readString(root.resolve(file))
        }
        listOf(
            "条件式 soft","reviewTriggers","退出码 0","退出码 1","Agent 必须向用户报告","6 条生效规则带硬检查",
            "global.test-utility-layout",
            "global.vendor-documented-build-dependencies",
            "build.dependencies.gradle",
            "第一方",
            "规则引擎不联网",
            "不是自动放行",
            "TeamCode/src/main/java/org/firstinspires/ftc/teamcode/tests/",
            "TeamCode/src/main/java/org/firstinspires/ftc/teamcode/utils/",
            "Knowledge Bank 自身用于验证 Kotlin/CLI 的 JUnit 测试"
        ).forEach { phrase ->
            assertTrue(conditionalSoftText.contains(phrase),phrase)
        }
        currentReleaseDocuments.forEach { file ->
            val text=Files.readString(root.resolve(file))
            listOf(
                "Limelight `regex-required` 的 `appliesTo` 当前是 `**/*.java`",
                "当前两条 Limelight regex-required",
                "这些规则当前都是 `candidate`"
            ).forEach { stale -> assertFalse(text.contains(stale),"$file: $stale") }
        }
        mapOf(
            "todolist.md" to listOf(
                "schemaVersion=1",
                "升级 YAML v4、kernel／项目接入 v2",
                "README 的 V0.3.1"
            ),
            "docs/website/integration-and-checks.md" to listOf("kernel schemaVersion 当前为 1")
        ).forEach { (file,staleClaims) ->
            val text=Files.readString(root.resolve(file))
            staleClaims.forEach { stale -> assertFalse(text.contains(stale),"$file: $stale") }
        }
        val roadmap=Files.readString(root.resolve("todolist.md"))
        listOf("${ReleaseCatalog.version} 基线","YAML v4、kernel JSON v2 与项目接入协议 v2","schemaVersion=2").forEach { current ->
            assertTrue(roadmap.contains(current),"todolist.md: $current")
        }
    }

    @Test
    fun `work mode documentation and runtime skill require explicit user designation`() {
        val root=Path.of("..","..").normalize()
        val contract=Files.readString(root.resolve("docs/kernel-contract.md"))
        listOf("--work-mode normal|test|dev","workMode","work-mode-test","--diff FILE","ephemeral").forEach {
            assertTrue(contract.contains(it),"docs/kernel-contract.md: $it")
        }
        val readme=Files.readString(root.resolve("README.md"))
        listOf("--work-mode","测试代码","dev").forEach { assertTrue(readme.contains(it),"README.md: $it") }
        val skill=Files.readString(root.resolve(".agents/skills/ftckb-integrate/assets/project-skill/SKILL.md"))
        listOf(
            "--work-mode normal|test|dev",
            "只有用户明确说明当前任务是测试代码或 dev 代码时才选择 test/dev",
            "不得根据文件名、路径、分支、依赖或代码外观推断",
            "测试代码优先实现用户的测试目的",
            "不需要先提交编码 plan",
            "work-mode-test",
            "global.test-utility-layout",
            "--diff FILE",
            "原有的 soft 保留",
            "逐项向用户报告降级提醒"
        ).forEach { phrase -> assertTrue(skill.contains(phrase),"project skill: $phrase") }
        val integration=Files.readString(root.resolve("docs/project-integration.md"))
        listOf("--work-mode","--diff").forEach { assertTrue(integration.contains(it),"docs/project-integration.md: $it") }
    }

    @Test
    fun `config example parses without secrets and names all three provider kinds`() {
        val path=Path.of("..","..","config","ftckb-config.example.yaml").normalize()
        val text=Files.readString(path)
        val config=ProviderConfigLoader.decode(text)

        assertEquals("deepseek",config.defaultProvider)
        listOf("deepseek","openai","custom").forEach { name ->
            assertTrue(config.providers.containsKey(name),name)
        }
        assertFalse(text.contains("sk-"))
        assertFalse(text.contains("Bearer"))
        assertFalse(Regex("(?i)api[_-]?key[\"']?\\s*[:=]\\s*[^\\s#]").containsMatchIn(text))
    }

    @Test
    fun `cli agent documentation names every command and states the safety boundaries`() {
        val text=Files.readString(Path.of("..","..","docs","cli-agent.md").normalize())

        listOf(
            "ftckb chat","--knowledge","--team","--season","--provider","--repo","--config","installDist",
            "/help","/mode ask","/mode edit","/undo","/discard","/diff","/save","/commit","/status","/exit"
        ).forEach { token -> assertTrue(text.contains(token),token) }
        listOf(
            "不创建、不切换分支",
            "只存内存",
            "不联网",
            "没有 Run 模式",
            "永不自动 commit/push/merge/rebase",
            ".env",
            "local.properties",
            "48,000",
            "<untrusted_context>",
            "approved_rule",
            "code_observation",
            "model_inference",
            "insufficient_evidence",
            "没有 Android Studio 界面"
        ).forEach { phrase -> assertTrue(text.contains(phrase),phrase) }
    }

    @Test
    fun `main entry help works without credentials`() {
        val out=ByteArrayOutputStream()

        assertEquals(0,runCli(listOf("chat","--help"),PrintStream(out)))
        assertEquals(0,runCli(listOf("eval","--help"),PrintStream(out)))

        val text=out.toString()
        assertTrue(text.contains("usage: knowledge-cli chat"))
        assertTrue(text.contains("usage: knowledge-cli eval"))
    }

    @Test
    fun `kernel help marks explicit profile selection as required`() {
        for (args in listOf(listOf("--help"),listOf("resolve","--help"),listOf("check","--help"))) {
            val out=ByteArrayOutputStream()
            assertEquals(0,runCli(args,PrintStream(out)))
            assertTrue(out.toString().contains("(--profile NAME [--profile NAME ...] | --generic-profile)"))
            assertFalse(out.toString().contains("[--profile NAME ... | --generic-profile]"))
        }
    }

    @Test
    fun `installDist launcher runs help without credentials`() {
        val script=Path.of("build","install","ftckb","bin","ftckb").normalize()
        assertTrue(Files.isRegularFile(script),"The test task must build its installDist prerequisite: $script")

        val process=ProcessBuilder(script.toString(),"chat","--help").start()
        val finished=process.waitFor(60,TimeUnit.SECONDS)
        assertTrue(finished,"launcher did not finish in time")
        assertEquals(0,process.exitValue())
        val output=process.inputStream.bufferedReader().readText()
        assertTrue(output.contains("usage: knowledge-cli chat"))
        assertFalse(output.contains("missing API key"))

        val version=ProcessBuilder(script.toString(),"--version").redirectErrorStream(true).start()
        assertTrue(version.waitFor(60,TimeUnit.SECONDS),"version command did not finish in time")
        assertEquals(0,version.exitValue())
        assertEquals("ftckb 2.2.0 (kernel contract schemaVersion 2)\n",version.inputStream.bufferedReader().readText())
    }
}
