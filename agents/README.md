# idea-format for AI agents and git

AI agents write code that is almost formatted. These integrations run `idea-format` on exactly the lines an agent
changed, using the project's `.editorconfig`, so the agent's edits come out as IntelliJ would write them and the
rest of the file is not touched.

All of them need the `idea-format` command on `PATH`, see [../cli/README.md](../cli/README.md): the native
executable needs nothing else, the jar's command a JDK 25 (`JAVA_HOME`, or `java` on `PATH`).

| Integration | Where |
|---|---|
| [Claude Code](#claude-code) | plugin in this directory |
| [Codex](#codex) | [codex/](codex/) |
| [git pre-commit](#git-pre-commit) | [git/pre-commit](git/pre-commit) |
| Instructions for any agent | [examples/AGENTS-snippet.md](examples/AGENTS-snippet.md) |

## The hook: `idea-format hook`

Both agents run `idea-format hook`, a subcommand of the CLI. It reads the PostToolUse event from stdin and:

- a file tracked by git: formats only the lines that differ from `HEAD`;
- a new or untracked file: formats all of it;
- a file type the formatter does not support, or no change against `HEAD`: does nothing.

Every supported type is formatted: Java, Kotlin, XML, HTML, JSON, YAML and `.properties` (`idea-format --help` lists them).

The style is the `.editorconfig` found from the file. A file without a matching section is **skipped**, never formatted
with IntelliJ's defaults.

The hook is silent: it prints nothing and exits with 0, because whatever it prints goes to the model and costs tokens.
Each problem (no style section, a file that is gone, the formatter failing, no JDK 25) is one line in
`${XDG_STATE_HOME:-$HOME/.local/state}/idea-format/hook.log`.

## Claude Code

As a plugin (this repository is also a plugin marketplace):

```
/plugin marketplace add kern0x1b/intellij-code-formatter
/plugin install idea-format
```

It registers a `PostToolUse` hook for `Edit|Write|MultiEdit` ([hooks/hooks.json](hooks/hooks.json)).
Without the plugin, merge [examples/claude-settings.json](examples/claude-settings.json) into `.claude/settings.json`.

## Codex

Codex edits files with the `apply_patch` tool, so the hook is a `PostToolUse` hook with the matcher `^apply_patch$`
and takes the files from the patch text (`*** Add File:`, `*** Update File:`, `*** Move to:`).

Add [codex/hooks.json](codex/hooks.json) to `$CODEX_HOME/hooks.json` (default `~/.codex/hooks.json`), or the same hook
from [codex/config.toml](codex/config.toml) to `$CODEX_HOME/config.toml`: one of the two, not both. For one repository
use `.codex/hooks.json` in it instead; Codex loads project hooks only from trusted projects.

- A hook that is new or changed is skipped until you review and trust it: open `/hooks` in Codex once.
- A failure of the hook (exit code 2, message on stderr) **replaces the tool result** the model sees. The hook never
  exits 2, so this does not happen; problems are in the hook log.
- OpenAI calls tool hooks a guardrail, not a complete enforcement boundary; the git pre-commit hook below is the
  safety net.

## git pre-commit

[git/pre-commit](git/pre-commit) fails a commit when a staged **changed line** is not formatted, and names it as
`file:line`. Old unformatted code does not block anything.

```bash
cp agents/git/pre-commit .git/hooks/pre-commit        # or point core.hooksPath at a folder with it
```

For the [pre-commit](https://pre-commit.com) framework see [examples/pre-commit-config.yaml](examples/pre-commit-config.yaml).
Fix with `git diff -U0 --cached | idea-format --diff`, then re-stage.

## Other examples

- [examples/vscode-settings.json](examples/vscode-settings.json): format Java on save with the VS Code extension
- [examples/AGENTS-snippet.md](examples/AGENTS-snippet.md): a paragraph for `AGENTS.md` / `CLAUDE.md` that tells any agent how to run the formatter

## Tests

`./gradlew :agents:test` runs [test/hooks.test.sh](test/hooks.test.sh) against the real jar, through the launcher:
Claude and Codex payloads, line ranges, untracked files, silence and the log on every failure, and the pre-commit hook.
The hook's own logic is unit-tested in `cli/src/test/.../cli/HookCommandTest.java`.
