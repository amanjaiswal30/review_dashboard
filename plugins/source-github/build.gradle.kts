plugins {
    `java-library`
}

dependencies {
    api(project(":core"))
    implementation("com.fasterxml.jackson.core:jackson-databind:${rootProject.extra["jacksonVersion"]}")
    testImplementation(testFixtures(project(":core")))
}
