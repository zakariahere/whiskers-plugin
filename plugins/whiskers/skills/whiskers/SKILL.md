---
name: whiskers
description: How to build Model Context Protocol (MCP) servers and clients in Scala with whiskers (io.github.zakariahere %% whiskers, Cats Effect + fs2, MCP revision 2026-07-28). Use it whenever Scala code serves or calls MCP tools, resources or prompts, asks the user for input in the middle of a call, serves MCP over stdio or HTTP (http4s), tests an MCP server, or uses Tasks, Skills or MCP Apps, and whenever a build or code mentions whiskers, McpServer, ServerTool, McpClient, StdioServer or WhiskersEmber. whiskers 0.2.0 shipped in December 2026, and MCP 2026-07-28 removed the initialize handshake and sessions, so recall alone produces the wrong protocol and APIs that do not exist. Read this skill first.
---

# whiskers: MCP servers and clients in Scala

whiskers is a **community** (not affiliated with Anthropic or the MCP project), pure-Scala implementation of MCP
revision **2026-07-28**, the stateless revision people call "MCP 2.0". It is built on Cats Effect 3, fs2, circe and
http4s 0.23, for Scala 2.13 and 3 on JDK 17+. It is **not** a wrapper around the official Java SDK: nothing from
`io.modelcontextprotocol.*` applies (no `McpServer.sync`, no `McpServerFeatures`, no `McpSyncClient`), and the
TypeScript SDK's `setRequestHandler` style does not exist either.

Repository and README: https://github.com/zakariahere/whiskers · API reference:
https://javadoc.io/doc/io.github.zakariahere/whiskers_3

## Install

```scala
libraryDependencies ++= Seq(
  "io.github.zakariahere" %% "whiskers"        % "0.2.0", // McpServer, McpClient, stdio
  "io.github.zakariahere" %% "whiskers-http4s" % "0.2.0"  // Streamable HTTP and OAuth (optional)
)
```

## The smallest server

<!-- snip: Basics.scala#hello -->
```scala
final case class Greet(name: String)
object Greet {
  implicit val decoder: Decoder[Greet] = Decoder.forProduct1("name")(Greet.apply)
}

val greet: Tool = Tool(
  "greet",
  "Says hello to someone by name. Use it when the user asks to be greeted.",
  JsonObject(
    "type"       -> "object".asJson,
    "properties" -> Json.obj("name" -> Json.obj("type" -> "string".asJson)),
    "required"   -> List("name").asJson
  )
)

val server: McpServer[IO] = McpServer
  .builder[IO](Implementation("hello", "1.0.0"))
  .withInstructions("Greets people.")
  .withTool(ServerTool.simple[IO, Greet](greet)(g => IO.pure(CallToolResult.text(s"Hello, ${g.name}!"))))
  .build

def run: IO[Unit] = StdioServer.run(server) // stdout now carries the protocol: log to stderr only
```

Imports for it:

<!-- snip: Basics.scala#imports -->
```scala
import cats.effect.{IO, IOApp}
import io.circe.syntax._
import io.circe.{Decoder, Json, JsonObject}
import whiskers._
import whiskers.server._
import whiskers.stdio.StdioServer
```

## Rules that recall gets wrong

1. **MCP 2026-07-28 is stateless.** There is no `initialize`, no session, and no connect step. Every request
   carries its own `_meta`, and a server is a plain `McpServer.builder[IO](Implementation(name, version))...build`
   that answers `server/discover` by itself. Never write an initialize handler, a session map or an
   `Mcp-Session-Id` check.
2. **A tool is `Tool(name, description, inputSchema)`**, where the schema is a `JsonObject` whose root is
   `"type": "object"` (`Tool.NoArguments` for none). whiskers derives no schemas: write them (a small `Schema`
   helper keeps that short, see `references/servers.md`). The description says what the tool does **and when to
   use it**.
3. **Handlers by need**: `ServerTool.simple[IO, A](tool)(a => IO[CallToolResult])` for decoded arguments and one
   round; `ServerTool.typed[IO, A](tool)((a, ctx) => IO[Reply[CallToolResult]])` when it needs the context;
   `ServerTool[IO](tool)((json, ctx) => ...)` for raw arguments. `A` needs a circe `Decoder`. Arguments that do
   not decode already come back to the model as an `isError` result.
