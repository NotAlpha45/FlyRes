subprojects {
    group = "com.flyres"
    version = "1.0.0"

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
// app's classpath or in FlyRes.jar. Layout uses PlantUML's own engines, ELK (Eclipse Layout Kernel) or
// Smetana, so no Graphviz install is needed.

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

val diagramFormat = providers.gradleProperty("diagramFormat").getOrElse("svg")
// SVG is what the design document embeds and what is committed; PNG previews stay out of git.
val diagramOutput: Directory = if (diagramFormat == "svg") layout.projectDirectory.dir("docs/diagrams/out")
                               else layout.buildDirectory.dir("diagram-preview").get()
val diagramSources = fileTree("docs/diagrams") { include("*.puml") }

/** True if a diagram picks its own layout engine with "!pragma layout …" (a command-line layout would override it). */
fun choosesOwnLayout(file: File) = file.readLines().any { it.trim().startsWith("!pragma layout") }

fun registerRender(name: String, layoutArgs: List<String>, ownLayout: Boolean) =
    tasks.register<JavaExec>(name) {
        val files = diagramSources.filter { choosesOwnLayout(it) == ownLayout }
        inputs.files(files)
        outputs.dir(diagramOutput)
        onlyIf { !files.isEmpty }
        classpath = plantuml
        mainClass = "net.sourceforge.plantuml.Run"
        argumentProviders.add(CommandLineArgumentProvider {
            listOf("-t$diagramFormat", "-charset", "UTF-8", "-stdrpt:1") + layoutArgs +
                    listOf("-o", diagramOutput.asFile.absolutePath) + files.files.sorted().map { it.absolutePath }
        })
    }

// Most diagrams use ELK; a diagram that sets "!pragma layout smetana" (e.g. the use-case diagram) keeps it.
val renderDiagramsElk = registerRender("renderDiagramsElk", listOf("-Playout=elk"), ownLayout = false)
val renderDiagramsOwnLayout = registerRender("renderDiagramsOwnLayout", emptyList(), ownLayout = true)

tasks.register("renderDiagrams") {
    group = "documentation"
    description = "Renders docs/diagrams/*.puml to SVG in docs/diagrams/out (-PdiagramFormat=png: previews in build/)."
    dependsOn(renderDiagramsElk, renderDiagramsOwnLayout)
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

tasks.register<Zip>("packageSubmission") {
    group = "distribution"
    description = "Builds the runnable FlyRes JAR and source archive, then packages both for submission."
    archiveFileName = "FlyRes-submission.zip"
    destinationDirectory = layout.buildDirectory.dir("distributions")
    // Task outputs, so Gradle builds the JAR and the source ZIP first.
    from(project(":frontend").tasks.named("shadowJar"))
    from(tasks.named("packageSource"))
    from("README.md")
    // Included once it has been exported at the final pass (docs/design/README.md).
    from("docs/design") { include("FlyRes-Design-Document.pdf") }
}
