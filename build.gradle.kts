subprojects {
    group = "com.flyres"
    version = "0.1.0"

    repositories {
        mavenCentral()
    }

    pluginManager.withPlugin("java") {
        extensions.configure<JavaPluginExtension> {
            toolchain {
                languageVersion = JavaLanguageVersion.of(libs.versions.java.get())
            }
        }

        tasks.withType<JavaCompile>().configureEach {
            options.encoding = "UTF-8"
            options.compilerArgs.add("-Xlint:all,-serial")
        }

        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
        }
    }
}

// ---------- Design document diagrams (FLY-23) ----------
// PlantUML is a documentation tool only: it lives in its own configuration, so it is never on the
// app's classpath or in FlyRes.jar. Layout uses ELK (Eclipse Layout Kernel, pulled in with PlantUML),
// so no Graphviz install is needed.

repositories {
    mavenCentral()
}

val plantuml: Configuration by configurations.creating {
    // The root project has no Java plugin, so say which variant of each library to fetch (e.g. Guava's
    // JRE build, needed by ELK).
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                objects.named(TargetJvmEnvironment.STANDARD_JVM))
    }
}

dependencies {
    plantuml(libs.plantuml)
}

tasks.register<JavaExec>("renderDiagrams") {
    group = "documentation"
    description = "Renders docs/diagrams/*.puml to SVG in docs/diagrams/out (-PdiagramFormat=png: previews in build/)."
    val format = providers.gradleProperty("diagramFormat").getOrElse("svg")
    val sources = fileTree("docs/diagrams") { include("*.puml") }
    // SVG is what the design document embeds and what is committed; PNG previews stay out of git.
    val output = if (format == "svg") layout.projectDirectory.dir("docs/diagrams/out")
                 else layout.buildDirectory.dir("diagram-preview").get()
    inputs.files(sources)
    outputs.dir(output)
    classpath = plantuml
    mainClass = "net.sourceforge.plantuml.Run"
    args = listOf("-t$format", "-charset", "UTF-8", "-Playout=elk", "-stdrpt:1",
            "-o", output.asFile.absolutePath) + sources.files.sorted().map { it.absolutePath }
}

// Submission requirement: a zip of every .java file in the project.
tasks.register<Zip>("packageSource") {
    group = "distribution"
    description = "Zips all Java source files for submission."
    archiveFileName = "FlyRes-source.zip"
    destinationDirectory = layout.buildDirectory.dir("distributions")
    from(projectDir) {
        include("backend/src/**/*.java", "frontend/src/**/*.java")
    }
}
