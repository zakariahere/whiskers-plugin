# Servers: tools, resources, prompts

Imports for this page: `cats.effect.{IO, Ref}`, `io.circe.{Decoder, Encoder, Json, JsonObject}`,
`io.circe.syntax._`, `whiskers._`, `whiskers.server._`.

## Schemas

A tool's input schema is a `JsonObject`, and whiskers derives none. Its root must be `"type": "object"`
(`Tool.NoArguments` is exactly that). Give every field a `description` when its format is not obvious: units,
ids, ISO dates. This helper is used throughout the references:

<!-- snip: Basics.scala#schema-helper -->
```scala
// whiskers takes a tool's input schema as a JsonObject and derives nothing. A few helpers keep schemas short.
object Schema {
  def obj(required: List[String], properties: (String, Json)*): JsonObject =
    JsonObject(
      "type"       -> "object".asJson,
      "properties" -> Json.obj(properties: _*),
      "required"   -> required.asJson
    )

  def string(description: String): Json  = field("string", description)
  def integer(description: String): Json = field("integer", description)
  def number(description: String): Json  = field("number", description)
  def boolean(description: String): Json = field("boolean", description)

  private def field(tpe: String, description: String): Json =
    Json.obj("type" -> tpe.asJson, "description" -> description.asJson)
}
```

## Tools

`ServerTool.simple` decodes the arguments into a case class and runs one round. The `Decoder` is plain circe:
`Decoder.forProduct*` works on both Scala versions, and `derives Decoder` works on Scala 3.

<!-- snip: Servers.scala#typed-tool -->
```scala
final case class AddNote(title: String, body: String)
object AddNote {
  implicit val decoder: Decoder[AddNote] = Decoder.forProduct2("title", "body")(AddNote.apply)
}

def addNote(notes: Ref[IO, Map[Int, AddNote]]): ServerTool[IO] =
  ServerTool.simple[IO, AddNote](
    Tool(
      "add_note",
      "Saves a short note and returns its id. Use it when the user asks to remember something.",
      Schema.obj(
        List("title", "body"),
        "title" -> Schema.string("A few words that name the note"),
        "body"  -> Schema.string("The note itself")
      )
    )
  ) { in => // arguments that do not decode never get here: the model gets an isError result instead
    notes.modify { m =>
      val id = if (m.isEmpty) 1 else m.keys.max + 1
      (m + (id -> in), CallToolResult.text(s"Saved note $id"))
    }
  }
```

| Constructor | Handler | When |
|---|---|---|
| `ServerTool.simple[IO, A](tool)` | `A => IO[CallToolResult]` | decoded arguments, no questions |
| `ServerTool.typed[IO, A](tool)` | `(A, RequestContext[IO]) => IO[Reply[CallToolResult]]` | needs `ctx`: questions, progress, `ctx.auth` |
| `ServerTool[IO](tool)` | `(JsonObject, RequestContext[IO]) => IO[Reply[CallToolResult]]` | raw arguments |
| `builder.tool(tool) { (args, ctx) => ... }` | same as above, inline in the builder | quick scripts |
| `ServerTool.task[IO](tool)` / `typedTask` | `(args, TaskContext[IO]) => IO[CallToolResult]` | long-running work (`extensions.md`) |

`Reply.complete(result)` finishes a round; `ctx.confirm`/`elicit`/`ask` produce the other kind
(`multi-round-trip.md`). `ctx.progress(done, Some(total), Some("message"))` sends progress when the client asked
for it.

## Structured results and annotations

`CallToolResult.structured(a)` sets `structuredContent` and repeats the JSON as text. Declare the shape with
`withOutputSchema`. Annotations are hints for the host: `readOnlyHint`, `destructiveHint`, `idempotentHint`,
`openWorldHint`.

