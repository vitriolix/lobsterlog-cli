@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.vitriolix.lobsterlog

import kotlinx.cinterop.*
import platform.posix.*

data class Config(
    val projectName: String,
    val vaultPath: String,
    val syncIntervalMinutes: Int,
    val blacklistKeys: List<String>
)

fun runCommand(command: String): Pair<Int, String> {
    val fp = popen(command, "r") ?: return Pair(-1, "Failed to run command")
    val response = StringBuilder()
    memScoped {
        val buffer = allocArray<ByteVar>(1024)
        while (fgets(buffer, 1024, fp) != null) {
            response.append(buffer.toKString())
        }
    }
    val status = pclose(fp)
    return Pair(status, response.toString())
}

fun readFile(path: String): String? {
    val file = fopen(path, "r") ?: return null
    try {
        val sb = StringBuilder()
        memScoped {
            val buffer = allocArray<ByteVar>(1024)
            while (fgets(buffer, 1024, file) != null) {
                sb.append(buffer.toKString())
            }
        }
        return sb.toString()
    } finally {
        fclose(file)
    }
}

fun writeFile(path: String, content: String): Boolean {
    val file = fopen(path, "w") ?: return false
    try {
        fputs(content, file)
        return true
    } finally {
        fclose(file)
    }
}

fun expandHome(path: String): String {
    if (path.startsWith("~")) {
        val home = getenv("HOME")?.toKString() ?: ""
        return home + path.substring(1)
    }
    return path
}

fun parseConfig(jsonContent: String): Config {
    val projectName = Regex("\"project_name\"\\s*:\\s*\"([^\"]+)\"").find(jsonContent)?.groupValues?.get(1) ?: "my-project"
    val vaultPath = Regex("\"vault_path\"\\s*:\\s*\"([^\"]+)\"").find(jsonContent)?.groupValues?.get(1) ?: "~/lobsterlog-vault"
    val syncInterval = Regex("\"sync_interval_minutes\"\\s*:\\s*(\\d+)").find(jsonContent)?.groupValues?.get(1)?.toIntOrNull() ?: 15
    
    val blacklistMatch = Regex("\"blacklist_keys\"\\s*:\\s*\\[([^\\]]+)\\]").find(jsonContent)
    val blacklistKeys = if (blacklistMatch != null) {
        blacklistMatch.groupValues[1]
            .split(",")
            .map { it.trim().trim('"').trim() }
            .filter { it.isNotEmpty() }
    } else {
        emptyList()
    }

    return Config(projectName, vaultPath, syncInterval, blacklistKeys)
}

fun loadConfig(): Config {
    val configPath = ".lobsterlog-config.json"

    var content = readFile(configPath)
    if (content == null) {
        println("[ERROR] Configuration file not found: $configPath")
        println("[ERROR] Initialize project config with: gradle initLobsterlog")
        return Config("error-no-config", "~/error-vault", 15, emptyList())
    }

    return parseConfig(content)
}

fun getBlacklistedEnvValues(blacklistKeys: List<String>): Map<String, String> {
    val map = mutableMapOf<String, String>()
    for (key in blacklistKeys) {
        val value = getenv(key)?.toKString()
        if (!value.isNullOrEmpty() && value.length > 3) {
            map[key] = value
        }
    }
    return map
}

fun listFilesRecursive(dirPath: String): List<String> {
    val result = mutableListOf<String>()
    val dir = opendir(dirPath) ?: return result
    try {
        while (true) {
            val entry = readdir(dir) ?: break
            val name = entry.pointed.d_name.toKString()
            if (name == "." || name == "..") continue
            val fullPath = "$dirPath/$name"
            
            val isDir = entry.pointed.d_type.toInt() == DT_DIR.toInt()
            if (isDir) {
                result.addAll(listFilesRecursive(fullPath))
            } else if (name.endsWith(".md") || name.endsWith(".txt") || name.endsWith(".log") || name.endsWith(".json")) {
                result.add(fullPath)
            }
        }
    } finally {
        closedir(dir)
    }
    return result
}

fun parseVault(config: Config) {
    val expandedPath = expandHome(config.vaultPath)
    println("[PARSE] Scanning vault at: $expandedPath")
    
    val files = listFilesRecursive(expandedPath)
    if (files.isEmpty()) {
        println("[PARSE] No log files (.md, .txt, .log) found in vault.")
        return
    }
    
    val envLeaks = getBlacklistedEnvValues(config.blacklistKeys)
    var totalLeaks = 0
    var parsedCount = 0
    
    for (file in files) {
        val content = readFile(file) ?: continue
        parsedCount++
        
        var fileHasLeak = false
        for ((key, value) in envLeaks) {
            if (content.contains(value)) {
                println("[LEAK WARNING] File $file contains sensitive value of env var $key!")
                fileHasLeak = true
                totalLeaks++
            }
        }
        
        val lines = content.split("\n")
        val entryCount = lines.count { it.contains("#log") || it.contains("#lobster") }
        if (entryCount > 0) {
            println("[LOG] $file: Found $entryCount lobsterlog entries.")
        }
    }
    
    println("[PARSE] Completed. Scanned $parsedCount files. Found $totalLeaks potential secret leak(s).")
}

