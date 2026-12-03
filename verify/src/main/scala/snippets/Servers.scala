package snippets

import cats.effect.{IO, Ref}
import io.circe.{Decoder, Encoder}
import whiskers._
import whiskers.server._

object Servers {

  // snip:start typed-tool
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
  // snip:end

  // snip:start structured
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
  // snip:end

  // snip:start errors
  // A failure the model should read and react to is a result with isError, not an exception.
  def withdraw(balance: Ref[IO, BigDecimal], amount: BigDecimal): IO[CallToolResult] =
    balance.modify { b =>
      if (amount > b) (b, CallToolResult.error(s"Insufficient funds: the balance is $b"))
      else (b - amount, CallToolResult.text(s"New balance: ${b - amount}"))
    }

  // A protocol problem (unknown resource, invalid parameters) is a JSON-RPC error with the spec's code.
  def notFound(uri: String): IO[Nothing] =
    IO.raiseError(McpException(McpError.invalidParams(s"Resource not found: $uri")))
  // snip:end

  // snip:start resources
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
  // snip:end

  // snip:start prompt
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
  // snip:end

  // snip:start server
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
  // snip:end
}
