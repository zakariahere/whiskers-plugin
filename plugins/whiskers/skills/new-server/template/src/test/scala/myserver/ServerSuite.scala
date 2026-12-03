package myserver

import cats.effect.IO
import io.circe.JsonObject
import io.circe.syntax.*
import munit.CatsEffectSuite
import whiskers.*
import whiskers.client.{ClientTransport, McpClient}

/** A real McpClient against the server in memory: real JSON, no ports, no processes. */
class ServerSuite extends CatsEffectSuite:

  def client: IO[McpClient[IO]] = McpClient(ClientTransport.local(Server()), Implementation("test", "0"))

  test("lists the tools") {
    client.flatMap(_.listTools).map(tools => assertEquals(tools.map(_.name), List("current_time")))
  }

  test("current_time answers for a valid zone") {
    client.flatMap(_.callTool("current_time", JsonObject("zone" -> "Asia/Tokyo".asJson))).map { result =>
      assert(!result.isError, result.text)
      assert(result.text.endsWith("[Asia/Tokyo]"), result.text)
    }
  }

  test("an unknown zone is an error result the model can read") {
    client.flatMap(_.callTool("current_time", JsonObject("zone" -> "Mars/Olympus".asJson))).map { result =>
      assert(result.isError)
      assert(result.text.contains("Unknown time zone"), result.text)
    }
  }

  test("missing arguments are an error result too") {
    client.flatMap(_.callTool("current_time")).map(result => assert(result.isError, result.text))
  }
