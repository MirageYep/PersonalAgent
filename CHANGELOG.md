# Changelog

All notable changes are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

### Added
- Phase 1 design system "Quiet paper": light/dark palettes (WCAG AA verified by test), Newsreader/Inter/JetBrains Mono
  variable fonts, shapes, spacing and motion tokens with reduce-motion support, Material Symbols Rounded icons.
- Components: top bar, section header, list row, empty state, model and persona chips, status pill, breathing
  streaming indicator, confirm dialog, message composer.
- App shell: adaptive navigation bar/rail (Today, Threads, Memory) on Navigation 3, Settings (language, version),
  splash screen, debug-only component gallery. All text in English and Simplified Chinese.
- Tests: color contrast, tab back-stack rules, greeting boundaries, shell UI tests (en, zh-CN, SDK 37), and
  Roborazzi screenshot goldens (light, dark, zh-CN, 200% font) verified in CI.
- Phase 0 project scaffolding: Gradle 9.9.4 wrapper, version catalog, single `:app` module (Kotlin 2.4.21, AGP 9.5.3,
  Compose BOM 2026.12.00, Hilt), placeholder screen in English and Simplified Chinese.
- Tests: JVM smoke test, Robolectric Compose tests (en, zh-CN, SDK 37), package-layering `ArchitectureTest`,
  en/zh-CN string parity test.
- Tooling: Spotless + ktlint, Android lint, secret scan, GitHub Actions CI.
