#!/usr/bin/env bash
# Tests of the agent hook (`idea-format hook`, Claude Code and Codex payloads) and git/pre-commit against the real
# formatter (cli/build/libs/idea-format.jar, through the cli/scripts/idea-format launcher).
# Usage: agents/test/hooks.test.sh   (build the jar first: ./gradlew :cli:fatJar)
set -u

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
LAUNCHER="$ROOT/cli/scripts/idea-format"
PRE_COMMIT="$ROOT/agents/git/pre-commit"
export IDEA_FORMAT_BIN="$LAUNCHER"
[[ -f "$ROOT/cli/build/libs/idea-format.jar" ]] || { echo "build the jar first: ./gradlew :cli:fatJar" >&2; exit 1; }

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
failures=0
passed=0

ok() { passed=$((passed + 1)); echo "ok   - $1"; }
bad() { failures=$((failures + 1)); echo "FAIL - $1" >&2; }
expect() { # expect <description> <command...>
    local description="$1"; shift
    if "$@"; then ok "$description"; else bad "$description"; fi
}
# file_is <file> <expected content>: the whole file, byte for byte (not a substring)
file_is() { cmp -s <(printf '%s' "$2") "$1"; }

new_repo() {
    local repo="$WORK/$1"
    mkdir -p "$repo"
    git -C "$repo" init -q
    git -C "$repo" config user.email test@example.invalid
    git -C "$repo" config user.name test
    git -C "$repo" config commit.gpgsign false
    printf 'root = true\n\n[*]\nindent_style = space\nindent_size = 4\n' >"$repo/.editorconfig"
    echo "$repo"
}

# The hook's state directory is per test: its log is read by the checks below
use_state() { STATE="$WORK/state-$1"; LOG="$STATE/idea-format/hook.log"; }

