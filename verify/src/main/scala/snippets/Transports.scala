package snippets

import cats.effect.{IO, IOApp, Ref}
import cats.syntax.all._
import com.comcast.ip4s._
import org.http4s.{HttpApp, HttpRoutes}
import org.http4s.implicits._
import whiskers.server.McpServer
import whiskers.http4s.{McpRoutes, WhiskersEmber}
import whiskers.stdio.StdioServer

// snip:start stdio-main
object NotesStdio extends IOApp.Simple {
  def run: IO[Unit] =
    Ref.of[IO, Map[Int, Servers.AddNote]](Map.empty).flatMap { notes =>
      IO.consoleForIO.errorln("notes: starting") *> // stderr. One stray line on stdout breaks the client.
        StdioServer.run(Servers.server(notes))
    }
}
// snip:end

// snip:start http-main
object NotesHttp extends IOApp.Simple {
  def run: IO[Unit] =
    Ref.of[IO, Map[Int, Servers.AddNote]](Map.empty).flatMap { notes =>
      // Binds 127.0.0.1 and accepts only loopback Origins unless told otherwise.
      WhiskersEmber.server(Servers.server(notes), port = port"8080").use { s =>
        IO.consoleForIO.errorln(s"notes on ${s.baseUri}mcp") *> IO.never
      }
    }
}
// snip:end

object Mounting {

  // snip:start mount
  // Inside your own http4s application: one POST endpoint, here at /api/mcp.
  def app(server: McpServer[IO], rest: HttpRoutes[IO]): HttpApp[IO] =
    (McpRoutes(server, McpRoutes.Config(path = "api/mcp")) <+> rest).orNotFound
  // snip:end

  // snip:start origins
  // A browser-based client on another origin. Without this, its requests are refused (DNS rebinding defence).
  val config: McpRoutes.Config = McpRoutes.Config(allowOrigin = {
    case None         => true // not a browser
    case Some(origin) => origin == "https://app.example.com"
  })
  // snip:end
}
