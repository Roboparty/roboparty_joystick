import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.hot.reload)
}

group = "com.roboparty.preview"
version = "0.1.0"

kotlin {
    jvm()
    jvmToolchain(21)

    sourceSets {
        val jvmMain by getting {
            dependencies {
                implementation(project(":shared"))
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.ui)
                implementation(libs.compose.material.icons.extended)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.jamepad)
                implementation(compose.desktop.currentOs)
            }
        }
        val jvmTest by getting {
            dependencies {
                implementation(libs.junit)
            }
        }
    }
}


val buildDesktopNative by tasks.registering(Exec::class) {
    group = "build"
    description = "构建桌面原生 3D 库（Linux Mesa EGL/GLES3；Windows/macOS 为 ANGLE 占位，未验证）"
    val outDir = layout.buildDirectory.dir("native")
    val script = rootProject.layout.projectDirectory.file("desktop/scripts/build-native.sh").asFile
    val cppDir = rootProject.layout.projectDirectory.dir("app/src/main/cpp").asFile
    val includeDir = layout.projectDirectory.dir("native/include").asFile
    val javaHome = System.getProperty("java.home")
    inputs.file(script)
    inputs.file(cppDir.resolve("renderer.cpp"))
    inputs.dir(cppDir)
    inputs.dir(includeDir)
    outputs.file(outDir.map { it.file("librpstage.so") })
    doFirst { outDir.get().asFile.mkdirs() }
    commandLine(
        "bash",
        script.absolutePath,
        "--out",
        outDir.get().asFile.absolutePath,
        "--java-home",
        javaHome
    )
}

tasks.matching { it.name == "hotRunJvm" || it.name == "run" }.configureEach {
    dependsOn(buildDesktopNative)
}

compose.desktop {
    application {
        mainClass = "com.roboparty.desktop.MainKt"
        jvmArgs += listOf(
            "-Droboparty.native.dir=" + layout.buildDirectory.dir("native").get().asFile.absolutePath,
            "-Droboparty.assets.dir=" + rootProject.layout.projectDirectory.dir("app/src/main/assets").asFile.absolutePath
        )
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "RobopartyJoystickDesktop"
            packageVersion = "1.0.0"
        }
    }
}
