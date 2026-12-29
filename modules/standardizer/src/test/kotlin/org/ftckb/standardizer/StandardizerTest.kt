package org.ftckb.standardizer

import java.nio.file.Files
import java.nio.file.Path
import org.eclipse.jgit.api.Git
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.ftckb.domain.KnowledgeRule
import org.ftckb.domain.RuleApplicability
import org.ftckb.domain.RuleAuthority
import org.ftckb.domain.RuleCheck
import org.ftckb.domain.RuleCheckKind
import org.ftckb.domain.RuleReviewTrigger
import org.ftckb.domain.RuleStatus

class StandardizerTest {
    private fun softRule(id:String,triggers:List<RuleReviewTrigger> =emptyList())=KnowledgeRule(
        id=id,
        topic=id.substringAfter('.').replace('.','-'),
        title=id,
        instruction="Review $id",
        rationale="Test conditional soft review.",
        status=RuleStatus.APPROVED,
        authority=RuleAuthority.SHARED,
        applicability=RuleApplicability(),
        evidence=emptyList(),
        reviewTriggers=triggers
    )

    private fun forbiddenPathRule(pattern:String)=softRule("shared.forbidden-path").copy(
        checks=listOf(RuleCheck(RuleCheckKind.PATH_FORBIDDEN,pattern,null,"Forbidden path"))
    )

    private fun forbiddenTextRule(pattern:String,glob:String)=softRule("shared.forbidden-text").copy(
        checks=listOf(RuleCheck(RuleCheckKind.REGEX_FORBIDDEN,pattern,glob,"Forbidden text"))
    )

    private fun repository(root:Path):Pair<Path,Git> {
        val repo=Files.createDirectory(root.resolve("repo"))
        Files.writeString(repo.resolve("tracked.txt"),"base\n")
        Files.writeString(repo.resolve("rename me.txt"),"same\n")
        Files.writeString(repo.resolve("delete.txt"),"delete\n")
        val git=Git.init().setDirectory(repo.toFile()).call()
        git.add().addFilepattern(".").call()
        git.commit().setMessage("base").call()
        return repo to git
    }

    @Test
    fun `collects staged unstaged untracked deletion empty and unicode paths`(@TempDir root:Path) {
        val (repo,git)=repository(root)
        git.use {
            Files.writeString(repo.resolve("build.common.gradle"),"staged\n")
            git.add().addFilepattern("build.common.gradle").call()
            Files.delete(repo.resolve("build.common.gradle"))
            Files.writeString(repo.resolve("tracked.txt"),"base\nunstaged\n")
            Files.writeString(repo.resolve("未跟踪 file.txt"),"new\n")
            Files.writeString(repo.resolve("empty.txt"),"")
            Files.delete(repo.resolve("delete.txt"))

            val changes=Standardizer.worktreeChanges(repo).associateBy { it.path }
            assertTrue("build.common.gradle" in changes)
            assertEquals(listOf(2 to "unstaged"),changes.getValue("tracked.txt").addedLines)
            assertEquals(listOf(1 to "new"),changes.getValue("未跟踪 file.txt").addedLines)
            assertTrue("empty.txt" in changes)
            assertTrue("delete.txt" in changes)
        }
    }

    @Test
    fun `pure rename reports both paths and mode only reports path`(@TempDir root:Path) {
        val (repo,git)=repository(root)
        git.use {
            Files.move(repo.resolve("rename me.txt"),repo.resolve("renamed 中文.txt"))
            repo.resolve("tracked.txt").toFile().setExecutable(true,false)
            val paths=Standardizer.worktreeChanges(repo).map { it.path }
            assertTrue("rename me.txt" in paths,paths.toString())
            assertTrue("renamed 中文.txt" in paths,paths.toString())
            assertTrue("tracked.txt" in paths,paths.toString())
        }
    }

