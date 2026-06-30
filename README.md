# 🦞 LobsterLog CLI

Secure native log vaulting, Obsidian-compatible local journal parsing, and automated zero-leak cloud synchronization. Built entirely in **Kotlin Native** with zero binary dependencies.

---

## 🏛️ Architectural Overview

LobsterLog CLI acts as a security gateway between your highly sensitive local markdown vaults/logs and your private remote repositories. It is compiled to a standalone CPU-optimized machine binary for maximum performance and security.

### Key Pillars
1. **Zero External Dependencies:** Built entirely with Kotlin Native and standard POSIX system integrations. Extremely fast startup and execution without JVM overhead.
2. **Leak-Prevention Blacklist:** Active inspection of configured environment variables (like API tokens, DB connections, and keys) prevents staging or pushing compromised files to the cloud.
3. **Self-Provisioning Cloud Syncer:** Automatically provisions and authenticates with your private cloud repository using the GitHub `gh` CLI.
4. **Seamless macOS Background Daemon:** Schedules local daemon plist synchronizations behind the scenes without user intervention.

---

## ⚙️ Project Structure

```
.
├── GEMINI.md               # Context & guidelines
├── README.md               # User manual & development guides
├── build.gradle.kts        # Kotlin DSL Multiplatform config
├── settings.gradle.kts     # Gradle settings configuration
├── config.json.template    # Base config template with standard leak blacklist
├── _loblog                 # Zsh tab-completion script profile
└── src
    └── nativeMain
        └── kotlin
            └── com
                └── lobsterlog
                    └── Main.kt    # Standard POSIX & core native entry loop
```

---

## 🚀 Setup & Installation

### Prerequisite Checklist
- **macOS (Intel/Apple Silicon)**
- **Java JDK (17+)** to run the Gradle build tool
- **GitHub CLI (`gh`)** for automated cloud repository provisioning (authenticated via `gh auth login`)

### Build Steps

1. **Compile the Native Executable:**
   ```bash
   ./gradlew assemble
   ```
   Gradle automatically identifies the host machine architecture (`macosX64` or `macosArm64`) and links the native binary.

2. **Run Tests and Validation Tasks:**
   Check the built targets and task behaviors with Gradle tasks:
   ```bash
   # Run the blacklist detection test
   ./gradlew lobsterlogTestBlacklist
   
   # Parse local files
   ./gradlew lobsterlogParse
   ```

3. **Install loblog Globally:**
   Deploy the binary into `~/.local/bin/loblog`:
   ```bash
   ./gradlew lobsterlogInstallGlobal
   ```
   Make sure `~/.local/bin` is added to your shell's `PATH`.

---

## 📂 Configuration

Each project using LobsterLog requires a `.lobsterlog-config.json` file in the project root. Initialize it with:

```bash
gradle initLobsterlog
```

This copies `config.json.template` to `.lobsterlog-config.json` in your project directory.

### `.lobsterlog-config.json` Spec
```json
{
  "project_name": "my-project",
  "vault_path": "~/lobsterlog-vault",
  "sync_interval_minutes": 15,
  "blacklist_keys": [
    "AWS_ACCESS_KEY_ID",
    "AWS_SECRET_ACCESS_KEY",
    "GITHUB_TOKEN"
  ]
}
```

---

## 🛠️ CLI Subcommand Usage

Once installed globally, use the `loblog` command:

```bash
# 1. Parse log directories and check for leaked secrets
loblog parse

# 2. Safely synchronize vault to private cloud with gh auto-provisioning
loblog sync

# 3. View your vault dashboard locally in your default web browser
loblog browse

# 4. Install macOS launchd background daemon agent
loblog register-daemon

# 5. Check active shell context leaks against blacklist
loblog test-blacklist
```

### Non-Destructive Secret Untracking
When `sync` is executed, LobsterLog runs a safety-loop that scans for active env leaks and sensitive filenames. If any staged or committed files contain those leak patterns, it automatically executes a non-destructive untracking cycle:
```bash
git rm --cached "<file>"
```
This preserves files on your local disk but prevents them from ever reaching GitHub.

---

## 🐚 Zsh Tab-Completion Setup

Enable full command autocomplete by placing the `_loblog` completion profile into a folder in your `$fpath`:

```bash
# Copy completion profile to standard directory
cp _loblog /usr/local/share/zsh/site-functions/_loblog

# Reinitialize completion system
autoload -Uz compinit && compinit
```

---

## 🧪 Testing and Development Workflow

### Useful Gradle Integration Tasks

- `./gradlew lobsterlogParse` - Executes the debug binary `parse` routine.
- `./gradlew lobsterlogSync` - Initiates the auto-provisioning GitHub sync check.
- `./gradlew lobsterlogBrowse` - Launches browser dashboard locally.
- `./gradlew lobsterlogRegisterDaemon` - Sets up launchctl background plists.
- `./gradlew lobsterlogTestBlacklist` - Runs validation on system environment leaks.
