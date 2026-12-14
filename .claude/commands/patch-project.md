---
description: Publish apina to the local Maven repo and patch a downstream Gradle project to use that build
argument-hint: <path-to-downstream-project>
---

Goal: let the user test an in-progress apina change against a real downstream consumer without publishing
anywhere public. `$ARGUMENTS` (or `$1`) is the absolute path to that downstream project. Run everything from
the apina repo (this repo) first, then `cd` into the downstream path for step 2.

Do this quickly, without asking clarifying questions, unless something genuinely doesn't
match the shape described below (e.g. the downstream project isn't Gradle, or doesn't use
the apina plugin at all) — in that case stop and ask rather than guessing.

## 0. Pick a version string

Use `<next-version>-<branch-slug>-SNAPSHOT`, e.g. `0.32.0-widget-fix-SNAPSHOT`:

- `<next-version>`: bump the minor from the latest tag (`git tag --sort=-creatordate | head -1`),
  e.g. `v0.31.0` → `0.32.0`. Don't overthink it, it's not a real release.
- `<branch-slug>`: current branch name (`git branch --show-current`), lowercased, with any
  char outside `[a-z0-9-]` replaced by `-`.

Keeping the slug in the version lets several in-progress branches' local builds coexist in
`~/.m2/repository` without clobbering each other.

Call this `$VERSION` below.

## 1. Build and publish apina locally (from this repo)

```
./gradlew -PprojectVersion=$VERSION \
  :apina-core:publishToMavenLocal \
  :apina-annotations:publishToMavenLocal \
  :apina-cli:publishToMavenLocal \
  :apina-gradle:publishToMavenLocal
```

Never use the root `publish` task or `:apina-gradle:publishPlugins` — those hit Maven
Central / the Gradle Plugin Portal and need real credentials.

## 2. Patch the downstream project at `$ARGUMENTS`

Check it's Gradle (has `settings.gradle.kts`) and actually uses the apina plugin
(`grep -rn "fi.evident.apina" --include=*.kts .` finds `alias(libs.plugins.apina)` or
`id("fi.evident.apina")` usages). If not, stop and ask instead of guessing at a different
build tool's equivalent.

**a. `settings.gradle.kts`** — add `mavenLocal()` as the first repository in both blocks, so
it's checked before the plugin portal / Maven Central:

```kotlin
pluginManagement {
    repositories {
        mavenLocal()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenLocal()
        mavenCentral()
    }
}
```

(Only add what's missing — most projects already have the non-`mavenLocal()` entries.)

**b. Version** — find where the plugin version lives and bump it to `$VERSION`:
- Version catalog (`gradle/libs.versions.toml`): a line like `plugins-apina = "0.31.1"` under
  `[versions]`, referenced as `apina = { id = "fi.evident.apina", version.ref = "plugins-apina" }`
  under `[libraries]`/`[plugins]`. This is the common case — just edit the version string.
- No catalog: grep for `id("fi.evident.apina") version` directly in `build.gradle.kts` files
  and edit in place.
- If the project also depends directly on `fi.evident.apina:apina-annotations`, bump that
  version too, wherever it's declared.

## 3. Verify

Cheapest check first — this alone proves the plugin/version resolves from mavenLocal:

```
./gradlew help
```

If the project defines any `ApinaTask` instances (`grep -rn "register<ApinaTask>"
--include=*.kts .`), run one directly as a real smoke test of code generation:

```
./gradlew :some:module:apinaSomeTaskName
```

Don't chase unrelated failures in the downstream project's own build — those are out of
scope for this command. If the plugin/version resolves and the apina task itself runs (or
fails for a reason that's clearly about its own config, not about finding the artifact), the
patch worked; report that and stop rather than debugging the rest of the downstream build.

## 4. Remember this is a throwaway local patch

Everything in step 2 is meant to be reverted once testing is done — don't commit it unless
the user explicitly says to. End by telling the user exactly which files were touched (so
they can `git checkout -- <files>` when done) and the `$VERSION` string used, in case they
want to re-publish with the same version later in the session.