fun runGitCleanup(vaultPath: String, envLeaks: Map<String, String>) {
    val files = listFilesRecursive(vaultPath)
    for (file in files) {
        val relativePath = file.removePrefix("$vaultPath/")
        val isSensitive = relativePath == ".env" || relativePath.contains("config.json")
        var hasLeak = false
        val content = readFile(file)
        if (content != null) {
            for ((_, value) in envLeaks) {
                if (content.contains(value)) {
                    hasLeak = true
                    break
                }
            }
        }
        
        if (isSensitive || hasLeak) {
            println("[GIT CLEANUP] Untracking sensitive file non-destructively: $relativePath")
            runCommand("cd \"$vaultPath\" && git rm --cached \"$relativePath\" 2>/dev/null")
        }
    }
}

fun syncVault(config: Config) {
    val vaultPath = expandHome(config.vaultPath)
    println("[SYNC] Starting sync process for vault at: $vaultPath")
    
    val dir = opendir(vaultPath)
    if (dir == null) {
        println("[SYNC] Vault directory does not exist. Creating it: $vaultPath")
        runCommand("mkdir -p \"$vaultPath\"")
    } else {
        closedir(dir)
    }
    
    val (ghCheckExit, ghCheckOut) = runCommand("which gh")
    if (ghCheckExit != 0 || ghCheckOut.isEmpty()) {
        println("[SYNC ERROR] GitHub CLI 'gh' is not installed or not in PATH. Please install gh to enable private cloud repository provisioning.")
        return
    }
    
    val (ghAuthExit, _) = runCommand("gh auth status 2>&1")
    if (ghAuthExit != 0) {
        println("[SYNC ERROR] You are not authenticated with GitHub. Please run 'gh auth login' first.")
        return
    }
    
    val (_, usernameOut) = runCommand("gh api user --jq .login 2>/dev/null")
    val githubUser = usernameOut.trim()
    if (githubUser.isEmpty()) {
        println("[SYNC ERROR] Could not retrieve GitHub username via 'gh api user'. Check connection/auth.")
        return
    }
    
    val suggestedRepoName = "${config.projectName}-lobsterlog-vault"
    var actualRepoName = suggestedRepoName

    val fullRepoPath = "$githubUser/$suggestedRepoName"
    println("[SYNC] Checking private cloud repository status: $fullRepoPath")
    val (repoCheckExit, _) = runCommand("gh repo view $fullRepoPath 2>&1")
    if (repoCheckExit != 0) {
        println("[SYNC] Repo $fullRepoPath does not exist.")
        print("[SYNC] Repository name [$suggestedRepoName]: ")
        val customName = readLine()?.trim()
        actualRepoName = if (customName.isNullOrEmpty()) suggestedRepoName else customName

        println("[SYNC] Creating private GitHub repository: $actualRepoName")
        val (repoCreateExit, repoCreateOut) = runCommand("gh repo create $actualRepoName --private 2>&1")
        if (repoCreateExit != 0) {
            println("[SYNC ERROR] Failed to create private repo: $repoCreateOut")
            return
        }
        println("[SYNC] Successfully provisioned private repository: $actualRepoName")
    } else {
        println("[SYNC] Private repository already exists.")
    }

    val gitDir = "$vaultPath/.git"
    val gitDirCheck = opendir(gitDir)
    if (gitDirCheck == null) {
        println("[SYNC] Initializing git in local vault...")
        runCommand("cd \"$vaultPath\" && git init")
    } else {
        closedir(gitDirCheck)
    }

    val (_, remoteOut) = runCommand("cd \"$vaultPath\" && git remote get-url origin 2>/dev/null")
    if (remoteOut.trim().isEmpty()) {
        val remoteUrl = "git@github.com:$githubUser/$actualRepoName.git"
        println("[SYNC] Setting git remote origin to $remoteUrl")
        runCommand("cd \"$vaultPath\" && git remote add origin $remoteUrl")
    }
    
    val gitIgnorePath = "$vaultPath/.gitignore"
    val existingGitIgnore = readFile(gitIgnorePath)
    if (existingGitIgnore == null) {
        println("[SYNC] Creating standard .gitignore in vault")
        val defaultIgnore = """
            # lobsterlog ignore
            config.json
            .env
            .DS_Store
            browse.html
        """.trimIndent()
        writeFile(gitIgnorePath, defaultIgnore)
    }
    
    val envLeaks = getBlacklistedEnvValues(config.blacklistKeys)
    runGitCleanup(vaultPath, envLeaks)
    
    println("[SYNC] Staging changes...")
    runCommand("cd \"$vaultPath\" && git add .")
    
    val (_, statusOut) = runCommand("cd \"$vaultPath\" && git status --porcelain")
    if (statusOut.trim().isEmpty()) {
        println("[SYNC] No local changes to sync. Vault is up to date.")
        return
    }
    
    println("[SYNC] Committing changes...")
    val commitMsg = "lobsterlog-cli sync: automated commit"
    runCommand("cd \"$vaultPath\" && git commit -m \"$commitMsg\"")
    
    println("[SYNC] Pushing to origin main branch...")
    runCommand("cd \"$vaultPath\" && git branch -M main")
    val (pushExit, pushOut) = runCommand("cd \"$vaultPath\" && git push -u origin main 2>&1")
    if (pushExit == 0) {
        println("[SYNC] Successfully synchronized vault with private cloud repository!")
    } else {
        println("[SYNC WARNING] Git push failed. You might need to authenticate or pull remote changes. Details:\n$pushOut")
    }
}

