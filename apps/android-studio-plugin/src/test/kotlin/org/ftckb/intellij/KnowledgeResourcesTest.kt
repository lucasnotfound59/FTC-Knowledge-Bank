package org.ftckb.intellij

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import org.eclipse.jgit.api.Git
import org.ftckb.domain.RuleContext
import org.ftckb.knowledge.KnowledgeWorkspace
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class KnowledgeResourcesTest {
    @TempDir lateinit var temp:Path

    private val cache get()=temp.resolve("cache")
    private fun bundle(value:String)=mapOf(
        "knowledge-file-list.txt" to "official/rules.yaml\nteams/16093/team.yaml",
        "official/rules.yaml" to "rule",
        "teams/16093/team.yaml" to value
    )
    private fun extract(files:Map<String,String>)=
        KnowledgeResources.extract(cache) { files[it]?.byteInputStream() }

    @Test fun `a byte change without a rename gets a new directory and preserves the previous bundle`() {
        val first=extract(bundle("one"))
        val second=extract(bundle("two"))
        assertNotEquals(first,second)
        assertEquals("one",Files.readString(first.resolve("teams/16093/team.yaml")))
        assertEquals("two",Files.readString(second.resolve("teams/16093/team.yaml")))
        assertEquals(first,extract(bundle("one")))
        assertEquals(second,extract(bundle("two")))
    }

    @Test fun `missing resources invalid paths and duplicate names cannot create a partial cache`() {
        val files=bundle("source")
        assertThrows(IllegalStateException::class.java) { extract(files-"knowledge-file-list.txt") }
        assertThrows(IllegalStateException::class.java) { extract(files-"teams/16093/team.yaml") }
        for (names in listOf("", "guide.md", "../rule.yaml", "/absolute.yaml", "a\\b.yaml",
            "a//b.yaml","a/./b.yaml","official/rules.yaml\nofficial/rules.yaml")) {
            assertThrows(IllegalArgumentException::class.java) { extract(files+("knowledge-file-list.txt" to names)) }
        }
        assertFalse(Files.exists(cache))
        extract(files)
        assertThrows(IllegalStateException::class.java) { extract(files-"official/rules.yaml") }
    }

    @Test fun `edited partial extra or linked files cannot masquerade as a complete bundle`() {
        val files=bundle("source")
        val edited=extract(files)
        Files.writeString(edited.resolve("official/rules.yaml"),"user")
        val incomplete=extract(files)
        assertNotEquals(edited,incomplete)
        assertEquals("user",Files.readString(edited.resolve("official/rules.yaml")))
        Files.delete(incomplete.resolve("teams/16093/team.yaml"))
        val extra=extract(files)
        assertNotEquals(incomplete,extra)
        Files.writeString(extra.resolve("unexpected.yaml"),"local")
        val linked=extract(files)
        assertNotEquals(extra,linked)
        val outside=Files.writeString(temp.resolve("outside.yaml"),"rule")
        Files.delete(linked.resolve("official/rules.yaml"))
        Files.createSymbolicLink(linked.resolve("official/rules.yaml"),outside)
        val complete=extract(files)
        assertNotEquals(linked,complete)
        assertEquals("rule",Files.readString(outside))
        assertEquals("source",Files.readString(complete.resolve("teams/16093/team.yaml")))
        assertEquals(complete,extract(files))
    }

    @Test fun `simultaneous extraction publishes only complete cache directories`() {
        Executors.newFixedThreadPool(4).use { workers ->
            val results=List(8) { workers.submit<Path> { extract(bundle("same")) } }.map { it.get() }
            assertEquals(1,results.distinct().size)
            assertEquals("same",Files.readString(results.first().resolve("teams/16093/team.yaml")))
            assertEquals(1L,Files.list(cache).use { it.count() })
        }
    }

    private fun packaged()=KnowledgeResources.extract(cache) { javaClass.getResourceAsStream("/$it") }

    @Test fun `packaged resources contain both season catalogs and SolversLib`() {
        val directory=packaged()
        val snapshot=KnowledgeWorkspace(directory).snapshot()
        assertTrue(snapshot.valid,snapshot.loadErrors.toString())
        assertEquals(17,snapshot.rules.count { it.id.startsWith("team-20827.biobuzz-") })
        assertEquals(9,snapshot.rules.count { it.id.startsWith("team-16093.biobuzz-") })
        assertTrue(snapshot.rules.any { it.id=="global.solverslib-production-runtime" })
        assertTrue(Files.isRegularFile(directory.resolve("guides/architecture/biobuzz.md")))
    }

    @Test fun `project checks distinguish missing rules from hard findings and retain soft notices`() {
        val root=temp.toRealPath().resolve("repo")
        val context=RuleContext("20827","2026-2027",setOf("command-based"))
        val knowledge=packaged()
        assertNotNull(ProjectChecks.run(root,knowledge,context).error)
        Git.init().setDirectory(root.toFile()).call().use { git ->
            git.commit().setAllowEmpty(true).setMessage("init").setAuthor("Fixture","test@example.com")
                .setCommitter("Fixture","test@example.com").call()
            assertNotNull(ProjectChecks.run(root,Files.createDirectory(temp.toRealPath().resolve("empty")),context).error)
            val clean=ProjectChecks.run(root,knowledge,context)
            assertNull(clean.error,clean.error)
            assertTrue(clean.notices.none { it.kind=="hard" })
            assertTrue(clean.notices.any { it.kind=="soft" && it.ruleId=="global.solverslib-production-runtime" })
            Files.writeString(root.resolve("build.common.gradle"),"// example")
            val changed=ProjectChecks.run(root,knowledge,context)
            assertNull(changed.error,changed.error)
            assertTrue(changed.notices.any { it.kind=="hard" && it.describe().contains("build.common.gradle") })
        }
    }

    @Test fun `fresh settings require an explicit context and preserve previously saved values`() {
        val state=FtckbSettingsState()
        assertTrue(state.team.isBlank() && state.season.isBlank() && state.ruleProfile.isBlank())
        assertThrows(IllegalArgumentException::class.java) { state.validatedProfiles() }
        state.team="16093"
        state.season="2026-2028"
        assertThrows(IllegalArgumentException::class.java) { state.validatedProfiles() }
        state.season="2026-2027"
        assertThrows(IllegalArgumentException::class.java) { state.validatedProfiles() }
        state.ruleProfile="generic"
        assertEquals(emptySet<String>(),state.validatedProfiles())
        state.ruleProfile="ftclib-command"
        assertEquals(setOf("ftclib-command","command-based"),state.validatedProfiles())
        assertEquals("16093",state.team)
        assertEquals("2026-2027",state.season)
    }
}
