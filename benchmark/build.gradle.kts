plugins {
    application
}

dependencies {
    implementation(project(":core"))
    implementation("com.fasterxml.jackson.core:jackson-databind:${rootProject.extra["jacksonVersion"]}")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310:${rootProject.extra["jacksonVersion"]}")
    implementation("org.yaml:snakeyaml:2.4")

    // Same plugins as the app, found at runtime through ServiceLoader.
    runtimeOnly(project(":plugins:source-github"))
    runtimeOnly(project(":plugins:source-demo"))
    runtimeOnly(project(":plugins:reviewer-comment-pattern"))
    runtimeOnly(project(":plugins:reviewer-check-annotations"))
    runtimeOnly(project(":plugins:reviewer-command"))

    testImplementation(testFixtures(project(":core")))
}

application {
    mainClass.set("dev.reviewlens.benchmark.Benchmark")
}

// Run from the repository root so config/, examples/ and .env are found.
tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
}