    @Test
    fun `parser includes delete and rejects malformed patches`() {
        val deletion="""
            diff --git a/gone.txt b/gone.txt
            deleted file mode 100644
            --- a/gone.txt
            +++ /dev/null
            @@ -1 +0,0 @@
            -gone
        """.trimIndent()+"\n"
        assertEquals(listOf(Standardizer.DiffChange("gone.txt",emptyList())),Standardizer.parsePatch(deletion))
        assertThrows(IllegalArgumentException::class.java) { Standardizer.parsePatch("not a patch\n") }
        assertThrows(IllegalArgumentException::class.java) {
            Standardizer.parsePatch("diff --git a/a b/a\n--- a/a\n+++ b/a\n@@ broken\n")
        }
    }

    @Test
    fun `path forbidden blocks deletion and both sides of rename`() {
        val forbidden="TeamCode/src/test/java/org/firstinspires/ftc/teamcode/DriveTest.java"
        val canonical="TeamCode/src/main/java/org/firstinspires/ftc/teamcode/tests/DriveTest.java"
        val rule=forbiddenPathRule("TeamCode/src/test/**")
        val deletion=Standardizer.parsePatch("""
            diff --git a/$forbidden b/$forbidden
            deleted file mode 100644
            --- a/$forbidden
            +++ /dev/null
            @@ -1 +0,0 @@
            -class DriveTest {}
        """.trimIndent()+"\n")
        val renameAway=Standardizer.parsePatch("""
            diff --git a/$forbidden b/$canonical
            similarity index 100%
            rename from $forbidden
            rename to $canonical
        """.trimIndent()+"\n")
        val renameInto=Standardizer.parsePatch("""
            diff --git a/$canonical b/$forbidden
            similarity index 100%
            rename from $canonical
            rename to $forbidden
        """.trimIndent()+"\n")
        val modification=Standardizer.parsePatch("""
            diff --git a/$forbidden b/$forbidden
            --- a/$forbidden
            +++ b/$forbidden
            @@ -1 +1 @@
            -class DriveTest {}
            +class DriveTest { void changed() {} }
        """.trimIndent()+"\n")

        assertEquals(1,Standardizer.evaluate(listOf(rule),deletion).violations.size)
        assertEquals(1,Standardizer.evaluate(listOf(rule),renameAway).violations.size)
        assertEquals(1,Standardizer.evaluate(listOf(rule),renameInto).violations.size)
        assertEquals(1,Standardizer.evaluate(listOf(rule),modification).violations.size)
    }

    @Test
    fun `regex forbidden keeps legacy per line matching before joined blocks`() {
        val rule=softRule("shared.forbidden-import").copy(checks=listOf(RuleCheck(
            RuleCheckKind.REGEX_FORBIDDEN,
            "^\\s*import\\s+org\\.junit\\.Test;",
            "**/*.java",
            "JUnit imports are forbidden"
        )))
        val outcome=Standardizer.evaluate(listOf(rule),listOf(Standardizer.DiffChange(
            "TeamCode/src/main/java/org/firstinspires/ftc/teamcode/Vision.java",
            listOf(1 to "package org.firstinspires.ftc.teamcode;",2 to "import org.junit.Test;")
        )))

        assertEquals(1,outcome.violations.size)
        assertEquals(2,outcome.violations.single().line)
    }

    @Test
    fun `standalone globstars allow zero or more directories for every rule type`() {
        val files=listOf("build.dependencies.gradle","TeamCode/build.gradle.kts","other/build.gradle",
            "TeamCode/src/Drive.java","TeamCode/java/src/p/Drive.java","TeamCode/Drive.java","Drive.java")
        val changes=files.map { Standardizer.DiffChange(it,listOf(2 to "probe")) }
        val check=forbiddenTextRule("probe","**/*.gradle{,.kts}")
        val outcome=Standardizer.evaluate(listOf(check),changes)
        assertEquals(files.take(3),outcome.violations.map { it.path })
        val path=forbiddenPathRule("TeamCode/**/src/**/Drive.java")
        assertEquals(files.slice(3..4),Standardizer.evaluate(listOf(path),changes).violations.map { it.path })
        val required=path.copy(checks=listOf(RuleCheck(RuleCheckKind.PATH_REQUIRED,
            path.checks.single().pattern,null,"Expected path")))
        assertTrue(Standardizer.evaluate(listOf(required),changes.slice(3..3)).violations.isEmpty())
        val review=softRule("shared.java",listOf(RuleReviewTrigger(listOf("**/*.java"),listOf("probe"))))
        assertEquals(listOf(review.id),Standardizer.evaluate(listOf(review),changes.takeLast(1)).soft.map { it.first })
        assertTrue(Standardizer.evaluate(listOf(forbiddenPathRule("TeamCode**/Drive.java")),changes.takeLast(1))
            .violations.isEmpty())
        assertTrue(Standardizer.evaluate(listOf(forbiddenPathRule("{**/Drive.java,Other.java}")),changes.takeLast(1))
            .violations.isEmpty())
    }

