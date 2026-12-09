// core: the normalised model and the plug points (ports).
// Rule: no vendor SDKs, no Spring, no HTTP clients. Plugins depend on core, never the reverse.
plugins {
    `java-library`
    `java-test-fixtures`
}

dependencies {
    // The contract test kit that every plugin's tests extend.
    testFixturesApi(platform("org.junit:junit-bom:${rootProject.extra["junitVersion"]}"))
    testFixturesApi("org.junit.jupiter:junit-jupiter-api")
    testFixturesApi("org.assertj:assertj-core:${rootProject.extra["assertjVersion"]}")
}
