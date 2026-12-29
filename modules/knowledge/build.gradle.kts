plugins { alias(libs.plugins.kotlin.jvm) }

kotlin { jvmToolchain(21) }

tasks.named<Test>("test") {
    inputs.files(rootProject.fileTree("knowledge"))
}

dependencies {
    implementation(project(":modules:domain"))
    implementation(libs.snakeyaml.engine)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