    @Test
    fun `duplicate hits keep first advice without suppressing distinct checks rules or files`() {
        val root=forbiddenTextRule("bad","*.gradle")
        val check=root.checks.single()
        val overlapping=root.copy(checks=listOf(check,RuleCheck(check.kind,check.pattern,"**/*.gradle","Other advice"),
            RuleCheck(check.kind,"ba[d]",check.appliesTo,check.note)))
        val second=root.copy(id="shared.second")
        val changes=listOf("build.gradle","shared.gradle").map { Standardizer.DiffChange(it,listOf(3 to "bad")) }
        val violations=Standardizer.evaluate(listOf(overlapping,second),changes).violations
        assertEquals(6,violations.size)
        assertTrue(violations.all { it.detail==check.note })
        assertEquals(6,Standardizer.downgradeToSoft(violations).size)
    }

    @Test
    fun `joined matches keep line anchors inside the block without crossing unchanged lines`() {
        val rule=forbiddenTextRule("^import\\s+org\\.junit\\.Test;$","TeamCode/**/*.java")
        fun check(vararg lines:Pair<Int,String>)=Standardizer.evaluate(listOf(rule),listOf(
            Standardizer.DiffChange("TeamCode/src/Drive.java",lines.toList())
        )).violations
        val first=1 to "package example;"
        val imported=2 to "import"
        val junit="    org.junit.Test;"
        assertEquals(2,check(first,imported,3 to junit,4 to "class Drive {}").single().line)
        assertTrue(check(first,imported,4 to junit).isEmpty())
        assertTrue(check(first,2 to "// import",3 to junit).isEmpty())
    }

    @Test
    fun `staged multiline findings survive different working lines but never join the two views`(@TempDir root:Path) {
        val rule=forbiddenTextRule("testImplementation\\(\\s*'junit:","TeamCode/build.gradle")
        val (repo,git)=repository(root)
        git.use {
            val file=Files.createDirectory(repo.resolve("TeamCode")).resolve("build.gradle")
            Files.writeString(file,"testImplementation(\n    'junit:junit:4.13.2')\n")
            git.add().addFilepattern("TeamCode/build.gradle").call()
            Files.writeString(file,"zzz(\n    'other:lib:1.0')\n")
            fun hits()=Standardizer.evaluate(listOf(rule),Standardizer.worktreeChanges(repo)).violations
            assertEquals(1,hits().single().line)
            Files.writeString(file,"testImplementation(\n")
            git.add().addFilepattern("TeamCode/build.gradle").call()
            Files.writeString(file,"anotherCall(\n    'junit:junit:4.13.2')\n")
            assertTrue(hits().isEmpty())
        }
    }

    @Test
    fun `plain unified and no-prefix Git patches preserve the first directory`() {
        val path="TeamCode/src/test/Drive.java"
        for (prefix in listOf("","diff --git $path $path\n")) {
            val patch=prefix+"--- $path\n+++ $path\n@@ -1 +1 @@\n-before\n+after\n"
            assertEquals(listOf(Standardizer.DiffChange(path,listOf(1 to "after"))),Standardizer.parsePatch(patch))
        }
        val mode="diff --git $path $path\nold mode 100644\nnew mode 100755\n"
        assertEquals(listOf(Standardizer.DiffChange(path,emptyList())),Standardizer.parsePatch(mode))
        val chinese="TeamCode/视觉 1.java"
        val added="--- /dev/null\n+++ $chinese\n@@ -0,0 +1 @@\n+// 测试\n"
        assertEquals(listOf(Standardizer.DiffChange(chinese,listOf(1 to "// 测试"))),Standardizer.parsePatch(added))
    }

