---
name: new-server
description: Scaffold and build a new MCP server in Scala with whiskers, end to end, from an empty folder to a tested sbt project with typed tools, in-memory tests, a runnable jar and its registration in Claude Code. Use when the user wants to start, create or bootstrap a new MCP server (tools, resources or prompts for Claude or another MCP host) in Scala.
argument-hint: "[what the server should offer]"
---

# New whiskers MCP server

Build the server the user described in `$ARGUMENTS`. Load the `whiskers` skill first: it holds the protocol and
API rules, and its references (`servers.md`, `multi-round-trip.md`, `testing.md`, `transports.md`) hold compiled
examples. Do not write whiskers code from memory.

The phases below happen in order. Stop at each **checkpoint**.

## 1. Pin down the server

Ask only for what you cannot infer, and keep it to one short round:

- **The tools**: what each one reads or changes. Mark every side effect (writes, deletes, messages, money). Each
  of those asks the user first with `ctx.confirm` (or `ctx.elicit` when it needs details).
- **Resources and prompts**, if any: data the host can read (`notes://{id}`), or prompt templates the user picks.
- **Where it runs**: on the user's machine over stdio (the default, which is this template), or over HTTP for
  other machines. HTTP off loopback needs OAuth (`references/authorization.md`) and a signed `requestState`.
- **Long-running work** (minutes): a task tool (`references/extensions.md`).

## 2. Scaffold

The template is the `template/` folder next to this SKILL.md. It is a complete sbt project that CI compiles,
tests and assembles against whiskers 0.2.0:

```
template/
  build.sbt                                 whiskers + munit-cats-effect, Scala 3.3.6, sbt-assembly
  project/build.properties                  sbt 1.13.1
  project/plugins.sbt                       sbt-assembly 2.3.1
  src/main/scala/myserver/Schema.scala      JSON Schema helpers (whiskers derives none)
  src/main/scala/myserver/Tools.scala       typed tools (one example: current_time)
  src/main/scala/myserver/Server.scala      McpServer from the tools, independent of the transport
  src/main/scala/myserver/Main.scala        stdio entry point, logs to stderr
  src/test/scala/myserver/ServerSuite.scala McpClient over ClientTransport.local: no ports, no processes
```

1. Copy it into the target folder. Never overwrite existing files; if the folder is not empty, ask first.
2. Rename `name := "my-server"`, `assemblyJarName` and `Server.info`, and, if the user wants it, the `myserver`
   package (also in `mainClass`).
3. Run `sbt test` once **before changing anything**, to prove the toolchain works (JDK 17+, sbt). The template's
   4 tests must pass.

**Checkpoint:** if the build fails here, fix the environment before writing any server code.

## 3. Tools first

For each tool, in `Tools.scala` (split into more files when there are many):

- an argument case class with `derives Decoder`, and an input schema built with `Schema` that gives every field
  whose format is not obvious a description (units, ids, ISO dates, enums);
- a `snake_case` name and a description that says what the tool does **and when to use it**, naming side effects;
- annotations: `readOnlyHint` for reads, `destructiveHint` for deletes and overwrites;
- the work behind a small trait (`trait Notes { def add(title: String): IO[Int] }`) that `Server` receives, so
  that tests use a `Ref`-backed fake;
- failures the model should react to as `CallToolResult.error(...)`, not exceptions;
- for side effects: `ServerTool.typed` and `ctx.confirm`, with the write **inside** the continuation. The handler
  re-runs from the top on each round (`multi-round-trip.md`).

Delete `current_time` unless the server needs it. Update `Server.instructions` to say what the server is for and
which tool to use when.

## 4. Tests before hosts

In `ServerSuite.scala`, through `ClientTransport.local` (`references/testing.md`), cover at least:

- `listTools` returns exactly the expected names;
- each tool's happy path, asserting the result **and** the fake store's state;
- bad arguments and failures, which come back with `isError`;
- every confirmation, answered yes and no with an `InputHandler`, checking that "no" changes nothing and that "yes"
  writes exactly once.

Run `sbt test` until it passes.

**Checkpoint:** show the user the tool list (names, descriptions, side effects) and the test results.

## 5. Package and register

```
sbt assembly
```

This writes `target/scala-3.3.6/<name>.jar`. To smoke-test it without a host, send one `server/discover` line on
stdin and check that one JSON line comes back on stdout (nothing else may appear there):

```
echo '{"jsonrpc":"2.0","id":1,"method":"server/discover","params":{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}' | java -jar target/scala-3.3.6/<name>.jar
```

Ask before registering it with Claude Code, which changes the user's configuration. Give the absolute jar path:

```
claude mcp add <name> -- java -jar <absolute path to the jar>
```

Secrets the server needs come from its environment (`claude mcp add <name> --env KEY=value -- ...`). Never write
them into the code or the repository.

## 6. HTTP (only if asked)

Add `"io.github.zakariahere" %% "whiskers-http4s" % "0.2.0"` and serve `Server()` with `WhiskersEmber.server`
(`references/transports.md`). Keep the default `127.0.0.1` binding unless the user needs other machines. In that
case add `ResourceAuth` and `RequestState.signed` with a key from the environment, both before the first deploy.

## 7. Wrap up

- Run the `whiskers-reviewer` agent over the project and fix what it reports.
- Tell the user how to test it, how to rebuild the jar, how it is registered, and what each confirmation guards.
