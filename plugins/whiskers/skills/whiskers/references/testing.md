# Testing

`ClientTransport.local(server)` connects a real `McpClient` to a server in the same JVM. Every message still goes
through JSON text, so tests exercise the real codecs, with no ports, no processes and no network.

```scala
libraryDependencies += "org.typelevel" %% "munit-cats-effect" % "2.2.1" % Test
```

Imports: `cats.effect.{IO, Ref}`, `io.circe.JsonObject`, `io.circe.syntax._`, `munit.CatsEffectSuite`,
`whiskers._`, `whiskers.client.{ClientTransport, InputHandler, McpClient}`, `whiskers.server._`.

## Tools and resources

<!-- snip: SnippetSuite.scala#local-test -->
```scala
test("add_note saves a note that the template then serves") {
  for {
    notes  <- Ref.of[IO, Map[Int, Servers.AddNote]](Map.empty)
    client <- McpClient(ClientTransport.local(Servers.server(notes)), Implementation("test", "0"))
    added  <- client.callTool("add_note", JsonObject("title" -> "cats".asJson, "body" -> "purr".asJson))
    read   <- client.readResource("notes://1")
  } yield {
    assert(!added.isError, added.text)
    assertEquals(added.text, "Saved note 1")
    assertEquals(read.collect { case ResourceContents.Text(_, t, _, _) => t }, List("# cats\n\npurr"))
  }
}

test("arguments that do not decode come back as an isError result the model can read") {
  for {
    notes  <- Ref.of[IO, Map[Int, Servers.AddNote]](Map.empty)
    client <- McpClient(ClientTransport.local(Servers.server(notes)), Implementation("test", "0"))
    bad    <- client.callTool("add_note", JsonObject("title" -> 42.asJson))
  } yield assert(bad.isError)
}
```

## Questions to the user

An `InputHandler` that always answers the same way drives the rounds. Test both answers, and check what the
fake store holds afterwards, not only the text:

<!-- snip: SnippetSuite.scala#mrtr-test -->
```scala
// An InputHandler that always answers the same way drives the rounds, all in memory.
def answering(yes: Boolean): InputHandler[IO] =
  InputHandler.elicitation[IO]() { _ =>
    IO.pure(if (yes) ElicitResult.Accept(JsonObject("confirm" -> true.asJson)) else ElicitResult.Decline)
  }

test("delete_note deletes only after the user confirms") {
  for {
    notes  <- Ref.of[IO, Map[Int, String]](Map(1 -> "keep me?"))
    server  = McpServer.builder[IO](Implementation("notes", "0")).withTool(Rounds.deleteNote(notes)).build
    client <- McpClient(ClientTransport.local(server), Implementation("test", "0"))
    kept   <- client.withInputHandler(answering(yes = false)).callTool("delete_note", JsonObject("id" -> 1.asJson))
    before <- notes.get
    gone   <- client.withInputHandler(answering(yes = true)).callTool("delete_note", JsonObject("id" -> 1.asJson))
    after  <- notes.get
  } yield {
    assertEquals(kept.text, "Kept it.")
    assertEquals(before.keySet, Set(1))
    assertEquals(gone.text, "Deleted note 1")
    assert(after.isEmpty)
  }
}

test("a client that cannot answer gets -32021 instead of a request that hangs") {
  for {
    notes  <- Ref.of[IO, Map[Int, String]](Map(1 -> "x"))
    server  = McpServer.builder[IO](Implementation("notes", "0")).withTool(Rounds.deleteNote(notes)).build
    client <- McpClient(ClientTransport.local(server), Implementation("test", "0")) // InputHandler.none
    result <- client.callTool("delete_note", JsonObject("id" -> 1.asJson)).attempt
  } yield result match {
    case Left(McpException(error)) => assertEquals(error.code, -32021)
    case other                     => fail(s"expected -32021, got $other")
  }
}
```

## What to cover

For each tool:

- the happy path, asserting the result **and** the state it changed;
- bad arguments, which come back with `isError` (the model sees them);
- each question answered yes **and** no (or declined), checking that a refusal changes nothing;
- for a handler with a write and a question, that the write happens exactly once, using a counter in a `Ref`.
  Rounds re-run the handler (`multi-round-trip.md`).

Put the store behind a small trait (`trait Notes { def add(...): IO[Int] }`) and use a `Ref`-backed fake in
tests. For a task tool, wrap the test in `TaskManager.inMemory[IO]().use { ... }` and call it with
`client.withTasks(10.millis)` so that polling is fast.
