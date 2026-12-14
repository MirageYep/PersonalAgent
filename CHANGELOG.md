# Changelog

All notable changes are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

### Added
- Phase 0 project scaffolding: Gradle 9.9.4 wrapper, version catalog, single `:app` module (Kotlin 2.4.21, AGP 9.5.3,
  Compose BOM 2026.12.00, Hilt), placeholder screen in English and Simplified Chinese.
- Tests: JVM smoke test, Robolectric Compose tests (en, zh-CN, SDK 37), package-layering `ArchitectureTest`,
  en/zh-CN string parity test.
- Tooling: Spotless + ktlint, Android lint, secret scan, GitHub Actions CI.
