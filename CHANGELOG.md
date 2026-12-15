# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and the version is that of the IntelliJ IDEA release the formatter runs (`2026.3` is build 263) with a patch number
of its own.

## [Unreleased]

### Added
- A native executable, no Java needed: `./gradlew :cli:nativeImage` builds `cli/build/native/idea-format` with
  GraalVM (about 75 MB). A file is formatted in about 0.05 s instead of 1.5 s on the JVM, 65 files in 0.9 s instead
  of 4 s; the output is the same. It is built for the platform the build runs on: GraalVM does not cross-compile.

### Fixed
- The shipped jar could not load a code style exported from the IDE with arrangement rules: it failed with
  `ClassNotFoundException`. The class profile now loads such an export.
- HTML is formatted as HTML (`HtmlFileType`), not as XML: `<pre>` keeps its text, and the children of `<html>` and
  `<body>` are not indented, as in IntelliJ. `.xhtml` is formatted as XHTML.
- Formatting a file of a language whose code style settings were created earlier (a `--style` XML, or another file
  of the same run) could throw `ClassCastException` (Kotlin) or use wrong defaults (JSON `{ }`): every language is
  now registered when the formatter starts, before any settings exist.
- The shipped jar lacked classes on less common paths: `.xhtml` files, an invalid code style XML, and coroutines
  that run off the main thread failed with `NoClassDefFoundError`. The whole test suite now also runs against the jar.
- The library API rejects an unsupported file type with a `FormattingException` instead of returning it unchanged.
- The platform ran in unit test mode, so its checks for tests ran on every format: cached values were recomputed at
  random, and a run over many files could fail on a class the shipped jar leaves out.
- Javadoc between `@formatter:off` and `@formatter:on` was reformatted; it is left alone, as in IntelliJ.
- The shipped jar listed service providers whose classes it leaves out: `FileSystems.newFileSystem` and anything
  else that walks those services failed with `ServiceConfigurationError`.

### Changed
- The command is Gradle's `application` distribution: `./gradlew :cli:installDist` (or `distTar`, `distZip`) gives
  `bin/idea-format`, `bin/idea-format.bat` and `lib/idea-format.jar`. Java comes from `JAVA_HOME` or the `PATH`;
  `IDEA_FORMAT_JAVA_HOME`, `IDEA_FORMAT_JAR` and the search of JDK folders are gone.
- The jar and the `.tar.gz` distribution are reproducible: the same sources give byte-identical files.
- `java -jar idea-format.jar` needs no JVM flags: the jar manifest opens the JDK packages (`Add-Opens`).
- `--version` prints the version and the IntelliJ build (`2026.3.5 (IntelliJ 263.8311.190)`); `--help` lists the
  supported file types.
- The jar is about 19.6 MB: IDE-only resources (actions, settings sync) and empty directories are left out.
- The platform's event dispatch thread is a thread of the formatter's own instead of AWT's: no AWT is started, and
  the `java.desktop` packages are no longer opened.
- The module descriptors are read through the class loader from an index the build writes, instead of a scan of the
  jars on `java.class.path`.
- The platform's remote file systems (IJent) and its HTTP server (Netty) are left out of the dependencies: a
  formatter starts neither.
- A file is formatted as the IDE formats it: opened with its document, reformatted by the platform's
  `CodeStyleManager`, and committed by the platform's document manager. The formatter's own stand-ins for platform
  services (document and PSI managers, project roots, file types, write actions) are gone; the implementations the
  platform's module descriptors declare are used instead.
