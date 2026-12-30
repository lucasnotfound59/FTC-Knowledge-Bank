plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin { jvmToolchain(21) }
application { mainClass.set("org.ftckb.cli.MainKt"); applicationName="ftckb" }
tasks.named<JavaExec>("run") { workingDir(rootProject.projectDir) }
tasks.named<Test>("test") {
    dependsOn(tasks.named("installDist"))
    environment("FTCKB_AUDIT_DIR",layout.buildDirectory.dir("test-audit").get().asFile.absolutePath)
    // These acceptance tests exercise the checked-in catalog, guides and real JSON fixtures.
    inputs.files(rootProject.fileTree("knowledge"),rootProject.fileTree("fixtures/kernel"),
        rootProject.fileTree("fixtures/candidates"),rootProject.fileTree("docs"),
        rootProject.fileTree(".agents/skills/ftckb-integrate/assets"),
        rootProject.files("README.md","AGENTS.md","todolist.md","gradle.properties"))
}

// Keep the exact installDist layout used by project receipts. Only the downloadable
// archive bundles the curated knowledge, example patches and a standalone quickstart.
val releaseVersion=providers.gradleProperty("ftckbReleaseVersion").get()
tasks.register<Zip>("releaseZip") {
    group="distribution"
    description="Package the CLI, knowledge and offline candidate examples"
    archiveFileName.set("ftckb-$releaseVersion.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    isPreserveFileTimestamps=false
    isReproducibleFileOrder=true
    into("ftckb-$releaseVersion") {
        from(tasks.named("installDist")) {
            filesMatching("bin/ftckb") { permissions { unix("rwxr-xr-x") } }
        }
        from("src/distribution")
        from(rootProject.projectDir) {
            include("knowledge/**/*.yaml","knowledge/**/*.yml","knowledge/**/*.md","knowledge/**/*.yaml.example",
                "knowledge/examples/pedro/SafePedroAuto.java","fixtures/candidates/*.patch","fixtures/candidates/preview/**/*.yaml",
                "docs/kernel-contract.schema.json",
                "docs/kernel-contract.v1.schema.json","fixtures/kernel/*.json","config/ftckb-config.example.yaml")
        }
    }
}

dependencies {
    implementation(project(":modules:audit"))
    implementation(project(":modules:agent-runtime"))
    implementation(project(":modules:standardizer"))
    implementation(project(":modules:session-shell"))
    implementation(project(":modules:domain"))
    implementation(project(":modules:knowledge"))
    implementation(project(":modules:model-provider"))
    implementation(project(":modules:model-provider-openai-compatible"))
    implementation(project(":modules:repository-analysis"))
    implementation(project(":modules:tooling-git"))
    implementation(libs.jgit)
    implementation(libs.snakeyaml.engine)
    implementation(libs.jackson.databind)
    testImplementation(libs.jackson.databind)
    testImplementation(libs.jgit)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
