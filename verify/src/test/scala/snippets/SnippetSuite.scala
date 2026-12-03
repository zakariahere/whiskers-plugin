package snippets

import cats.effect.{IO, Ref}
import io.circe.JsonObject
import io.circe.syntax._
import munit.CatsEffectSuite
import scala.concurrent.duration._
import whiskers._
import whiskers.client.{ClientTransport, InputHandler, McpClient}
import whiskers.server._

class SnippetSuite extends CatsEffectSuite {

  // snip:start local-test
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
  // snip:end

  // snip:start mrtr-test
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
  // snip:end

  test("the transfer writes exactly once, after every answer") {
    val handler = new InputHandler[IO] {
      def capabilities(base: ClientCapabilities): ClientCapabilities =
        InputHandler.elicitation[IO]()(_ => IO.pure(ElicitResult.Decline)).capabilities(base)
      def answer(request: InputRequest): IO[io.circe.Json] =
        IO.pure {
          val confirm = request.params("message").flatMap(_.asString).exists(_.startsWith("Send"))
          val content = if (confirm) JsonObject("confirm" -> true.asJson) else JsonObject("code" -> "123456".asJson)
          JsonObject("action" -> "accept".asJson, "content" -> content.asJson).asJson
        }
    }
    for {
      reads  <- Ref.of[IO, Int](0)
      sends  <- Ref.of[IO, List[String]](Nil)
      bank    = new Rounds.Bank {
                  def balance(account: String): IO[BigDecimal]      = reads.update(_ + 1).as(BigDecimal(100))
                  def send(t: Rounds.Transfer, code: String): IO[Unit] = sends.update(code :: _)
                }
      server  = McpServer.builder[IO](Implementation("bank", "0")).withTool(Rounds.transfer(bank)).build
      client <- McpClient(ClientTransport.local(server), Implementation("test", "0"))
      result <- client
                  .withInputHandler(handler)
                  .callTool("transfer", JsonObject("from" -> "a".asJson, "to" -> "b".asJson, "amount" -> 10.asJson))
      r      <- reads.get
      s      <- sends.get
    } yield {
      assertEquals(result.text, "Sent.")
      assertEquals(r, 3) // the handler ran three times: no answer, one answer, two answers
      assertEquals(s, List("123456")) // but the write happened once
    }
  }

  test("a task tool runs as a task for clients that declare the extension, and inline for the others") {
    Deploy.deployServer(Implementation("deploy", "0")).use { server =>
      for {
        client <- McpClient(ClientTransport.local(server), Implementation("test", "0"))
        tasked <- client.withInputHandler(answering(yes = true)).withTasks(10.millis).callTool("deploy")
        inline <- client.withInputHandler(answering(yes = false)).callTool("deploy")
      } yield {
        assertEquals(tasked.text, "Deployed.")
        assertEquals(inline.text, "Aborted.")
      }
    }
  }

  test("skills and apps build") {
    assert(SkillsAndApps.inMemory.isRight, SkillsAndApps.inMemory.toString)
    assertEquals(Apps.resourceUriOf(SkillsAndApps.forecastWithApp), Some("ui://weather/dashboard"))
  }

  test("completion suggests owners") {
    for {
      client <- McpClient(
                  ClientTransport.local(McpServer.builder[IO](Implementation("gh", "0")).withResourceTemplate(Live.repos).build),
                  Implementation("test", "0")
                )
      values <- Live.suggest(client)
    } yield assertEquals(values, List("typelevel"))
  }

  test("dynamic tools appear once registered") {
    for {
      live   <- Live.live(Implementation("live", "0"))
      client <- McpClient(ClientTransport.local(live.server), Implementation("test", "0"))
      before <- client.listTools
      _      <- live.addTool(Servers.forecast)
      after  <- client.listTools
    } yield {
      assertEquals(before, Nil)
      assertEquals(after.map(_.name), List("forecast"))
    }
  }
}