# json_string <text>: the text as a JSON string literal
json_string() {
    local value="$1"
    value=${value//\\/\\\\}
    value=${value//\"/\\\"}
    value=${value//$'\n'/\\n}
    printf '"%s"' "$value"
}
claude_edit() { # claude_edit <repo> <file>
    printf '{"cwd":%s,"tool_name":"Edit","tool_input":{"file_path":%s,"old_string":"x","new_string":"y"}}' \
        "$(json_string "$1")" "$(json_string "$2")"
}
codex_patch() { # codex_patch <repo> <patch>
    printf '{"cwd":%s,"tool_name":"apply_patch","tool_input":{"command":%s}}' "$(json_string "$1")" "$(json_string "$2")"
}

# run_hook <json>: runs the hook with the state directory of this test; sets status, and the stdout and stderr files
run_hook() {
    printf '%s' "$1" | XDG_STATE_HOME="$STATE" "$LAUNCHER" hook >"$WORK/stdout" 2>"$WORK/stderr"
    status=$?
}
# silent: exit 0 and nothing printed (the model would see it)
silent() { [[ "$status" -eq 0 && ! -s "$WORK/stdout" && ! -s "$WORK/stderr" ]]; }
logged() { grep -q "$1" "$LOG" 2>/dev/null; }
no_log() { [[ ! -e "$LOG" ]]; }

# 1. Claude Code, tracked file: only the changed lines are formatted
use_state claude
repo=$(new_repo claude)
printf 'class A {\n    int a;\n}\n' >"$repo/A.java"
printf 'class B{int x;}\n' >"$repo/B.java"
git -C "$repo" add -A && git -C "$repo" commit -qm init
printf 'class A {\n    int a;\n    int  b ;\n}\n' >"$repo/A.java"
run_hook "$(claude_edit "$repo" "$repo/A.java")"
expect "claude: silent, exit 0" silent
expect "claude: only the changed line is formatted" file_is "$repo/A.java" $'class A {\n    int a;\n    int b;\n}\n'
expect "claude: a file the edit did not touch is unchanged" file_is "$repo/B.java" $'class B{int x;}\n'
expect "claude: no log line for a success" no_log

# 2. a line the agent did not touch stays unformatted
use_state untouched
repo=$(new_repo untouched)
printf 'class A {\n    int  a ;\n    int c;\n}\n' >"$repo/A.java"
git -C "$repo" add -A && git -C "$repo" commit -qm init
printf 'class A {\n    int  a ;\n    int  c2 ;\n}\n' >"$repo/A.java"
run_hook "$(claude_edit "$repo" "$repo/A.java")"
expect "changed line formatted, untouched line left alone" file_is "$repo/A.java" $'class A {\n    int  a ;\n    int c2;\n}\n'

# 3. new untracked file: formatted completely
use_state untracked
repo=$(new_repo untracked)
printf 'class N{int  a ;}\n' >"$repo/N.java"
run_hook "$(claude_edit "$repo" "$repo/N.java")"
expect "untracked: whole file formatted" file_is "$repo/N.java" $'class N {\n    int a;\n}\n'

# 4. no change against HEAD: nothing happens
use_state nochange
repo=$(new_repo nochange)
printf 'class  Z{}\n' >"$repo/Z.java"
git -C "$repo" add -A && git -C "$repo" commit -qm init
run_hook "$(claude_edit "$repo" "$repo/Z.java")"
expect "no diff: file untouched" file_is "$repo/Z.java" $'class  Z{}\n'
expect "no diff: silent" silent

# 5. file types the formatter does not know are ignored without a log line
use_state other
repo=$(new_repo other)
printf 'a  =  1\n' >"$repo/x.txt"
run_hook "$(claude_edit "$repo" "$repo/x.txt")"
expect "unsupported type: silent, exit 0" silent
expect "unsupported type: no log line" no_log

# 6. Codex apply_patch: files come from the patch text, relative to cwd; deleted files are skipped
use_state codex
repo=$(new_repo codex)
printf 'class C{int  a ;}\n' >"$repo/C.java"
patch=$'*** Begin Patch\n*** Add File: C.java\n+class C{int  a ;}\n*** Delete File: gone.java\n*** End Patch'
run_hook "$(codex_patch "$repo" "$patch")"
expect "codex: silent, exit 0 (deleted file skipped)" silent
expect "codex: patched file formatted" file_is "$repo/C.java" $'class C {\n    int a;\n}\n'
expect "codex: nothing logged for the deleted file" no_log

# 7. failures are silent: exit 0, nothing printed, one log line
use_state failures
repo=$(new_repo failures)
run_hook "$(claude_edit "$repo" "$repo/Missing.java")"
expect "missing edited file: silent, exit 0" silent
expect "missing edited file: logged" logged "edited file not found"
printf 'class Q{}\n' >"$repo/Q.java"
# a directory with no .editorconfig above it: no style section, so the file is not formatted with defaults
nostyle="$WORK/nostyle"
mkdir -p "$nostyle" && printf 'class S{}\n' >"$nostyle/S.java"
run_hook "$(claude_edit "$nostyle" "$nostyle/S.java")"
expect "a file without a style section: silent, exit 0" silent
expect "a file without a style section: logged, not formatted with defaults" logged "no code style"
expect "a file without a style section: unchanged" file_is "$nostyle/S.java" $'class S{}\n'
run_hook 'not json'
expect "garbage on stdin: silent, exit 0" silent
expect "garbage on stdin: logged" logged "cannot parse hook JSON"

# The launcher also looks in the system JDK folders; the no-JDK case needs a machine without a JDK 25 there.
system_jdk25=""
for candidate in /Library/Java/JavaVirtualMachines/*/Contents/Home /usr/lib/jvm/*; do
    [[ -x "$candidate/bin/java" ]] || continue
    major=$("$candidate/bin/java" -version 2>&1 | grep -m1 ' version "' | cut -d'"' -f2 | cut -d. -f1)
    [[ "$major" =~ ^[0-9]+$ && "$major" -ge 25 ]] && { system_jdk25="$candidate"; break; }
done
if [[ -n "$system_jdk25" ]]; then
    echo "skip - no JDK 25: this machine has one in a system folder ($system_jdk25)"
else
    use_state nojdk
    printf '{"cwd":"%s","tool_input":{"file_path":"%s/Q.java"}}' "$repo" "$repo" | \
        IDEA_FORMAT_JAVA_HOME=/nonexistent JAVA_HOME=/nonexistent PATH=/usr/bin:/bin HOME="$WORK/home" XDG_STATE_HOME="$STATE" \
        "$LAUNCHER" hook >"$WORK/stdout" 2>"$WORK/stderr"
    status=$?
    expect "no JDK 25: silent, exit 0" silent
    expect "no JDK 25: the log names IDEA_FORMAT_JAVA_HOME" logged "IDEA_FORMAT_JAVA_HOME"
fi

# 8. git pre-commit: checks only the staged changed lines
use_state precommit
repo=$(new_repo precommit)
printf 'class A {\n    int  old ;\n}\n' >"$repo/A.java"
git -C "$repo" add -A && git -C "$repo" commit -qm init
(cd "$repo" && "$PRE_COMMIT") ; expect "pre-commit: nothing staged passes" test "$?" -eq 0
printf 'class A {\n    int  old ;\n    int  fresh ;\n}\n' >"$repo/A.java"
git -C "$repo" add A.java
out=$(cd "$repo" && "$PRE_COMMIT" 2>&1); status=$?
expect "pre-commit: badly formatted staged line fails" test "$status" -eq 1
expect "pre-commit: reports exactly the new line, not the old unformatted one" test "$out" = "A.java:3: formatting differs

pre-commit: the lines above are not formatted. Format the changed lines with:
    git diff -U0 --cached | idea-format --diff"
printf 'class A {\n    int  old ;\n    int fresh;\n}\n' >"$repo/A.java"
git -C "$repo" add A.java
(cd "$repo" && "$PRE_COMMIT") ; expect "pre-commit: formatted staged line passes" test "$?" -eq 0

# 9. an edit that only deletes a line leaves the other unformatted lines alone
use_state deletion
repo=$(new_repo deletion)
printf 'class A {\n    int  a ;\n    int  b ;\n}\n' >"$repo/A.java"
git -C "$repo" add -A && git -C "$repo" commit -qm init
printf 'class A {\n    int  a ;\n}\n' >"$repo/A.java"
run_hook "$(claude_edit "$repo" "$repo/A.java")"
expect "deleted line: silent, exit 0" silent
expect "deleted line: other lines untouched" file_is "$repo/A.java" $'class A {\n    int  a ;\n}\n'

# 10. a repository without any commit: the file counts as new and is formatted completely
use_state nohead
repo=$(new_repo nohead)
printf 'class N{int  a ;}\n' >"$repo/N.java"
git -C "$repo" add N.java
run_hook "$(claude_edit "$repo" "$repo/N.java")"
expect "no HEAD: silent, exit 0" silent
expect "no HEAD: file formatted" file_is "$repo/N.java" $'class N {\n    int a;\n}\n'

# 11. pre-commit fails with 2 (not 1) when the formatter cannot run
repo=$(new_repo precommit-broken)
printf 'class A {\n}\n' >"$repo/A.java"
git -C "$repo" add A.java
(cd "$repo" && IDEA_FORMAT_BIN=/nonexistent "$PRE_COMMIT") 2>/dev/null
expect "pre-commit: unusable formatter exits 2" test "$?" -eq 2

# 12. idea-format itself: a broken setup is exit 2, never 1 ("--check found differences")
IDEA_FORMAT_JAR=/nonexistent "$LAUNCHER" --help >/dev/null 2>&1
expect "idea-format: missing jar exits 2" test "$?" -eq 2
IDEA_FORMAT_JAVA_HOME=/nonexistent IDEA_FORMAT_JAR="$0" "$LAUNCHER" --help >/dev/null 2>&1
expect "idea-format: missing Java exits 2" test "$?" -eq 2
ln -s "$LAUNCHER" "$WORK/idea-format-link"
err=$(IDEA_FORMAT_JAVA_HOME=/nonexistent "$WORK/idea-format-link" --help 2>&1)
expect "idea-format: a symlink to the script finds its jar" grep -q "Java not found" <<<"$err"

# 13. Codex "Move to": only the lines the patch changed in the moved file are formatted
use_state moved
repo=$(new_repo moved)
printf 'class Old {\n    int  a ;\n    int  b ;\n}\n' >"$repo/Old.java"
git -C "$repo" add -A && git -C "$repo" commit -qm init
rm "$repo/Old.java"
printf 'class Old {\n    int  a ;\n    int  b2 ;\n}\n' >"$repo/New.java"
patch=$'*** Begin Patch\n*** Update File: Old.java\n*** Move to: New.java\n@@\n-    int  b ;\n+    int  b2 ;\n*** End Patch'
run_hook "$(codex_patch "$repo" "$patch")"
expect "move: silent, exit 0" silent
expect "move: changed line formatted, untouched line left alone" file_is "$repo/New.java" $'class Old {\n    int  a ;\n    int b2;\n}\n'

# 14. Codex "Move to" out of a directory that no longer exists after the move
use_state moved-dir
repo=$(new_repo moved-dir)
mkdir "$repo/sub"
printf 'class Old {\n    int  a ;\n    int  b ;\n}\n' >"$repo/sub/Old.java"
git -C "$repo" add -A && git -C "$repo" commit -qm init
rm -r "$repo/sub"
printf 'class Old {\n    int  a ;\n    int  b2 ;\n}\n' >"$repo/New.java"
patch=$'*** Begin Patch\n*** Update File: sub/Old.java\n*** Move to: New.java\n@@\n-    int  b ;\n+    int  b2 ;\n*** End Patch'
run_hook "$(codex_patch "$repo" "$patch")"
expect "move from a removed directory: silent, exit 0" silent
expect "move from a removed directory: changed line formatted, untouched line left alone" file_is "$repo/New.java" $'class Old {\n    int  a ;\n    int b2;\n}\n'

echo "$passed passed, $failures failed"
[[ $failures -eq 0 ]]
