plugins {
    alias(libs.plugins.kotlin.jvm)
    id("org.jetbrains.intellij.platform") version "2.14.0"
}

kotlin { jvmToolchain(21) }
version = providers.gradleProperty("ftckbReleaseVersion").get()

// Bundle the knowledge base into the plugin jar so Ask/Edit work out of the box;
// users can override the root in settings to use a live knowledge checkout.
val knowledgeDir = rootProject.file("knowledge")
val bundledKnowledge = fileTree(knowledgeDir) {
    include("**/*.yaml", "**/*.yml", "**/*.md", "**/*.java", "**/*.example")
}
val knowledgeFileList = tasks.register("knowledgeFileList") {
    val outputDir = layout.buildDirectory.dir("generated/knowledgeResources")
    inputs.files(bundledKnowledge).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(outputDir)
    doLast {
        val files = bundledKnowledge.files
            .map { it.relativeTo(knowledgeDir).invariantSeparatorsPath }
            .sorted()
        check(files.any { it.endsWith(".yaml") || it.endsWith(".yml") }) { "No knowledge rules to package" }
        val out = outputDir.get().file("knowledge-file-list.txt").asFile
        out.parentFile.mkdirs()
        out.writeText(files.joinToString("\n"))
    }
}

tasks.processResources {
    from(bundledKnowledge)
    from(knowledgeFileList)
}

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

val localPlatformPath = providers.gradleProperty("localPlatformPath").orNull
dependencies {
    intellijPlatform {
        if (localPlatformPath == null) intellijIdea("2025.2.6.1")
        else {
            require(localPlatformPath.isNotBlank()) { "localPlatformPath must name an IDE installation" }
            local(rootProject.file(localPlatformPath))
        }
    }
    implementation(project(":modules:standardizer"))
    implementation(project(":modules:session-shell"))
    testImplementation(libs.jgit)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    // IntelliJ's test bootstrap loads org.junit.rules.TestRule even for Jupiter tests.
    testRuntimeOnly("junit:junit:4.13.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// v1 bundles its own kotlin-stdlib (the platform does not expose one on the compile
// classpath here). Known tradeoff, see docs/android-studio-plugin.md; revisit if runIde
// shows stdlib conflicts.

intellijPlatform {
    buildSearchableOptions = false

    pluginConfiguration {
        ideaVersion {
            sinceBuild = "252"
        }
    }
}

tasks {
    buildPlugin { archiveBaseName.set("ftckb-as") }
}
