# Live updates, completion, pagination

## Change notifications: `subscriptions/listen`

In 2026-07-28, change notifications are opt-in and travel on one long-lived request. Attach a `ServerNotifier`
and publish to it whenever something changes. The server then advertises `listChanged` and `subscribe`.

<!-- snip: Live.scala#notifier -->
```scala
final case class LiveServer(server: McpServer[IO], tools: Ref[IO, Vector[ServerTool[IO]]], notifier: ServerNotifier[IO]) {
  def addTool(tool: ServerTool[IO]): IO[Unit] =
    tools.update(_ :+ tool) *> notifier.toolsListChanged // listening clients also drop their cached list
}

def live(info: Implementation): IO[LiveServer] =
  for {
    notifier <- ServerNotifier[IO]()
    tools    <- Ref.of[IO, Vector[ServerTool[IO]]](Vector.empty)
    server = McpServer
               .builder[IO](info)
               .withNotifier(notifier) // advertises listChanged and subscribe
               .withDynamicTools(tools.get.widen[Seq[ServerTool[IO]]]) // read on every tools/list and tools/call
               .build
  } yield LiveServer(server, tools, notifier)

// After writing notes://3: reaches subscribers of notes://3 and of the prefix notes://
def saved(notifier: ServerNotifier[IO], id: Int): IO[Unit] = notifier.resourceUpdated(s"notes://$id")
```

On the client, `listen` is a `Resource`:

<!-- snip: Live.scala#listen -->
```scala
def watch(client: McpClient[IO]): IO[Unit] =
  client.listen(SubscriptionFilter.empty.withToolsListChanged.withResources("notes://")).use { sub =>
    // `use` starts once the server has acknowledged the filter; leaving it closes the stream.
    IO.println(s"server agreed to: ${sub.acknowledged}") *>
      sub.events.evalMap {
        case ChangeEvent.ResourceUpdated(uri) => client.readResource(uri).flatMap(c => IO.println(s"$uri: $c"))
        case other                            => IO.println(s"changed: $other")
      }.compile.drain
  }
```

`sub.acknowledged` says which kinds the server agreed to send. Over HTTP the stream is SSE with keep-alive
comments. Over stdio, several streams share the pipe and are told apart by their `subscriptionId`.

## Completion

Suggestions for prompt arguments and template variables. `withVariableValues` and `withArgumentValues` keep the
candidates that start with what the user typed, at most 100.

<!-- snip: Live.scala#completion -->
```scala
def reposOf(owner: String): IO[Seq[String]] = IO.pure(if (owner == "typelevel") Seq("cats", "cats-effect") else Nil)

val repos: ServerResourceTemplate[IO] =
  ServerResourceTemplate[IO](ResourceTemplate("github://{owner}/{repo}", "repository")) { (uri, vars, _) =>
    IO.pure(Reply.complete(List(ResourceContents.text(uri, s"${vars("owner")}/${vars("repo")}"))))
  }
    .withVariableValues("owner")(_ => IO.pure(Seq("typelevel", "http4s")))
    .withVariableValues("repo")(chosen => reposOf(chosen.getOrElse("owner", ""))) // sees what is already filled

def suggest(client: McpClient[IO]): IO[List[String]] =
  client.complete(CompletionRef.ResourceRef("github://{owner}/{repo}"), "owner", "type").map(_.values)
```

`ServerPrompt#withArgumentValues("language")(_ => IO.pure(Seq(...)))` does the same for prompts. Use
`withCompletion(req => ...)` for full control.

## Pagination

<!-- snip: Live.scala#pagination -->
```scala
def paged(info: Implementation, tools: List[ServerTool[IO]]): McpServer[IO] =
  tools.foldLeft(McpServer.builder[IO](info).withPageSize(50))(_.withTool(_)).build
// McpClient.listTools follows the cursors. Cursors are opaque and stateless: any instance serves any page.
```

A forged or stale cursor gets `-32602`. `client.listPage[A](method, key, cursor)` reads one page at a time.