4. **Two kinds of failure.** A failure the model should react to (not found, insufficient funds, invalid input)
   is `CallToolResult.error(message)`, not an exception. A protocol problem is
   `IO.raiseError(McpException(McpError.invalidParams(...)))`, which becomes a JSON-RPC error.
5. **A server never calls the client.** To ask the user, use `ctx.confirm`, `ctx.elicit` or `ctx.ask` (Multi
   Round-Trip Requests). The request ends with `input_required`, and the client sends it again with the answer.
   **The handler then runs again from the top.** Code before a question runs once per round, so it may only
   read and check. Every write goes inside the innermost continuation, after the last answer.
6. **Sign `requestState` in production**: `.withRequestState(RequestState.signed(key))`, with 32+ random bytes
   read from the environment and shared by every instance. Unsigned state is attacker-controlled.
7. **On stdio, stdout is the protocol.** One `println` breaks the client. Log with `IO.consoleForIO.errorln` or
   `System.err`. A host launches the server from a jar (`java -jar ...`), never through `sbt run`, which also
   prints to stdout.
8. **HTTP is loopback by default.** `WhiskersEmber.server(server)` binds `127.0.0.1:8080/mcp` and accepts only
   loopback `Origin`s. To serve other machines, put `ResourceAuth` (OAuth 2.1) in front. Never "fix" an Origin
   error with `Config.anyOrigin`.
9. **A client is ready once it has a transport**: `McpClient(transport, info)` is an `IO[McpClient[IO]]`, and
   `WhiskersEmber.client(...)` and `StdioClient.process(...).evalMap(...)` are `Resource`s. `callTool` returns a
   `CallToolResult`: check `isError` before trusting `text`. A client that may be asked questions needs an
   `InputHandler`; without one, the server answers `-32021` instead of waiting.
10. **Test in memory.** `McpClient(ClientTransport.local(server), info)` goes through the real JSON codecs with no
    ports and no processes. An `InputHandler` that always answers yes or no drives the question rounds.
11. **Change notifications travel only on `subscriptions/listen`.** The server needs `.withNotifier(notifier)`,
    and the client gets them from `client.listen(filter)`, a `Resource`. Nothing is pushed outside such a stream.
12. **Stay in the effect.** Handlers return `IO`. Do not call `unsafeRunSync` or `Await` inside them.

## Where to look next

Read only the reference the task needs. Each one is short, and all of its code compiles against 0.2.0 on
Scala 2.13 and 3.

| Task | Reference |
|---|---|
| Tools, schemas, structured results, annotations, errors, resources, templates, prompts, list caching | `references/servers.md` |
| Asking the user mid-call: `confirm`, `elicit`, the re-run rule, signed `requestState`, `-32021` | `references/multi-round-trip.md` |
| Calling servers: stdio and HTTP clients, `InputHandler`, resources, prompts, pages, 2025 servers | `references/clients.md` |
| stdio and HTTP serving, mounting in http4s, Origins, packaging, registering with Claude Code | `references/transports.md` |
| Tests with `ClientTransport.local` and munit-cats-effect | `references/testing.md` |
| `subscriptions/listen`, dynamic tools, completion, pagination | `references/live-updates.md` |
| OAuth 2.1: `ResourceAuth` on the server, `oauthClient`, `ctx.auth` | `references/authorization.md` |
| Extensions: Tasks (long-running tools), Skills, MCP Apps | `references/extensions.md` |

To start a new server project from nothing, use the `new-server` skill (`/whiskers:new-server`). To review
existing whiskers code, the `whiskers-reviewer` agent checks it against these rules.

## Not covered by 0.2.0

A whiskers **server** speaks only 2026-07-28: a client that knows only the 2025 `initialize` handshake cannot use
it. (The whiskers **client** does talk to 2025 servers.) The host side of MCP Apps (rendering the iframe), JSON
Schema derivation from case classes, and Scala.js or Native builds are not covered either. Say so instead of
improvising. `Tool.withExtra(key, json)` carries a field the model does not have yet.
