# idea-format (command line)

The IntelliJ IDEA formatter as a command. Formats Java, Kotlin, XML, HTML, JSON, YAML and `.properties` with IntelliJ's
own engine, no IDE installed. Part of the [idea-format monorepo](../README.md).

## Install

Needs **Java 25 or newer** to run: `JAVA_HOME`, or `java` on the PATH.

```bash
./gradlew :cli:installDist   # cli/build/install/idea-format: bin/idea-format (and .bat), lib/idea-format.jar
export PATH="$PWD/cli/build/install/idea-format/bin:$PATH"
```

`./gradlew :cli:distTar` (or `distZip`) packs the same directory as `cli/build/distributions/idea-format-<version>.tar.gz`;
unpack it anywhere and put its `bin` on the PATH. The start scripts are Gradle's own: they take Java from `JAVA_HOME`
(else `java` on the PATH) and JVM options from `JAVA_OPTS` or `IDEA_FORMAT_OPTS`.

Without Java, as one native executable (GraalVM, see [Native executable](#native-executable)):

```bash
./gradlew :cli:nativeImage   # cli/build/native/idea-format
```

## Use

```bash
idea-format src/A.java src/B.java            # format in place, several files in one JVM
idea-format Foo.java:10-20,30-35 Bar.java:5-9  # only these lines (1-based, inclusive)
idea-format --lines 10:20 Foo.java           # the same range for every file without its own
idea-format --check src/A.java               # write nothing; print file:line of every difference
git diff --relative -U0 | idea-format --diff              # format only the changed lines
git diff --relative -U0 | idea-format --check --diff      # report only the changed lines
idea-format --style Project.xml src/A.java   # explicit IntelliJ code style XML
```

| Option | Meaning |
|---|---|
| `--check` | Format in memory, write nothing, print `file:line: formatting differs`, exit 1 if any |
| `--diff` | Read `git diff -U0` from stdin and format the changed lines of the files in it (unsupported types are skipped) |
| `-s`, `--style <xml>` | IntelliJ code style (`Project.xml` or an exported scheme) |
| `--no-editorconfig` | Ignore `.editorconfig` files |
| `--editorconfig-for <path>` | Search `.editorconfig` from another path, for a temporary copy of a real file (one file per run) |
| `--default-style` | Allow IntelliJ's built-in defaults when no style is found |
| `--lines <start:end>` | Range for every file argument without its own |
| `--verbose` | Report what was applied, including `ij_*` keys no supported language reads |
| `--` | End of options: every following argument is a file name (for a name that starts with `-`) |
| `-h`, `-v` | Help (with the supported file types), version (and the IntelliJ build the jar was made from) |

Exit codes: `0` success, `1` `--check` found differences, `2` error (bad arguments, unreadable file or style,
unsupported file type, no style).

### Agent hook

`idea-format hook` is the PostToolUse hook of Claude Code and Codex ([../agents/README.md](../agents/README.md)). It reads
the hook JSON on stdin, formats the lines the agent changed in every supported type, prints nothing and exits 0. Each
problem is one line in `${XDG_STATE_HOME:-$HOME/.local/state}/idea-format/hook.log`.

### Style: `.editorconfig` first

There is **no silent fallback**: a run needs a style, either `--style <xml>` or an `.editorconfig` section that
matches the file. `--default-style` opts into IntelliJ's defaults explicitly.

`.editorconfig` is looked up from each file upwards. Sections match by their glob, nested files override parent
files, `root = true` stops the search and `unset` removes a value. The standard keys (`indent_size`, `tab_width`,
`indent_style`, `max_line_length`) apply to every language; `ij_<language>_*` and `ij_any_*` keys go through
IntelliJ's own code style property mappers, so they mean what they mean in the IDE. With `--style` and an
`.editorconfig` together, the `.editorconfig` is applied on top of the XML, as in the IDE.

Supported files (`idea-format --help` lists them): `.java`; `.kt .kts`; `.xml .xsd .xsl .xslt .wsdl .fxml .pom`;
`.html .htm`; `.xhtml`; `.json`; `.yaml .yml`; `.properties`. Groovy is not supported (its formatter is not published as
a separate platform module).

### Without the start script

```bash
java -jar idea-format.jar --check src/A.java
```

The JDK packages the platform needs opened are in the jar manifest (`Add-Opens`), so no JVM flags are needed. The jar
is compiled for Java 25: an older JVM refuses to load it with `UnsupportedClassVersionError` and exit code **1**, the
same code as "`--check` found differences". Pin Java 25 where the exit code matters (a CI job, as below).

Debug output of the bootstrap and of the platform's own log: `JAVA_OPTS=-Dformatter.debug=true idea-format ...`.
Nothing the bootstrap needs is skipped silently: a step that fails (for example after an IntelliJ version bump) ends
the run with exit code 2 and a message naming the step.

## CI example

```yaml
- uses: actions/checkout@v4
  with: { fetch-depth: 0 }   # origin/main must be in the clone
- uses: actions/setup-java@v4
  with: { distribution: temurin, java-version: '25' }
- run: ./gradlew :cli:installDist   # in a clone of this repository
- run: git diff --relative -U0 origin/main... | cli/build/install/idea-format/bin/idea-format --check --diff
```

## How it works

`FormatterBootstrap` starts a minimal headless IntelliJ platform: a mock application and the few services
formatting needs (`services/`), registered through the platform's own extension points. The source is parsed to a PSI
tree and formatted by `CodeStyleManager` inside a write action. `.editorconfig` is read by `config/` and mapped to
code style settings with the platform's mappers.

```
cli/src/main/java/io/github/kern0x1b/ideaformat/
  IdeaFormat.java          entry point (--help, --version)
  cli/                     argument parsing, --check, --diff, line ranges
  config/                  code style XML, .editorconfig lookup, ij_* mapping
  core/                    StandaloneFormatter (the API), SupportedLanguage, exceptions, line endings
  bootstrap/               headless platform start-up: services, extension points, languages
  services/                minimal implementations of the platform services formatting touches
cli/profile/               files formatted at build time to learn which classes the slim jar needs
cli/src/test/              unit tests, reference tests (output produced by IntelliJ), CLI tests
```

### Slim jar

The jar (`./gradlew :cli:jar`) packs only the platform classes a formatting run loads: about 19.6 MB instead of the
165 MB classpath. `profileClasses` formats the files in `cli/profile` (a sample of every supported language, 55
Java files from intellij-community, line ranges, an XML style) with `-Xlog:class+load`; the jar then holds those
classes plus whole packages of language support (PSI, parsers, formatting) and of the runtime libraries, so constructs
the profile never saw still format. The build logic is in `buildSrc` (`ProfileClasses`, `SlimJar`).

`slimJarTest` runs the whole test suite against the jar instead of the platform classpath, so a class the profile
missed fails the build. If a new construct still fails with `NoClassDefFoundError`, add a file using it to
`cli/profile/corpus` and rebuild.

### Native executable

`./gradlew :cli:nativeImage` builds `cli/build/native/idea-format` with GraalVM's `native-image`: about 75 MB, no Java
needed, and a file is formatted in about 0.05 s instead of the JVM's 1.5 s, because nothing starts up. The build takes
a GraalVM 25 (the toolchain resolver downloads GraalVM Community when none is installed) and a few minutes, so it is
not part of `./gradlew build`.

A native image holds what the build can see is used. What the platform reaches by name comes from two places:

- `nativeImageTrace` runs the whole test suite on GraalVM with its tracing agent, which records the classes the
  platform creates, reflects on or loads resources of (`cli/build/native/metadata`). Every class the platform reflects
  on is then opened whole, as on a JVM (`NativeImageMetadata` in `buildSrc`): which of its members are reached
  depends on the data, such as the options a code style XML names.
- `PlatformFeature` (`cli/src/nativeImage`) opens the fields of every class to lookup by name (the platform makes its
  atomic fields with `VarHandle`s) and puts the module descriptors in the image.

`nativeImageTest` runs the executable as `distributionTest` runs the command.

### IntelliJ version

One line, `intellij` in [gradle/libs.versions.toml](../gradle/libs.versions.toml) (a build number from the
[JetBrains repository](https://www.jetbrains.com/intellij-repository/releases)). The build resolves the platform
modules from Maven; no IDE is downloaded. After changing it run `./gradlew build`; the class profile is regenerated.

### Tests

`./gradlew :cli:test` runs the unit tests and the reference test: `cli/src/test/resources/reference` holds inputs and
the output IntelliJ itself produces, with default settings and with `ij_*` keys from `.editorconfig`. Other tests
check that a missing or broken style fails instead of formatting with defaults. `./gradlew :cli:check` adds
`slimJarTest` (the same tests against the shipped jar) and `distributionTest` (the installed command over a file of
every language).

### As a library

The classes are in the jar (not published to Maven):

```java
CodeStyleLoader.loadFromFile("/path/to/code-style.xml");          // a style first
String formatted = StandaloneFormatter.formatCode(source, "A.java");
String ranged = StandaloneFormatter.formatCodeRange(source, "A.java", 1, 5);  // 1-based, inclusive
```

Packages: `io.github.kern0x1b.ideaformat.core`, `...config`.

## Agreement with IntelliJ IDEA

The output was compared with IntelliJ IDEA 2026.3.1 (build 263.8311.190), run headless as `format.sh -allowDefaults`,
once, on a copy of every one of the 13,894 Java files of a large Gradle/Bazel monorepo with its own `.editorconfig`
(the monorepo and the comparison scripts are not part of this repository, so the result cannot be reproduced from it):
IntelliJ changed 1,929 files, `idea-format` changed the same 1,929 and produced byte-identical text for all.
Other languages, with the same IDE and the same `.editorconfig` files: a sample of 216 XML, JSON, YAML and
`.properties` files (every 12th tracked file) is identical, and so are 2,100 of the 2,111 JSON and YAML files of the
monorepo (IntelliJ changed 571 of them, `idea-format` the same 571). The 11 that differ are Helm templates
(`{{ ... }}` is not YAML); the only difference is whether a blank line inside such a pseudo-YAML text keeps an
indent. The cause is not known.