<!-- snip: Servers.scala#structured -->
```scala
final case class City(city: String)
object City {
  implicit val decoder: Decoder[City] = Decoder.forProduct1("city")(City.apply)
}

final case class Forecast(city: String, celsius: Double, summary: String)
object Forecast {
  implicit val encoder: Encoder[Forecast] =
    Encoder.forProduct3("city", "celsius", "summary")(f => (f.city, f.celsius, f.summary))
}

val forecast: ServerTool[IO] =
  ServerTool.simple[IO, City](
    Tool("forecast", "Today's weather for a city", Schema.obj(List("city"), "city" -> Schema.string("e.g. Luxembourg")))
      .withOutputSchema(
        Schema.obj(
          List("city", "celsius", "summary"),
          "city"    -> Schema.string("The city"),
          "celsius" -> Schema.number("Temperature"),
          "summary" -> Schema.string("One line")
        )
      )
      .withAnnotations(ToolAnnotations(readOnlyHint = Some(true), openWorldHint = Some(true)))
  ) { c =>
    // structuredContent for programs, plus the same JSON as text for clients that only read content
    IO.pure(CallToolResult.structured(Forecast(c.city, 21.5, "Sunny")))
  }
```

## Errors

<!-- snip: Servers.scala#errors -->
```scala
// A failure the model should read and react to is a result with isError, not an exception.
def withdraw(balance: Ref[IO, BigDecimal], amount: BigDecimal): IO[CallToolResult] =
  balance.modify { b =>
    if (amount > b) (b, CallToolResult.error(s"Insufficient funds: the balance is $b"))
    else (b - amount, CallToolResult.text(s"New balance: ${b - amount}"))
  }

// A protocol problem (unknown resource, invalid parameters) is a JSON-RPC error with the spec's code.
def notFound(uri: String): IO[Nothing] =
  IO.raiseError(McpException(McpError.invalidParams(s"Resource not found: $uri")))
```

An exception thrown by a handler also becomes an `isError` result, with its message. Do not put secrets or
internal details in exception messages: the model reads them.

## Resources, templates, prompts

`ServerResource.text` serves a fixed URI. `ServerResourceTemplate` serves an RFC 6570 template: `{var}` matches
one path segment, and `{+var}` matches the rest of the URI including `/`.

<!-- snip: Servers.scala#resources -->
```scala
val readme: ServerResource[IO] =
  ServerResource.text[IO](
    Resource("docs://readme", "README").withMimeType("text/markdown").withDescription("How to use this server")
  )(IO.pure("# Notes\n\nSave notes with add_note."))

def noteTemplate(notes: Ref[IO, Map[Int, AddNote]]): ServerResourceTemplate[IO] =
  ServerResourceTemplate[IO](ResourceTemplate("notes://{id}", "note").withMimeType("text/markdown")) {
    (uri, vars, _) =>
      notes.get.flatMap { m =>
        vars("id").toIntOption.flatMap(m.get) match {
          case Some(n) =>
            IO.pure(Reply.complete(List(ResourceContents.text(uri, s"# ${n.title}\n\n${n.body}", "text/markdown"))))
          case None => notFound(uri)
        }
      }
  }
```

<!-- snip: Servers.scala#prompt -->
```scala
val review: ServerPrompt[IO] =
  ServerPrompt.simple[IO](
    Prompt("code_review")
      .withDescription("Asks for a careful review of a snippet")
      .withArguments(
        PromptArgument("language", required = true),
        PromptArgument("code", Some("The code to review"), required = true)
      )
  ) { args =>
    val language = args.getOrElse("language", "")
    val code     = args.getOrElse("code", "")
    IO.pure(GetPromptResult(List(PromptMessage.user(s"Review this $language code:\n\n$code"))))
  }
```

## Putting it together

<!-- snip: Servers.scala#server -->
```scala
def server(notes: Ref[IO, Map[Int, AddNote]]): McpServer[IO] =
  McpServer
    .builder[IO](Implementation("notes", "1.0.0"))
    .withInstructions("Keeps short notes. add_note saves one; read notes://{id} to see it.")
    .withListCache(CachePolicy.publicFor(5 * 60 * 1000L)) // clients may cache the lists for 5 minutes
    .withTool(addNote(notes))
    .withTool(forecast)
    .withResource(readme)
    .withResourceTemplate(noteTemplate(notes))
    .withPrompt(review)
    .build // throws on duplicate names, so a broken server fails at startup
```

The builder also takes `withDynamicTools`, `withDynamicResources` and `withDynamicPrompts` for registries that
change at runtime (`live-updates.md`), and `withPageSize(n)` to paginate lists. `server/discover`, capability
advertising and the spec's error codes (`-32602` unknown tool or missing `_meta`, `-32022` unsupported
version, `-32021` missing client capability) are handled for you.
