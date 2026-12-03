package snippets

import cats.effect.{IO, Resource}
import io.circe.JsonObject
import io.circe.syntax._
import org.http4s.implicits._
import whiskers._
import whiskers.client.{InputHandler, McpClient}
import whiskers.http4s.WhiskersEmber
import whiskers.stdio.StdioClient

object Clients {

  // snip:start stdio-client
  // Launches the server as a child process and talks to it over its stdin and stdout.
  val notes: Resource[IO, McpClient[IO]] =
    StdioClient
      .process[IO]("java", List("-jar", "notes-server.jar"))
      .evalMap(transport => McpClient(transport, Implementation("my-app", "1.0.0")))
  // snip:end

  // snip:start http-client
  val remote: Resource[IO, McpClient[IO]] =
    WhiskersEmber.client[IO](uri"http://127.0.0.1:8080/mcp", Implementation("my-app", "1.0.0"))
  // snip:end

  // snip:start call-tool
  def addAndRead(client: McpClient[IO]): IO[String] =
    for {
      tools  <- client.listTools // cached for as long as the server's ttlMs allows
      _      <- IO.raiseUnless(tools.exists(_.name == "add_note"))(new IllegalStateException("no add_note tool"))
      result <- client.callTool("add_note", JsonObject("title" -> "cats".asJson, "body" -> "purr".asJson))
      _      <- IO.raiseWhen(result.isError)(new RuntimeException(s"add_note failed: ${result.text}"))
      note   <- client.readResource("notes://1")
    } yield note.collect { case ResourceContents.Text(_, text, _, _) => text }.mkString
  // snip:end

  // snip:start input-handler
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
  // snip:end

  // snip:start prompts-and-pages
  def browse(client: McpClient[IO]): IO[Unit] =
    for {
      prompt <- client.getPrompt("code_review", Map("language" -> "scala", "code" -> "val x = 1"))
      _      <- IO.println(prompt.messages.size)
      first  <- client.listPage[Tool](Protocol.Method.ToolsList, "tools", cursor = None) // one page at a time
      _      <- IO.println(s"${first.items.size} tools, more: ${first.nextCursor.isDefined}")
    } yield ()
  // snip:end

  // snip:start era
  def describe(client: McpClient[IO]): IO[String] =
    client.protocolEra.map {
      case McpClient.Era.Modern             => "MCP 2026-07-28: stateless"
      case McpClient.Era.Legacy(version, _) => s"an initialize-era server ($version), handled for you"
    }
  // snip:end
}