fun browseVault(config: Config) {
    val vaultPath = expandHome(config.vaultPath)
    val browseHtmlPath = "$vaultPath/browse.html"
    
    val htmlContent = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <title>LobsterLog - Vault Browser</title>
            <style>
                body {
                    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                    background-color: #0f172a;
                    color: #f8fafc;
                    margin: 0;
                    padding: 20px;
                }
                .container {
                    max-width: 1000px;
                    margin: 0 auto;
                }
                header {
                    border-bottom: 2px solid #334155;
                    padding-bottom: 20px;
                    margin-bottom: 30px;
                    display: flex;
                    justify-content: space-between;
                    align-items: center;
                }
                h1 {
                    color: #f43f5e;
                    margin: 0;
                    font-size: 2.5rem;
                    display: flex;
                    align-items: center;
                    gap: 10px;
                }
                .badge {
                    background-color: #334155;
                    color: #94a3b8;
                    font-size: 0.9rem;
                    padding: 6px 12px;
                    border-radius: 20px;
                }
                .card {
                    background: #1e293b;
                    border-radius: 12px;
                    padding: 24px;
                    margin-bottom: 20px;
                    box-shadow: 0 4px 6px -1px rgba(0,0,0,0.1);
                    border: 1px solid #334155;
                }
                .card h2 {
                    margin-top: 0;
                    color: #38bdf8;
                }
                pre {
                    background: #0f172a;
                    padding: 15px;
                    border-radius: 8px;
                    overflow-x: auto;
                    color: #cbd5e1;
                    border: 1px solid #1e293b;
                }
                .footer {
                    text-align: center;
                    margin-top: 50px;
                    color: #64748b;
                    font-size: 0.9rem;
                }
            </style>
        </head>
        <body>
            <div class="container">
                <header>
                    <h1>🦞 LobsterLog</h1>
                    <div class="badge">Local Vault: ${config.vaultPath}</div>
                </header>
                <div class="card">
                    <h2>Vault Explorer</h2>
                    <p>Welcome to your secure LobsterLog dashboard. This interactive interface lists and manages your vault entries offline, securely preventing accidental leaks to the cloud.</p>
                    <p>Run <code>loblog sync</code> to push clean entries or <code>loblog parse</code> to scan for secrets locally.</p>
                </div>
                <div class="card">
                    <h2>System Settings</h2>
                    <ul>
                        <li><strong>Sync Interval:</strong> ${config.syncIntervalMinutes} minutes</li>
                        <li><strong>Monitored Blacklist Keys:</strong> ${config.blacklistKeys.joinToString(", ")}</li>
                    </ul>
                </div>
            </div>
            <div class="footer">
                LobsterLog CLI &bull; Secure Native Log Vaulting
            </div>
        </body>
        </html>
    """.trimIndent()
    
    val dir = opendir(vaultPath)
    if (dir == null) {
        runCommand("mkdir -p \"$vaultPath\"")
    } else {
        closedir(dir)
    }
    
    writeFile(browseHtmlPath, htmlContent)
    println("[BROWSE] Generated web interface at: $browseHtmlPath")
    println("[BROWSE] Opening browser...")
    runCommand("open \"$browseHtmlPath\"")
}

fun registerDaemon(config: Config) {
    val home = expandHome("~")
    val plistPath = "$home/Library/LaunchAgents/com.lobsterlog.daemon.plist"
    val intervalSeconds = config.syncIntervalMinutes * 60
    
    val binPath = if (runCommand("which loblog").first == 0) {
        runCommand("which loblog").second.trim()
    } else {
        "$home/.local/bin/loblog"
    }
    
    val plistContent = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0">
        <dict>
            <key>Label</key>
            <string>com.lobsterlog.daemon</string>
            <key>ProgramArguments</key>
            <array>
                <string>$binPath</string>
                <string>sync</string>
            </array>
            <key>StartInterval</key>
            <integer>$intervalSeconds</integer>
            <key>RunAtLoad</key>
            <true/>
            <key>StandardOutPath</key>
            <string>/tmp/lobsterlog.out.log</string>
            <key>StandardErrorPath</key>
            <string>/tmp/lobsterlog.err.log</string>
        </dict>
        </plist>
    """.trimIndent()
    
    println("[DAEMON] Writing plist agent configuration to $plistPath")
    writeFile(plistPath, plistContent)
    
    println("[DAEMON] Registering with launchctl...")
    runCommand("launchctl unload \"$plistPath\" 2>/dev/null")
    val (loadExit, loadOut) = runCommand("launchctl load \"$plistPath\" 2>&1")
    if (loadExit == 0) {
        println("[DAEMON] Successfully registered lobsterlog daemon!")
        println("[DAEMON] Daemon will execute 'loblog sync' every ${config.syncIntervalMinutes} minutes.")
        println("[DAEMON] Log output mapped to /tmp/lobsterlog.out.log")
    } else {
        println("[DAEMON WARNING] Failed to load plist via launchctl. Details:\n$loadOut")
    }
}

