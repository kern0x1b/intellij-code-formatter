# Contributing

The repository is a monorepo built by one Gradle wrapper:

| Directory | What | Details |
|---|---|---|
| `cli/` | the formatter (Java), slim jar, distribution | [cli/README.md](cli/README.md) |
| `buildSrc/` | build logic of the slim jar | [cli/README.md](cli/README.md#slim-jar) |
| `vscode-extension/` | VS Code extension (TypeScript); bundles the jar from `cli/` | [vscode-extension/README.md](vscode-extension/README.md) |
| `agents/` | Claude Code plugin, Codex hook, git pre-commit, examples | [agents/README.md](agents/README.md) |

## Setup

```bash
git clone https://github.com/kern0x1b/intellij-code-formatter.git
cd intellij-code-formatter
./gradlew build      # distribution and .vsix, with every test
./gradlew check      # every test
```

Gradle runs on JDK 25 (`gradle/gradle-daemon-jvm.properties`) and downloads one when none is installed. Also needed:
Node.js 22+ with npm for the extension, and `bash` for the hook tests. The first build downloads the IntelliJ platform modules from the JetBrains Maven repository;
no IDE is installed.

`./gradlew check` also runs the extension in a real VS Code (`:vscode-extension:integrationTest`): the first run
downloads VS Code (set `VSCODE_TEST_CACHE` to choose where), it opens a window for a few seconds, and on Linux
without a display it needs `xvfb-run -a ./gradlew check`. Set `IDEA_FORMAT_TEST_OLD_JAVA` to the path of a Java
older than 25 to enable the "Java too old" test.

The native executable is built and tested apart, as it takes a GraalVM and a few minutes:
`./gradlew :cli:nativeImageTest`.

Single parts: `./gradlew :cli:test`, `:cli:slimJarTest`, `:cli:distributionTest`, `:vscode-extension:unitTest`,
`:vscode-extension:integrationTest`, `:agents:hooksTest`, `:cli:installDist`, `:vscode-extension:vsix`. Lint the extension with `cd vscode-extension && npm run lint`.

## Rules of the repository

- **Formatting is the product.** A change to formatting behaviour needs a test that fails without it. The reference
  tests (`cli/src/test/resources/reference`) hold output produced by IntelliJ itself; do not edit them to make a test pass.
- **No silent fallbacks.** A missing style or a broken file is an error with a message and an exit code, not a default.
  The one documented exception is the VS Code extension, which passes `--default-style` when no `codeStylePath` is set
  (`vscode-extension/src/formatterProcess.ts`); do not add another.
- **New language construct fails with `NoClassDefFoundError`**: add a file using it to `cli/profile/corpus` and
  rebuild (the slim jar keeps only profiled classes; `slimJarTest` runs every test against it).
- **A new language**: one entry in `SupportedLanguage`, its registration in `LanguageExtensionsRegistrar`, a sample in
  `cli/profile` (a test fails without it), and its id in `vscode-extension/src/languages.ts` and `package.json`.
- **Moving to a new IntelliJ release**: change `intellij` in `gradle/libs.versions.toml`, run `./gradlew build`.
- **The JVM flags** are one list in `cli/build.gradle.kts`: the jar manifest (`Add-Opens`) and the start scripts get them
  from there.
- **The version** is in `gradle.properties`, `vscode-extension/package.json`, `agents/.claude-plugin/plugin.json` and
  `.claude-plugin/marketplace.json`; a test fails when the first two differ.
- Code, comments and commit messages are in English. Run `.editorconfig`-aware formatting before committing
  (this tool formats its own sources: `git diff -U0 | cli/build/install/idea-format/bin/idea-format --diff`).

## Pull requests

One fix or feature per pull request; say what changed and why. Update `CHANGELOG.md` (and
`vscode-extension/CHANGELOG.md` when the extension changes) for user-facing changes. There is no CI: run `./gradlew build` before opening the pull request. Dependabot
opens monthly pull requests for the Gradle and npm dependencies; check them out and run the same build.

## Reporting bugs

Open a [GitHub issue](https://github.com/kern0x1b/intellij-code-formatter/issues/new/choose) with the input,
the `.editorconfig` or style XML, the command, and the actual and expected output. Security problems: [SECURITY.md](SECURITY.md).
