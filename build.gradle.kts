plugins {
    kotlin("multiplatform") version "2.1.0"
}

repositories {
    mavenCentral()
}

kotlin {
    macosX64 {
        binaries {
            executable {
                baseName = "loblog"
            }
        }
    }
    macosArm64 {
        binaries {
            executable {
                baseName = "loblog"
            }
        }
    }
}

val isArm = System.getProperty("os.arch") == "aarch64" || System.getProperty("os.arch") == "arm64"
val linkTask = if (isArm) "linkDebugExecutableMacosArm64" else "linkDebugExecutableMacosX64"
val targetName = if (isArm) "macosArm64" else "macosX64"

// Helper to wait for the compilation to be ready
val activeLinkTask = tasks.named(linkTask)
val binaryPath = layout.buildDirectory.file("bin/$targetName/debugExecutable/loblog.kexe")

tasks.register<Exec>("lobsterlogParse") {
    dependsOn(activeLinkTask)
    group = "lobsterlog"
    description = "Parses the vault logs using the compiled lobsterlog binary"
    executable = binaryPath.get().asFile.absolutePath
    args("parse")
}

tasks.register<Exec>("lobsterlogSync") {
    dependsOn(activeLinkTask)
    group = "lobsterlog"
    description = "Syncs the lobsterlog vault with the private cloud repository"
    executable = binaryPath.get().asFile.absolutePath
    args("sync")
}

tasks.register<Exec>("lobsterlogBrowse") {
    dependsOn(activeLinkTask)
    group = "lobsterlog"
    description = "Opens the web-based browse interface for lobsterlog"
    executable = binaryPath.get().asFile.absolutePath
    args("browse")
}

tasks.register<Exec>("lobsterlogRegisterDaemon") {
    dependsOn(activeLinkTask)
    group = "lobsterlog"
    description = "Registers the lobsterlog launchd daemon for periodic syncs"
    executable = binaryPath.get().asFile.absolutePath
    args("register-daemon")
}

tasks.register("lobsterlogInstallGlobal") {
    dependsOn(activeLinkTask)
    group = "lobsterlog"
    description = "Installs the lobsterlog binary globally to local bin directory"
    doLast {
        val destDir = File(System.getProperty("user.home") + "/.local/bin")
        if (!destDir.exists()) {
            destDir.mkdirs()
        }
        val destFile = File(destDir, "loblog")
        val sourceFile = binaryPath.get().asFile
        if (sourceFile.exists()) {
            sourceFile.copyTo(destFile, overwrite = true)
            destFile.setExecutable(true, false)
            println("Successfully installed loblog to ${destFile.absolutePath}")
            println("Make sure ${destDir.absolutePath} is in your PATH.")
        } else {
            error("Compiled binary not found at ${sourceFile.absolutePath}")
        }
    }
}

tasks.register<Exec>("lobsterlogTestBlacklist") {
    dependsOn(activeLinkTask)
    group = "lobsterlog"
    description = "Tests and validates system environment variables against the hard blacklist"
    executable = binaryPath.get().asFile.absolutePath
    args("test-blacklist")
}

tasks.register("initLobsterlog") {
    group = "lobsterlog"
    description = "Initialize .lobsterlog-config.json from template in project root"
    doLast {
        val templateFile = file("config.json.template")
        val configFile = file(".lobsterlog-config.json")

        if (!templateFile.exists()) {
            error("config.json.template not found in project root")
        }

        if (configFile.exists()) {
            println("Config file already exists: ${configFile.absolutePath}")
            println("Edit it manually if needed, or delete to reinitialize")
            return@doLast
        }

        templateFile.copyTo(configFile)
        println("Initialized: ${configFile.absolutePath}")
        println("Edit the file to set your project_name and other settings")
    }
}