    @Test
    fun `modified rename checks both paths but a copy only touches the destination`() {
        val before="TeamCode/src/test/Vision.java"
        val after="TeamCode/src/main/Vision.java"
        fun moved(operation:String)=Standardizer.parsePatch("""
            diff --git $before $after
            similarity index 80%
            $operation from $before
            $operation to $after
            --- $before
            +++ $after
            @@ -2 +2 @@
            -before
            +after
        """.trimIndent()+"\n")
        val target=Standardizer.DiffChange(after,listOf(2 to "after"))
        assertEquals(listOf(target,Standardizer.DiffChange(before,emptyList())),moved("rename"))
        assertEquals(listOf(target),moved("copy"))
    }

    @Test
    fun `headers alone or additions outside a hunk cannot stand in for a valid patch`() {
        val header="diff --git a/Drive.java b/Drive.java\n--- a/Drive.java\n+++ b/Drive.java\n"
        for (body in listOf("","+import org.junit.Test;\n","+other\n@@ -1 +1 @@\n-before\n+after\n")) {
            assertThrows(IllegalArgumentException::class.java) { Standardizer.parsePatch(header+body) }
        }
        val emptyFile="diff --git a/empty b/empty\nnew file mode 100644\nindex 0000000..e69de29\n"
        assertEquals(listOf(Standardizer.DiffChange("empty",emptyList())),Standardizer.parsePatch(emptyFile))
    }

    @Test
    fun `traditional patches separate files without mistaking hunk data for headers`() {
        val patch="""
            --- TeamCode/Drive.java
            +++ TeamCode/Drive.java
            @@ -1 +1 @@
            --- before
            +++ after
            @@ -8,2 +8,3 @@
             context
            -old
            +new
            +last
            --- build.common.gradle
            +++ build.common.gradle
            @@ -0,0 +1 @@
            +change
        """.trimIndent()+"\n"
        val expected=listOf(
            Standardizer.DiffChange("TeamCode/Drive.java",listOf(1 to "++ after",9 to "new",10 to "last")),
            Standardizer.DiffChange("build.common.gradle",listOf(1 to "change"))
        )
        assertEquals(expected,Standardizer.parsePatch(patch))
        assertEquals(expected,Standardizer.parsePatch(patch.replace("\n","\r\n")))
        assertThrows(IllegalArgumentException::class.java) { Standardizer.parsePatch(patch.substringBefore("+change")) }
    }

    @Test
    fun `review locations prefer the earliest actual line and retain path only deletions`() {
        val rule=softRule("shared.preview",listOf(
            RuleReviewTrigger(listOf("**/*Scheduler.java"),emptyList()),
            RuleReviewTrigger(listOf("TeamCode/**/*.java","**/Drive.java"),listOf("start","stop")),
            RuleReviewTrigger(listOf("TeamCode/**/*.java"),listOf("setup"))
        ))
        val changes=listOf(
            Standardizer.DiffChange("TeamCode/OldScheduler.java",emptyList()),
            Standardizer.DiffChange("other/Unrelated.java",listOf(1 to "stop()")),
            Standardizer.DiffChange("TeamCode/Drive.java",listOf(2 to "noop()",7 to "start()")),
            Standardizer.DiffChange("Scheduler.java",emptyList()),
            Standardizer.DiffChange("TeamCode/CoreScheduler.java",listOf(2 to "setup()",4 to "stop()")),
            Standardizer.DiffChange("TeamCode/Drive.java",listOf(3 to "setup()"))
        )
        val expected=listOf("Scheduler.java" to null,"TeamCode/CoreScheduler.java" to 2,
            "TeamCode/Drive.java" to 3,"TeamCode/OldScheduler.java" to null)
        assertEquals(expected,Standardizer.reviewLocations(rule,changes))
        assertEquals(expected,Standardizer.reviewLocations(rule,changes.reversed()))
        for (change in changes) {
            val locations=Standardizer.reviewLocations(rule,listOf(change))
            assertEquals(locations.isNotEmpty(),Standardizer.evaluate(listOf(rule),listOf(change)).soft.isNotEmpty())
        }
        assertTrue(Standardizer.reviewLocations(softRule("shared.unconditional"),changes).isEmpty())
    }

