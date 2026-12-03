package snippets

// snip:start imports
import cats.effect.{IO, IOApp}
import io.circe.syntax._
import io.circe.{Decoder, Json, JsonObject}
import whiskers._
import whiskers.server._
import whiskers.stdio.StdioServer
// snip:end

object Hello extends IOApp.Simple {

  // snip:start hello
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
  // snip:end
}

// snip:start schema-helper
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
// snip:end