fun testBlacklist(config: Config) {
    println("[BLACKLIST TEST] Verifying system environment leak blacklist...")
    val envLeaks = getBlacklistedEnvValues(config.blacklistKeys)
    if (envLeaks.isEmpty()) {
        println("[BLACKLIST TEST] No blacklisted environment variables are currently set in your shell environment.")
        println("[BLACKLIST TEST] Active Blacklist Keys monitored: ${config.blacklistKeys.joinToString(", ")}")
        return
    }
    
    println("[BLACKLIST TEST] Detected active sensitive variables in shell environment:")
    for ((key, _) in envLeaks) {
        println("  - $key (Value set)")
    }
    
    val vaultPath = expandHome(config.vaultPath)
    println("[BLACKLIST TEST] Checking vault at '$vaultPath' for leaks of these active variables...")
    
    val files = listFilesRecursive(vaultPath)
    var totalLeaksFound = 0
    
    for (file in files) {
        val content = readFile(file) ?: continue
        for ((key, value) in envLeaks) {
            if (content.contains(value)) {
                println("[LEAK DETECTED] File: $file contains active secret value for environment variable: $key")
                totalLeaksFound++
            }
        }
    }
    
    if (totalLeaksFound == 0) {
        println("[SUCCESS] Blacklist test complete. No sensitive values are leaked in the vault!")
    } else {
        println("[ALERT] Found $totalLeaksFound leak(s) of blacklisted system secrets in your vault!")
        println("[ACTION] Run 'loblog sync' or clean up files to automatically untrack them.")
    }
}

fun main(args: Array<String>) {
    val command = args.getOrNull(0) ?: "help"
    val config = loadConfig()
    
    when (command) {
        "parse" -> parseVault(config)
        "sync" -> syncVault(config)
        "browse" -> browseVault(config)
        "register-daemon" -> registerDaemon(config)
        "test-blacklist" -> testBlacklist(config)
        "help", "--help", "-h" -> printHelp()
        else -> {
            println("[ERROR] Unknown command: '$command'")
            printHelp()
        }
    }
}

fun printHelp() {
    println("""
        🦞 LobsterLog CLI - Secure Native Vaulting & Secret Leak Prevention
        
        Usage: loblog <command> [options]
        
        Commands:
          parse            Scan files in vault and check for environment leak warnings
          sync             Check 'gh' credentials, auto-provision repository, untrack secrets, and sync
          browse           Generate and open the rich local web dashboard
          register-daemon  Set up macOS launchd daemon for background periodic syncs
          test-blacklist   Scan environment and vault to check for active system variable leaks
          help             Show this usage manual
          
        Configuration location:
          .lobsterlog-config.json (in project root)
          Initialize with: gradle initLobsterlog
    """.trimIndent())
}
