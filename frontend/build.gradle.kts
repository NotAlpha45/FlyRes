// Presentation layer: JavaFX boundaries on top of the backend facade.
plugins {
    application
    alias(libs.plugins.javafx)
    alias(libs.plugins.shadow)
}

javafx {
    version = libs.versions.javafx.get()
    modules("javafx.controls", "javafx.fxml")
}

dependencies {
    implementation(project(":backend"))
    implementation(libs.atlantafx)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.archunit.junit5)
    testRuntimeOnly(libs.junit.launcher)
}

application {
    mainClass = "com.flyres.ui.Launcher"
}

// Development runs show developer-only screens such as Components (ViewId.DEV_MODE_PROPERTY).
// The release JAR doesn't set it, so `java -jar FlyRes.jar` hides them; add -Dflyres.dev=true to show them.
tasks.named<JavaExec>("run") {
    systemProperty("flyres.dev", "true")
}

tasks.shadowJar {
    archiveFileName = "FlyRes.jar"
    manifest {
        attributes["Implementation-Title"] = "FlyRes"
        attributes["Implementation-Version"] = project.version
    }
    // INCLUDE so every META-INF/services file reaches the merge transformer.
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    mergeServiceFiles()
}
