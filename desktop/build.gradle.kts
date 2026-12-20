import java.util.Properties

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.openjfx.javafxplugin") version "0.1.0"
    application
}

group = "com.babyplayer"
// 与安卓端共用仓库根目录的 version.properties
val versionProps = Properties().apply {
    val file = rootProject.file("../version.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
version = versionProps.getProperty("versionName", "0.0.1")

repositories {
    mavenCentral()
}

javafx {
    version = "17.0.13"
    modules = listOf("javafx.controls", "javafx.media")
}

sourceSets {
    main {
        // 局域网遥控的纯 Kotlin 代码与 Android 版共用
        kotlin.srcDir("../shared/src/main/kotlin")
    }
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("com.babyplayer.desktop.MainKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-Xjvm-default=all")
    }
}

/** 打包成一个包含 Kotlin 运行时和 JavaFX 的可直接运行的 jar（jpackage 也会用到）。 */
tasks.register<Jar>("fatJar") {
    group = "distribution"
    description = "Build a self-contained runnable jar"
    archiveBaseName.set("BabyPlayer")
    archiveVersion.set("")
    destinationDirectory.set(layout.buildDirectory.dir("fat"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes(
            "Main-Class" to "com.babyplayer.desktop.MainKt",
            "Implementation-Title" to "BabyPlayer Desktop",
            "Implementation-Version" to project.version,
        )
    }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith("jar") }
            .map { zipTree(it) }
    })
    exclude(
        "META-INF/*.SF",
        "META-INF/*.DSA",
        "META-INF/*.RSA",
        "META-INF/INDEX.LIST",
        "META-INF/MANIFEST.MF",
        "module-info.class",
        "**/module-info.class",
    )
}
