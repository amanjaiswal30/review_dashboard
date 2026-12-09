import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    java
    id("org.springframework.boot") version "3.5.0"
    id("io.spring.dependency-management") version "1.1.7"
}

dependencies {
    implementation(project(":core"))

    // Bundled plugins. The app compiles only against core; plugins are found at runtime via ServiceLoader.
    runtimeOnly(project(":plugins:source-github"))
    runtimeOnly(project(":plugins:reviewer-comment-pattern"))
    runtimeOnly(project(":plugins:reviewer-check-annotations"))
    runtimeOnly(project(":plugins:notifier-log"))
    runtimeOnly(project(":plugins:notifier-webhook"))
    runtimeOnly(project(":plugins:reviewer-command"))
    runtimeOnly(project(":plugins:source-demo"))

    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-cache")
    implementation("com.github.ben-manes.caffeine:caffeine")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:2.8.9")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
}

// PropertiesLauncher lets extra plugin JARs be added at runtime:
//   java -Dloader.path=plugins-runtime -jar app/build/libs/app.jar
tasks.named<BootJar>("bootJar") {
    archiveFileName.set("review-dashboard.jar")
    manifest {
        attributes("Main-Class" to "org.springframework.boot.loader.launch.PropertiesLauncher")
    }
}

// Run from the repository root so config/ and .env are found.
tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    workingDir = rootProject.projectDir
}
