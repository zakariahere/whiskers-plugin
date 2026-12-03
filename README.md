# whiskers plugin for Claude Code

A Claude Code plugin that teaches Claude to build **Model Context Protocol** servers and clients in **Scala** with
[whiskers](https://github.com/zakariahere/whiskers), the pure-Scala implementation of MCP revision 2026-07-28
(Cats Effect, fs2, http4s).

> **Unofficial.** whiskers and this plugin are community projects. They are not affiliated with or endorsed by
> Anthropic or the Model Context Protocol project.

whiskers 0.2.0 shipped in December 2026, after current models were trained, and MCP 2026-07-28 removed the
`initialize` handshake and sessions. Without help, a model writes the Java SDK's `McpServer.sync(...)`, a 2025-style
handshake, or methods that do not exist. It also misses the protocol's new traps: a Multi Round-Trip handler runs
again from the top on every round, and on stdio a single `println` breaks the client. With this plugin installed,
Claude knows the real API and those rules, and can take a server from an empty folder to a tested jar registered
in Claude Code.

## Install

In Claude Code:

```
/plugin marketplace add zakariahere/whiskers-plugin
/plugin install whiskers@whiskers-plugin
```

From a shell: `claude plugin marketplace add zakariahere/whiskers-plugin`, then
`claude plugin install whiskers@whiskers-plugin`.

## What is inside

| Component | What it does |
|---|---|
| Skill `whiskers` | Loads whenever Scala code serves or calls MCP. It holds twelve rules that recall gets wrong, plus eight short references: servers, multi round-trip requests, clients, transports, testing, live updates, authorization, extensions (Tasks, Skills, MCP Apps). |
| Skill `new-server` (`/whiskers:new-server <what it should offer>`) | The end-to-end path: pin down the tools and their side effects, scaffold an sbt project, write typed tools with confirmations, test them in memory, build the jar, smoke-test it, and register it with Claude Code. |
| Agent `whiskers-reviewer` | A read-only review of whiskers code: writes before a confirmation, stdout on stdio, unsigned `requestState`, exposed HTTP without OAuth, exceptions where `isError` belongs, vague tool descriptions, missing tests. |
| Hooks | `SessionStart` notes when the project depends on whiskers. After each edit, `PostToolUse` warns (never blocks) on stdout in a stdio server, `initialize` or session code in a server, a literal `requestState` key, `anyOrigin`, an HTTP server on `0.0.0.0` without auth, a task tool without a `TaskManager`, `unsafeRunSync`, the Java MCP SDK, and old whiskers versions. Node only, so they run on macOS, Linux and Windows. |
| Evals | Six `claude plugin eval` cases: a first stdio server, a confirmed delete with tests for both answers, an OAuth deployment to three replicas, a long-running task tool, a review of planted bugs, and a check that the skill stays out of TypeScript MCP work. |

## Why you can trust the examples

Every Scala snippet in the skills is a region of a file in [`verify/`](verify). That sbt project depends on the
**published** whiskers from Maven Central and compiles with fatal warnings on **Scala 3 and 2.13**. Its tests
prove the behavior the skill describes, for example that a handler with two questions runs three times but writes
once, and that a client without an `InputHandler` gets `-32021`. `node scripts/snippets.mjs --check` fails CI when
a Markdown block differs from its source region. The `new-server` template is a real sbt project: CI tests it,
assembles the jar and checks that the jar answers `server/discover` with exactly one line on stdout.

When whiskers releases a new version, bump `whiskersVersion` in both builds (and `WHISKERS_VERSION` in
`hooks/rules.mjs`), fix whatever breaks, and re-run `node scripts/snippets.mjs`.

## Developing

```
node --test test/hooks.test.mjs          # hook rules and scripts
node scripts/snippets.mjs                # copy verify/ regions into the skills' Markdown (--check: verify only)
cd verify && sbt +test                   # snippets compile and pass against whiskers, Scala 3 and 2.13
claude plugin validate . && claude plugin validate ./plugins/whiskers
```

To try the plugin from a checkout without installing it: `claude --plugin-dir ./plugins/whiskers`.

### Evals

The cases write files, so grant `Write` and `Edit`. A full run is 6 cases × 3 runs × 2 arms (with and without
the plugin) and spends real tokens:

```
cd plugins/whiskers
claude plugin eval . --allow-tools Write Edit
claude plugin eval . --allow-tools Write Edit --case confirm-delete --runs 1 --ablation none   # one cheap run
```

The graders check the files the agent wrote (regex), whether the skill fired (`tool_used`), and a rubric per case
(`llm`). They do not compile the generated code: the eval sandbox has no sbt or network. That is what `verify/`
is for.

## License

Apache 2.0. See [LICENSE](LICENSE).