- The formatted lines lose their trailing spaces in every language, as IntelliJ strips them on save ("Modified
  lines"), except where the language needs them (YAML block scalars, Properties values); before, Java lines kept them.
- The registry keys come from the module descriptors in the platform jars, as the extension points do, instead of a
  hard-coded list; parsers and element type converters are registered as typed extensions, without reflection.
- The build runs on Gradle 9.9.4 with JDK 25 (`gradle/gradle-daemon-jvm.properties`); the IntelliJ build and the
  library versions are in `gradle/libs.versions.toml`.

### Removed
- `cli/install.sh`, the hand-written `cli/scripts/idea-format` launcher and the Homebrew formula template: the
  distribution above replaces them. A Homebrew formula belongs in a tap repository.

## [2026.3.5] - 2026-12-07

The engine stays IntelliJ IDEA 2026.3.1 (build 263.8311.190).

### Changed
- The extension is shown as idea-format. Its Marketplace id (`OleksandrHavrysh.intellij-formatter`) and its settings keys are unchanged; the .vsix is named `idea-format-<version>.vsix`.

## [2026.3.4] - 2026-12-06

The engine stays IntelliJ IDEA 2026.3.1 (build 263.8311.190).

### Added
- Kotlin (`.kt`, `.kts`) files are formatted with the IntelliJ Kotlin formatter, in the same style rules as the other languages.

### Fixed
- A line range trims the trailing spaces of the lines it reformats, as the IDE does when it saves changed lines.

## [2026.3.3] - 2026-12-05

The engine stays IntelliJ IDEA 2026.3.1.

### Changed
- New VS Code extension icon
- The repository is renamed to `intellij-code-formatter`

## [2026.3.2] - 2026-12-04

The engine stays IntelliJ IDEA 2026.3.1 (build 263.8311.190); the version moves on because v2026.3.1 is already taken.

### Changed
- The repository is a monorepo: `cli/` (the formatter), `vscode-extension/` and `agents/`.
- The jar and the Gradle project are named `idea-format` (was `vscode-idea-code-formatter`); the Java package is
  `io.github.kern0x1b.ideaformat` (was `com.intellij.formatter`) and the entry class `IdeaFormat`.
- `scripts/idea-format` moved to `cli/scripts/idea-format`; it also reads `IDEA_FORMAT_JAR` and `IDEA_FORMAT_JAVA_HOME`
  and finds the jar next to an installed script.
- The documents were rewritten for the current feature set (no Kotlin or Groovy, no downloaded IDE).

### Fixed
- Java comments are formatted as in the IDE: one-line Javadoc becomes a block, `@param` descriptions are aligned,
  a blank line separates the description from the tags (the IDE's comment formatter was not run before).
- `.properties` files: line breaks between properties were lost and spaces around `=` were kept, because the node
  factory of the properties language was not registered.
- The shipped jar failed with `NoClassDefFoundError` on multi-line YAML scalars and on some HTML; the profile
  now packs the complete Kotlin runtime and the YAML, HTML and text-utility packages.
- A Java found through `JDK_JAVA_OPTIONS` ("Picked up ...") no longer breaks the Java version check of
  `idea-format` and the hook.
- The VS Code extension no longer registers Kotlin, Groovy and Gradle files, which the formatter rejects.
  The `intellijFormatter.languages.kotlin|groovy|gradle` settings and the no-op `intellijFormatter.formatOnSave` are removed.
- The extension treated a JVM killed by a signal as a success and used one shared temporary file name per
  millisecond; it now fails and uses a private temporary directory per run.
- The extension did not pass `--add-opens java.base/java.util.concurrent` (the CLI script did).
- CLI: a broken `.editorconfig` (unparsable line, value the IDE cannot read) now exits with 2 and names the file and
  key instead of formatting with partial settings; a byte order mark is kept; `--diff` with no changed lines exits 0.
- Documentation: wrong `defaultFormatter` id, a non-existent `jarPath` setting, wrong debug property.

- YAML files were never formatted (the IDE's YAML model edits a document, which the formatter did not provide);
  JSON trailing commas were kept (the IDE removes them before formatting); JSON, YAML and Java files with more
  than 3000 changed whitespace blocks were returned unchanged (the IDE then rewrites the document, not the tree).
- `insert_final_newline = true` is applied to a file the formatter changes, as the IDE does when it saves.
- A Codex `Move to` patch formats only the lines changed in the moved file; range formatting keeps the line
  separators outside the range in files with mixed endings; the release workflow builds with a read-only token
  and publishes from a separate job.
- `.editorconfig` globs are matched by a state-machine matcher without backtracking (time grows linearly with the path
  length), so a hostile section such as `[**a**a**a**a**a**a**b]` can no longer hang the formatter, a hook or a pre-commit
  run (an earlier regular-expression translation did, and its complexity budget did not prevent it). A glob longer than
  256 characters, an empty or reversed character class, a numeric range of 1000 members or more (or with a bound of
  more than 15 digits) and a glob that compiles to more than 20000 instructions are still rejected.
- The platform bootstrap no longer skips failed steps silently. The Java formatter's registry key was never set on
  platform 263 (the descriptor constructor had changed and the failure was hidden); it is set now, with identical output
  on all fixtures. A service, extension point, syntax definition or converter that cannot be registered now ends the
  run with an error instead of a quietly different format. Extension points the platform has already registered are
  kept and listed with `-Dformatter.debug=true`, the documented debug switch, which now shows every step.
- Removed unused code (`BootstrapLogger.trace` and the undocumented `formatter.trace` switch, `registerLanguageForFile`,
  `FormatterBootstrap.getRootDisposable` and `isInitialized`) and the comments about IDEA 2025.x compatibility.
- CLI: a bootstrap failure now ends with exit code 2 and a message (an uncaught exception gave 1, the code of
  "`--check` found differences"). Run with the jar directly on a Java older than 25, the JVM itself exits with 1
  (`UnsupportedClassVersionError`); `cli/README.md` says so in "Without the script".
- The last three fallbacks are errors too: a failed `InjectedLanguageManagerImpl` no longer falls back to a stub with a
  warning, a failed composite element type converter no longer registers the bare factory, and a document that cannot
  be read is no longer `null`. Each ends the run with exit code 2 and a message.
- `cli/install.sh`: `IDEA_FORMAT_DOWNLOAD_URL` sets where the archive and its `.sha256` are read from (any URL curl
  reads); the checksum branch, which no test ran before, is tested without the network through `file://` URLs
  (match, mismatch, tampered archive, empty and missing `.sha256`). `SECURITY.md` says what the check covers: a damaged
  download, not a replaced release.
- Documentation: the root README no longer promises Homebrew (no tap exists) and says how to install the command
  today (build the archive and run `cli/install.sh` with `IDEA_FORMAT_ARCHIVE`); the download from a release works once
  a release carries the archive, which v2026.3.1 does not, and the release workflow creates a draft that has to be
  published by hand. The `--default-style` exception of the VS Code extension is named next to the "no silent
  fallbacks" rule in the README and `CONTRIBUTING.md`.
- Licenses: the Apache License 2.0 text (`LICENSE-APACHE-2.0`) and the `NOTICE` are inside the jar (`META-INF`), the
  release archive and the `.vsix`, next to the MIT `LICENSE` (the jar had none, the `.vsix` had only the MIT text and
  no NOTICE). `NOTICE` no longer claims that upstream NOTICE files stay inside the jar: the platform modules ship none
  and the slim jar copies no license files of other bundled libraries, which it now says. `licenseFilesTest` checks all
  three artifacts.
- Extension dev dependencies: `npm audit` reports 0 vulnerabilities (was 25, one critical, all in devDependencies, none
  in the `.vsix`). `@vscode/vsce` 3.9, ESLint 9 with typescript-eslint 8 (`eslint.config.mjs` replaces
  `.eslintrc.json`), and `overrides` for `glob` and `minimatch` under `@vscode/vsce` and `mocha`, whose newest
  releases still depend on vulnerable versions of them.

### Added
- CLI: `--` ends the options, so a file whose name starts with `-` can be passed as an argument.
- Tests of every CLI option and usage error with exact expected texts (`CliOptionsTest`: `--lines`, `-s`, `--verbose`,
  `--help`, `--version`, unknown option, missing value, unsupported file type, file not found, `--diff` with ranges);
  the exact-output checks replace substring checks in `FormatterCliTest` and the hook tests. `IdeaFormat.run` holds
  the logic of `main` so that it can be tested.
- `intellijFormatter.codeStylePath` pointing to a missing file is an error that names the path.
- `cli/install.sh` and a Homebrew formula (`cli/packaging/homebrew`); `./gradlew :cli:releaseArchive`.
- `agents/`: a Claude Code plugin (PostToolUse hook formatting the lines an agent changed), a Codex hook, a git
  pre-commit hook, examples, and tests of the hooks.
- `NOTICE` (Apache License 2.0 attribution for the bundled IntelliJ platform classes and the test fixtures),
  GitHub Actions workflows (CI, draft release), issue and pull request templates.
- Tests for the extension: unit tests (`npm test`) and integration tests in a real VS Code
  (`./gradlew :vscode-extension:integrationTest`, also part of `./gradlew test` and CI).
- The Homebrew formula is a template; `cli/packaging/homebrew/render-formula.sh` fills in the release checksum and the
  release workflow attaches the finished `idea-format.rb`.
- The Gradle settings fetch JDK 25 when it is not installed (foojay toolchain resolver).

## [2026.3.1] - 2026-12-04

### Changed
- Engine is IntelliJ IDEA 2026.3.1 (build 263.8311.190), set by the single `intellijBuild` property and resolved
  from the JetBrains Maven repository instead of a downloaded IDE distribution.
- The jar holds only the classes a formatting run loads (about 15 MB instead of 165 MB).
- Java 25 is required.
- Without a style the CLI fails instead of formatting with defaults; `--default-style` opts in explicitly.

### Added
- Several files per run, per-file line ranges (`File.java:10-20,30-35`), `--check` (prints `file:line`, exit 1),
  `--diff` (changed lines from `git diff -U0`).
- `--editorconfig-for <path>`: look up `.editorconfig` from another path (the VS Code extension formats a temporary copy).
- `.editorconfig` support with `ij_*` keys, looked up from each file upwards.
- Reference tests against output produced by IntelliJ; tests for broken or missing styles.

### Removed
- Kotlin and Groovy formatting (no separately published platform modules).

## [2025.3.2] - 2026-02-05

### Fixed
- Fixed critical bug where files with CRLF (Windows) line endings would not format correctly
- Fixed range formatting not working with CRLF line endings
- Improved line ending detection and preservation
  - Formatter now detects original line endings (CRLF, LF, CR)
  - Normalizes to LF internally for IntelliJ Platform compatibility
  - Converts back to original line endings after formatting
- Fixed `getLineStartOffset()` and `getLineEndOffset()` methods to handle all line ending types

### Technical Details
- Added `detectLineEnding()` method to identify line ending style
- Added `normalizeLineEndings()` to convert all line endings to LF
- Added `convertLineEndings()` to restore original line endings after formatting
- Updated offset calculation methods to correctly handle CRLF sequences

## [2025.3.1] - 2025-12-25

### Added
- Initial release with IntelliJ 2025.3.1 formatting engine support.

[Unreleased]: https://github.com/kern0x1b/intellij-code-formatter/compare/v2026.3.5...HEAD
[2026.3.5]: https://github.com/kern0x1b/intellij-code-formatter/compare/v2026.3.4...v2026.3.5
[2026.3.4]: https://github.com/kern0x1b/intellij-code-formatter/compare/v2026.3.3...v2026.3.4
[2026.3.3]: https://github.com/kern0x1b/intellij-code-formatter/compare/v2026.3.2...v2026.3.3
[2026.3.2]: https://github.com/kern0x1b/intellij-code-formatter/compare/v2026.3.1...v2026.3.2
[2026.3.1]: https://github.com/kern0x1b/intellij-code-formatter/compare/v2025.3.2...v2026.3.1
[2025.3.2]: https://github.com/kern0x1b/intellij-code-formatter/compare/v2025.3.1...v2025.3.2
[2025.3.1]: https://github.com/kern0x1b/intellij-code-formatter/releases/tag/v2025.3.1