    @Test
    fun `review triggers emit soft only for matching added lines`() {
        val always=softRule("shared.always")
        val triggered=softRule("shared.limelight",listOf(RuleReviewTrigger(
            listOf("**/*.java"),
            listOf("\\bLLResult\\b","\\.getLatestResult\\s*\\(")
        )))
        val unrelated=listOf(Standardizer.DiffChange(
            "TeamCode/src/main/java/example/DriveSubsystem.java",listOf(10 to "motor.setPower(power);")
        ))
        val relevant=listOf(Standardizer.DiffChange(
            "TeamCode/src/main/java/example/Vision.java",listOf(7 to "LLResult result=limelight.getLatestResult();")
        ))

        assertEquals(listOf("shared.always"),Standardizer.evaluate(listOf(triggered,always),unrelated).soft.map { it.first })
        assertEquals(
            listOf("shared.always","shared.limelight"),
            Standardizer.evaluate(listOf(triggered,always),relevant).soft.map { it.first }
        )
    }

    @Test
    fun `dev downgrade keeps rule check path line pattern and detail deterministically`() {
        val violations=listOf(
            Standardizer.Violation("shared.b","regex-forbidden","TeamCode/B.java",7,"pat-b","detail b"),
            Standardizer.Violation("shared.a","path-forbidden","build.common.gradle",1,"build.common.gradle","detail a"),
            Standardizer.Violation("shared.a","regex-required","TeamCode/A.java",3,"pat-a","detail a2"),
            Standardizer.Violation("shared.c","path-required",null,null,"TeamCode/required/**","detail c")
        )

        assertEquals(
            listOf(
                "shared.a" to "work-mode=dev; downgraded hard check=regex-required path=TeamCode/A.java line=3 pattern=pat-a detail=detail a2",
                "shared.a" to "work-mode=dev; downgraded hard check=path-forbidden path=build.common.gradle line=1 pattern=build.common.gradle detail=detail a",
                "shared.b" to "work-mode=dev; downgraded hard check=regex-forbidden path=TeamCode/B.java line=7 pattern=pat-b detail=detail b",
                "shared.c" to "work-mode=dev; downgraded hard check=path-required pattern=TeamCode/required/** detail=detail c"
            ),
            Standardizer.downgradeToSoft(violations)
        )
        assertEquals(
            Standardizer.downgradeToSoft(violations),
            Standardizer.downgradeToSoft(violations.reversed())
        )
        assertTrue(Standardizer.downgradeToSoft(emptyList()).isEmpty())
    }

    @Test
    fun `path-only triggers and duplicate matches emit one sorted soft entry`() {
        val pathOnly=softRule("shared.z-rule",listOf(RuleReviewTrigger(listOf("TeamCode/**"),emptyList())))
        val repeated=softRule("shared.a-rule",listOf(
            RuleReviewTrigger(listOf("**/*.java"),listOf("LLResult")),
            RuleReviewTrigger(listOf("**/Vision.java"),listOf("getLatestResult"))
        ))
        val changes=listOf(Standardizer.DiffChange(
            "TeamCode/src/main/java/example/Vision.java",
            listOf(1 to "LLResult result=limelight.getLatestResult();")
        ))

        assertEquals(
            listOf("shared.a-rule","shared.z-rule"),
            Standardizer.evaluate(listOf(pathOnly,repeated),changes).soft.map { it.first }
        )
    }
}
