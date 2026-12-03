# Transports: stdio and Streamable HTTP

## stdio

This is what desktop hosts such as Claude Code launch. Each request runs on its own fiber, and
`notifications/cancelled` cancels it. **stdout carries JSON-RPC, so logs go to stderr.**

<!-- snip: Transports.scala#stdio-main -->
```scala
object NotesStdio extends IOApp.Simple {
  def run: IO[Unit] =
    Ref.of[IO, Map[Int, Servers.AddNote]](Map.empty).flatMap { notes =>
      IO.consoleForIO.errorln("notes: starting") *> // stderr. One stray line on stdout breaks the client.
        StdioServer.run(Servers.server(notes))
    }
}
```

A host starts the server as a process, so ship it as a runnable jar. sbt itself prints to stdout, so never
register `sbt run` with a host. With [sbt-assembly](https://github.com/sbt/sbt-assembly) in `project/plugins.sbt`
(`addSbtPlugin("com.eed3si9n" % "sbt-assembly" % "2.3.1")`):

```
sbt assembly
claude mcp add notes -- java -jar /absolute/path/to/target/scala-3.3.6/notes.jar
```

Secrets the server needs (API keys, database URLs) come from its environment: `claude mcp add notes --env
KEY=value -- java -jar ...`. Authorization (OAuth) is for HTTP only.

## Streamable HTTP

One endpoint, one POST per message. GET streams and sessions do not exist in this revision, so they answer 405.

<!-- snip: Transports.scala#http-main -->
```scala
object NotesHttp extends IOApp.Simple {
  def run: IO[Unit] =
    Ref.of[IO, Map[Int, Servers.AddNote]](Map.empty).flatMap { notes =>
      // Binds 127.0.0.1 and accepts only loopback Origins unless told otherwise.
      WhiskersEmber.server(Servers.server(notes), port = port"8080").use { s =>
        IO.consoleForIO.errorln(s"notes on ${s.baseUri}mcp") *> IO.never
      }
    }
}
```

`WhiskersEmber.server(server, host, port, config, auth)` returns a `Resource[IO, Server]`. To mount MCP inside
an existing http4s application instead:

<!-- snip: Transports.scala#mount -->
```scala
// Inside your own http4s application: one POST endpoint, here at /api/mcp.
def app(server: McpServer[IO], rest: HttpRoutes[IO]): HttpApp[IO] =
  (McpRoutes(server, McpRoutes.Config(path = "api/mcp")) <+> rest).orNotFound
```

On every request the routes check:

- `MCP-Protocol-Version`, `Mcp-Method` and `Mcp-Name` against the body. A mismatch is a `400` with `-32020`.
  Gateways route on headers while the server acts on the body, so the two must agree.
- `Mcp-Param-*` headers for tool parameters marked with `x-mcp-header` in the schema.
- `Origin`: loopback only by default, against DNS rebinding.

<!-- snip: Transports.scala#origins -->
```scala
// A browser-based client on another origin. Without this, its requests are refused (DNS rebinding defence).
val config: McpRoutes.Config = McpRoutes.Config(allowOrigin = {
  case None         => true // not a browser
  case Some(origin) => origin == "https://app.example.com"
})
```

A response switches to SSE only when there is progress to stream, or for `subscriptions/listen`.
`McpRoutes.Config(keepAlive = ...)` sets the SSE keep-alive comment interval (15 seconds by default).

Binding anything other than loopback without `ResourceAuth` (`authorization.md`) lets anyone who reaches the port
call every tool.

## Several instances

A whiskers server keeps no per-client state, so any instance can answer any request, behind a plain round-robin
load balancer or on serverless. Two things must be shared across instances:

- the `RequestState.signed` key (`multi-round-trip.md`);
- for task tools, the task itself lives in one instance. Requests about a task carry `Mcp-Name: <taskId>` so
  that a load balancer can pin them to that instance (`extensions.md`).
