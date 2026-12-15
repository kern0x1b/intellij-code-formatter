# idea-format

The IntelliJ IDEA code formatter without the IDE. The same engine, the same `.editorconfig` (`ij_*` keys) and
code style, so the output is what IntelliJ itself writes. It formats **Java, Kotlin, XML, HTML, JSON, YAML and
`.properties`**, can format just the lines you changed, and starts as a command, a VS Code extension or an AI agent hook.

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

```console
$ git diff --relative -U0 | idea-format --check --diff
src/main/java/Order.java:42: formatting differs
$ git diff --relative -U0 | idea-format --diff        # fix exactly those lines
```

## Three ways to use it

| | For | Install | Docs |
|---|---|---|---|
| **Command line** (`cli/`) | terminals, CI, scripts, any editor | [built from source](#install-the-command-line) | [cli/README.md](cli/README.md) |
| **VS Code extension** (`vscode-extension/`) | format on save, Format Selection | a `.vsix` built from source | [vscode-extension/README.md](vscode-extension/README.md) |
| **AI agents and git** (`agents/`) | Claude Code plugin, Codex hook, git pre-commit | `/plugin marketplace add kern0x1b/intellij-code-formatter` | [agents/README.md](agents/README.md) |

All three run the same jar, which needs **Java 25** or newer. The command line can also be built as a native
executable that needs no Java and starts in a twentieth of the time: `./gradlew :cli:nativeImage`, for the platform the
build runs on (see [cli/README.md](cli/README.md#native-executable)).

### Install the command line

There is no published release with the command line distribution yet and no Homebrew tap. Build it from this
repository:

```bash
./gradlew :cli:installDist    # cli/build/install/idea-format/bin/idea-format, Gradle's own start scripts
```

See [cli/README.md](cli/README.md).

## Why not just the IDE

- The IDE's own formatting code: the modules come from IntelliJ's own Maven artifacts, and the tests compare
  against files IntelliJ produced. On Java the output matched the headless IDE on every file of a one-off comparison;
  JSON and YAML still differ in some cases (see [cli/README.md](cli/README.md)).
- No silent fallbacks: the CLI fails without a style (`--style` or a matching `.editorconfig` section) unless `--default-style` is given.
  One deliberate exception: the VS Code extension passes `--default-style` when no `codeStylePath` is set, so a file
  that no `.editorconfig` section matches is formatted with IntelliJ's defaults (see [vscode-extension/README.md](vscode-extension/README.md#style)).
- Fast enough for a hook: one JVM formats many files and line ranges; a second or two for an edit.

## Repository layout

```
cli/               formatter: Java sources, slim jar, distribution (start scripts from Gradle)
buildSrc/          build logic of the slim jar (class profile, jar filter)
gradle/            wrapper, version catalog (libs.versions.toml: the IntelliJ build), daemon JVM
vscode-extension/  VS Code extension (TypeScript); bundles the jar built from cli/
agents/            Claude Code plugin, Codex hook, git pre-commit, examples, tests of the hooks
```

## Build and test

```bash
./gradlew build    # the CLI distribution and the .vsix, with every test (./gradlew check: the tests only)
```

Gradle runs on JDK 25 (`gradle/gradle-daemon-jvm.properties`) and fetches it when no JDK 25 is installed; the
extension needs Node.js 22+ with npm.
See [CONTRIBUTING.md](CONTRIBUTING.md).

## More

[CHANGELOG.md](CHANGELOG.md) · [SECURITY.md](SECURITY.md) · [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) ·
[NOTICE](NOTICE) · [MIT License](LICENSE)

Built on [IntelliJ IDEA Community Edition](https://www.jetbrains.com/idea/) by JetBrains (Apache License 2.0).
