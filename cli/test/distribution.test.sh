#!/usr/bin/env bash
# Runs the installed command (./gradlew :cli:installDist) or the native executable (./gradlew :cli:nativeImage) the way
# users start it.
#   cli/test/distribution.test.sh <path to bin/idea-format or build/native/idea-format>
set -eu
command="$1"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

version=$("$command" --version)
[[ "$version" == idea-format\ * ]] || { echo "FAIL - the command does not run: $version" >&2; exit 1; }
echo "ok   - the command runs ($version)"

help=$("$command" --help) || { echo "FAIL - --help does not run" >&2; exit 1; }
[[ "$help" == *"SUPPORTED FILES:"*"Properties"* ]] || { echo "FAIL - --help lists no file types: $help" >&2; exit 1; }
echo "ok   - --help lists the supported files"

# JDK_JAVA_OPTIONS makes the JVM print a "Picked up" line first (Homebrew's test environment sets it)
JDK_JAVA_OPTIONS="-Dtest.marker=1" "$command" --version >/dev/null \
    || { echo "FAIL - the command breaks when JDK_JAVA_OPTIONS is set" >&2; exit 1; }
echo "ok   - the command runs with JDK_JAVA_OPTIONS set"

# The jar holds only the platform classes the profile run loaded, the native executable only the reflection the tests
# reached: constructs they miss must not fail. Each language gets a file with less common syntax.
printf 'root = true\n\n[*]\nindent_style = space\nindent_size = 2\n' > "$work/.editorconfig"
printf 'text: |\n    literal\n    block\nfolded: >-\n    folded\n    text\nlist: [a,   b]\nanchor: &x {k: v}\nref: *x\n' > "$work/multi.yaml"
printf '{"a":[1,2,{"b":null}],  "c":"d"}\n' > "$work/data.json"
printf 'a = 1\\\n   continued\n# comment\nb:2\n' > "$work/app.properties"
printf '<?xml version="1.0"?>\n<!DOCTYPE a>\n<a><![CDATA[x]]><!-- c --><b   k="v"/></a>\n' > "$work/doc.xml"
printf '<!DOCTYPE html><html><body><p>a<br>b</p><script>var a=1;</script></body></html>\n' > "$work/page.html"
printf 'sealed interface S permits A {}\nrecord A(int x) implements S {}\nclass M { int f(Object o) { return switch (o) { case A(var x) when x > 0 -> x; default -> 0; }; } }\n' > "$work/M.java"
printf 'data class P(val x: Int)\nfun f(p: P) = when (p.x) { in 1..2 -> "a"; else -> "b" }\n' > "$work/p.kt"
for file in multi.yaml data.json app.properties doc.xml page.html M.java p.kt; do
    "$command" "$work/$file" >/dev/null 2>"$work/err.txt" \
        || { echo "FAIL - the command cannot format $file: $(head -n3 "$work/err.txt")" >&2; exit 1; }
done
echo "ok   - the command formats Java, Kotlin, YAML, JSON, properties, XML and HTML with less common syntax"

# A code style exported from the IDE carries more than formatting options: import tables and arrangement rules
cat > "$work/Project.xml" <<'XML'
<component name="ProjectCodeStyleConfiguration">
  <code_scheme name="Project" version="173">
    <JavaCodeStyleSettings>
      <option name="IMPORT_LAYOUT_TABLE">
        <value>
          <package name="" withSubpackages="true" static="false" />
          <emptyLine />
          <package name="" withSubpackages="true" static="true" />
        </value>
      </option>
    </JavaCodeStyleSettings>
    <codeStyleSettings language="JAVA">
      <arrangement>
        <rules>
          <section>
            <rule>
              <match>
                <AND>
                  <FIELD>true</FIELD>
                  <STATIC>true</STATIC>
                </AND>
              </match>
              <order>BY_NAME</order>
            </rule>
          </section>
        </rules>
      </arrangement>
    </codeStyleSettings>
  </code_scheme>
</component>
XML
"$command" --style "$work/Project.xml" "$work/M.java" >/dev/null 2>"$work/err.txt" \
    || { echo "FAIL - the command cannot load an IDE code style export: $(head -n3 "$work/err.txt")" >&2; exit 1; }
echo "ok   - the command loads an IDE code style export"
