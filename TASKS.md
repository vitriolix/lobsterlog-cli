# LobsterLog CLI - Development Tasks & Backlog

## ✅ Completed

- [x] Core Kotlin Native implementation (all 5 subcommands)
- [x] GitHub repo auto-provisioning with `gh` CLI
- [x] Secret leak detection and `git rm --cached` cleanup
- [x] macOS launchd daemon registration
- [x] Per-project config file (`.lobsterlog-config.json`)
- [x] Gradle task to initialize project config (`gradle initLobsterlog`)
- [x] Zsh tab-completion script
- [x] Native binary compilation (macOS x64/arm64)
- [x] Fix Kotlin/Gradle version compatibility
- [x] Create xcodebuild wrapper for command-line tools

## 🚀 Future Structural Backlog & Distribution Milestones

### Phase 1: Enhanced Verification & Testing
- [ ] Implement compilation test log verification
  - Proposal: Add `--verbose` flag to log build steps and timing
  - Proposal: Create structured test report output (JSON/YAML)
  - Proposal: Integrate with CI/CD to surface build issues early
- [ ] Add unit/integration tests for Core functions
  - Test config parsing with malformed JSON
  - Test vault scanning with various file types
  - Test GitHub auth and repo provisioning flows
- [ ] Create test harness for verifying secret detection

### Phase 2: Distribution & Installation
- [ ] Package as Homebrew formula
- [ ] Create installer script for first-time setup
- [ ] Support other platforms (Linux native builds)
- [ ] Publish release binaries to GitHub releases

### Phase 3: Advanced Features
- [ ] Web dashboard for vault browsing (expand current HTML stub)
- [ ] Scheduled sync via cron (alternative to launchd)
- [ ] Support multiple vaults per project
- [ ] Encryption for vault contents in transit
- [ ] Audit log of all sync operations

### Phase 4: Integration & Ecosystem
- [ ] Obsidian plugin for vault integration
- [ ] GitHub Actions integration
- [ ] Slack notifications on sync success/failure
- [ ] Support for different secret backends (AWS Secrets Manager, etc.)

## 🐛 Known Issues / Tech Debt

- Xcode command-line tools require `xcodebuild` wrapper (workaround implemented)
- JSON parsing uses regex instead of proper JSON library (acceptable for zero-deps constraint)
- Error handling could be more granular (currently exits with generic messages)

## 📝 Notes

- Air War 2142 is the primary test/demo project
- LobsterLog is designed to be project-agnostic via `project_name` config field
- All compilation happens natively via Kotlin Native (no JVM runtime needed)
