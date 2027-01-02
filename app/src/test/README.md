# Enhanced Glance tests

JVM unit tests (`./gradlew :app:testDebugUnitTest`, run by CI on every pull request).

**Tests: edit before you add.** The rules are shared with Origami and Enhanced Feed and live in
origami-core [TESTING.md](https://github.com/dawnofwar911/origami-core/blob/main/TESTING.md); they
are not copied here. In short: extend the test file named after the class, a bug fix is a new row in
the existing table (`resources/cases/*.json` for notices and Now Playing matching), one place per
rule, and each PR states tests added / changed / removed and the new total.

Audit against the rules: [docs/TESTS_AUDIT.md](../../../docs/TESTS_AUDIT.md).
