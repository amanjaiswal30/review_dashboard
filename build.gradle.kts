// Shared build settings for every module.
// Library versions live here so plugins and the app stay in step.

extra["jacksonVersion"] = "2.18.2"
extra["junitVersion"] = "5.11.4"
extra["assertjVersion"] = "3.26.3"

subprojects {
    group = "dev.reviewlens"
    version = "0.1.0-SNAPSHOT"

    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain.languageVersion.set(JavaLanguageVersion.of(21))
        }

        dependencies {
            "testImplementation"(platform("org.junit:junit-bom:${rootProject.extra["junitVersion"]}"))
            "testImplementation"("org.junit.jupiter:junit-jupiter")
            "testImplementation"("org.assertj:assertj-core:${rootProject.extra["assertjVersion"]}")
            "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
        }

        tasks.withType<JavaCompile> {
            options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-serial", "-Xlint:-processing", "-parameters"))
            options.encoding = "UTF-8"
        }

        tasks.withType<Test> {
            useJUnitPlatform()
            testLogging { events("failed"); showStandardStreams = false }
        }
    }

    repositories {
        mavenCentral()
    }
}
