plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

application {
    mainClass = "com.gestorfinances.desktop.ServerKt"
}

// `:server:run` is for development only: the invented ledger, on the port and key Vite's proxy uses.
tasks.named<JavaExec>("run") {
    environment("SUMMA_KEY", "dev")
    args(rootDir.resolve("../.preview_tmp/summa-portfolio-demo.db").canonicalPath, "5184")
}

// The Java the packaged app carries, with only what the service uses. It needs a full JDK: Android
// Studio's has no `jlink`.
val runtimeJdk = javaToolchains.launcherFor {
    languageVersion = JavaLanguageVersion.of(21)
    vendor = JvmVendorSpec.ADOPTIUM
}
tasks.register<Exec>("runtime") {
    val output = layout.buildDirectory.dir("runtime").get().asFile
    outputs.dir(output)
    doFirst { output.deleteRecursively() }
    executable(runtimeJdk.get().metadata.installationPath.file("bin/jlink.exe").asFile)
    args(
        "--add-modules", "java.base,java.prefs,java.sql,jdk.httpserver,jdk.unsupported",
        "--generate-cds-archive", "--strip-debug", "--no-header-files", "--no-man-pages", "--compress", "zip-6", "--output", output,
    )
    // Some come read-only, and then the next package cannot be written over the last one.
    doLast { output.walkTopDown().forEach { it.setWritable(true) } }
}

// SQLite's own library beside the jars: from inside its jar it is unpacked again at every start.
distributions.main {
    contents {
        into("lib") {
            from({ zipTree(configurations.runtimeClasspath.get().first { it.name.startsWith("sqlite-jdbc") }) }) {
                include("org/sqlite/native/Windows/x86_64/sqlitejdbc.dll")
                eachFile { relativePath = RelativePath(true, *relativePath.segments.takeWhile { it != "org" }.toTypedArray(), name) }
                includeEmptyDirs = false
            }
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.sqldelight.sqlite.driver)
    implementation(libs.sqlite.jdbc)
    // Windows' own window to pick a folder.
    implementation(libs.lwjgl.core)
    implementation(libs.lwjgl.nfd)
    runtimeOnly(variantOf(libs.lwjgl.core) { classifier("natives-windows") })
    runtimeOnly(variantOf(libs.lwjgl.nfd) { classifier("natives-windows") })

    testImplementation(libs.junit)
}
