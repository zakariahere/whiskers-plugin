# Clients: calling MCP servers

Imports for this page: `cats.effect.{IO, Resource}`, `io.circe.JsonObject`, `io.circe.syntax._`,
`org.http4s.implicits._`, `whiskers._`, `whiskers.client.{InputHandler, McpClient}`,
`whiskers.http4s.WhiskersEmber`, `whiskers.stdio.StdioClient`.

A client is ready as soon as it has a transport. There is no `connect` or `initialize` step and no session to keep
alive. Open it once and share it.

## Over stdio or HTTP

<!-- snip: Clients.scala#stdio-client -->
```scala
// Launches the server as a child process and talks to it over its stdin and stdout.
val notes: Resource[IO, McpClient[IO]] =
  StdioClient
    .process[IO]("java", List("-jar", "notes-server.jar"))
    .evalMap(transport => McpClient(transport, Implementation("my-app", "1.0.0")))
```

<!-- snip: Clients.scala#http-client -->
```scala
val remote: Resource[IO, McpClient[IO]] =
  WhiskersEmber.client[IO](uri"http://127.0.0.1:8080/mcp", Implementation("my-app", "1.0.0"))
```

`HttpClientTransport(httpClient, uri, headers)` uses an http4s `Client` you already have, for example to add an
`Authorization` header: `McpClient(HttpClientTransport(http, uri, headers), info)`.

## Calling tools and reading resources

<!-- snip: Clients.scala#call-tool -->
```scala
def addAndRead(client: McpClient[IO]): IO[String] =
  for {
    tools  <- client.listTools // cached for as long as the server's ttlMs allows
    _      <- IO.raiseUnless(tools.exists(_.name == "add_note"))(new IllegalStateException("no add_note tool"))
    result <- client.callTool("add_note", JsonObject("title" -> "cats".asJson, "body" -> "purr".asJson))
    _      <- IO.raiseWhen(result.isError)(new RuntimeException(s"add_note failed: ${result.text}"))
    note   <- client.readResource("notes://1")
  } yield note.collect { case ResourceContents.Text(_, text, _, _) => text }.mkString
```

`callTool` raises `McpException` for protocol errors (unknown tool `-32602`, missing capability `-32021`). A tool
that failed comes back as a normal result with `isError = true`. `client.discover` returns the server's
versions, capabilities and instructions, but it is optional.

## Answering the server's questions

When a tool asks the user something, `callTool` runs the rounds itself and asks your `InputHandler` for each
answer. `InputHandler.elicitation` both declares the `elicitation` capability and answers. Pass
`urlMode = true` when your application can open URLs.

<!-- snip: Clients.scala#input-handler -->
```scala
// How your application answers the server's questions: here a console prompt, in a UI a dialog.
val console: InputHandler[IO] =
  InputHandler.elicitation[IO]() { request =>
    val message = request.params("message").flatMap(_.asString).getOrElse("The server asks:")
    IO.println(s"$message [y/N]") *> IO.readLine.map { line =>
      if (line.trim.equalsIgnoreCase("y")) ElicitResult.Accept(JsonObject("confirm" -> true.asJson))
      else ElicitResult.Decline
    }
  }

def deleteFirst(client: McpClient[IO]): IO[CallToolResult] =
  client.withInputHandler(console).callTool("delete_note", JsonObject("id" -> 1.asJson)) // rounds run inside
```

`withMaxRounds(n)` caps the rounds (a server that keeps asking is a bug). `withNotificationHandler(f)` receives
progress notifications.

## Prompts and pages

<!-- snip: Clients.scala#prompts-and-pages -->
```scala
def browse(client: McpClient[IO]): IO[Unit] =
  for {
    prompt <- client.getPrompt("code_review", Map("language" -> "scala", "code" -> "val x = 1"))
    _      <- IO.println(prompt.messages.size)
    first  <- client.listPage[Tool](Protocol.Method.ToolsList, "tools", cursor = None) // one page at a time
    _      <- IO.println(s"${first.items.size} tools, more: ${first.nextCursor.isDefined}")
  } yield ()
```

`listTools`, `listResources`, `listResourceTemplates` and `listPrompts` follow every cursor and cache the result
for the `ttlMs` the server allows.

## 2025 servers

Before its first request, the client probes with `server/discover`. A server that does not answer it like a
2026 server gets the old `initialize` handshake once, and the same API keeps working. Over HTTP, its
`Mcp-Session-Id` is kept, and the `InputHandler` answers its requests.

<!-- snip: Clients.scala#era -->
```scala
def describe(client: McpClient[IO]): IO[String] =
  client.protocolEra.map {
    case McpClient.Era.Modern             => "MCP 2026-07-28: stateless"
    case McpClient.Era.Legacy(version, _) => s"an initialize-era server ($version), handled for you"
  }
```

`withEraProbeTimeout(3.seconds)` shortens the wait for a silent server (the default is 10 seconds), and
`assumeModern` skips the probe. Against a 2025 server, `listen` fails with `-32601`, and a session the server drops
is not re-established.
