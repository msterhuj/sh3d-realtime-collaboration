plugins {
    java
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(21)
}

repositories {
    mavenCentral()
    exclusiveContent {
        forRepository {
            ivy {
                url = uri("https://downloads.sourceforge.net/project/sweethome3d/SweetHome3D")
                patternLayout { artifact("[module]-[revision]/[module]-[revision].[ext]") }
                metadataSources { artifact() }
            }
        }
        filter { includeGroup("com.eteks") }
    }
}

// SHA-256 of every downloaded artifact is pinned in gradle/verification-metadata.xml.
val sweetHome3D = configurations.create("sweetHome3D")
configurations.compileOnly { extendsFrom(sweetHome3D) }
configurations.testImplementation { extendsFrom(sweetHome3D) }

dependencies {
    sweetHome3D("com.eteks:SweetHome3D:7.5@jar")
    testImplementation(platform("org.junit:junit-bom:5.14.5"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.compileJava {
    options.release = 8
}

tasks.processResources {
    val version = project.version.toString()
    inputs.property("version", version)
    filesMatching("ApplicationPlugin.properties") { expand("version" to version) }
}

tasks.jar {
    archiveBaseName = "RealTimeCollaboration"
    archiveExtension = "sh3p"
}

tasks.test {
    useJUnitPlatform()
    val sh3p = tasks.jar.flatMap { it.archiveFile }
    inputs.file(sh3p)
    systemProperty("sh3drealtime.sh3p", sh3p.get().asFile.path)
    // Sweet Home 3D's macOS window and file code use them, as its launcher allows.
    jvmArgs("--add-exports=java.desktop/com.apple.eawt=ALL-UNNAMED", "--add-exports=java.desktop/com.apple.eio=ALL-UNNAMED")
    // No 7.6.1 jar is published: -Psh3dJars=<folder of an installed Sweet Home 3D's jars> tests against it.
    providers.gradleProperty("sh3dJars").orNull?.let {
        classpath = classpath - sweetHome3D + fileTree(it) { include("*.jar") }
    }
}

tasks.register("runTwoInstances") {
    group = "application"
    description = "Runs two isolated Sweet Home 3D instances (build/run/A and B) with the plug-in installed. " +
        "Uses the 7.5 jar, or the Sweet Home 3D executable given by -Psh3d=<path>."
    val sh3p = tasks.jar.flatMap { it.archiveFile }
    inputs.file(sh3p)
    val runDir = layout.buildDirectory.dir("run")
    val sh3dExecutable = providers.gradleProperty("sh3d")
    val javaExecutable = javaToolchains.launcherFor(java.toolchain).map { it.executablePath.asFile.path }
    val sh3dJar: FileCollection = sweetHome3D
    doLast {
        val plugin = sh3p.get().asFile
        val command = sh3dExecutable.map { listOf(it) }
            .getOrElse(listOf(javaExecutable.get(), "-jar", sh3dJar.singleFile.path))
        val processes = listOf("A", "B").map { name ->
            val dir = runDir.get().dir(name).asFile
            plugin.copyTo(dir.resolve("plugins/${plugin.name}"), overwrite = true)
            val log = dir.resolve("sh3d.log")
            logger.lifecycle("Instance $name: $log")
            val builder = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log)
            // Read by the JVM itself, so it also reaches an installed Sweet Home 3D launcher.
            builder.environment()["JAVA_TOOL_OPTIONS"] = listOf(
                "-Dcom.eteks.sweethome3d.singleInstance=false",
                "-Dcom.eteks.sweethome3d.preferencesFolder=$dir",
                "-Dcom.eteks.sweethome3d.applicationFolders=$dir",
            ).joinToString(" ")
            builder.start()
        }
        try {
            processes.forEach { it.waitFor() }
        } finally {
            processes.forEach { it.destroy() }
        }
    }
}
