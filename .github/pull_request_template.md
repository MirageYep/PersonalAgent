## Summary
<!-- What changed and why. Link the plan phase (docs/PLAN.md §9). -->

## Screenshots
<!-- Roborazzi goldens or emulator captures for UI changes (light and dark, en and zh-CN where relevant). -->

## Tests
<!-- New or changed tests, and how you ran them. -->

## Checklist
- [ ] `./gradlew spotlessCheck lintDebug testDebugUnitTest assembleDebug` is green
- [ ] New logic has tests
- [ ] Strings added in both `values/` and `values-zh-rCN/`
- [ ] Docs and `CHANGELOG.md` updated
- [ ] No secrets (`./scripts/check-secrets.sh`)
