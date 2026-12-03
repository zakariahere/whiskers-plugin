package snippets

import cats.effect.{IO, Ref}
import cats.syntax.all._
import whiskers._
import whiskers.client.McpClient
import whiskers.server._

object Live {

  // snip:start notifier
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
  // snip:end

  // snip:start listen
  def watch(client: McpClient[IO]): IO[Unit] =
    client.listen(SubscriptionFilter.empty.withToolsListChanged.withResources("notes://")).use { sub =>
      // `use` starts once the server has acknowledged the filter; leaving it closes the stream.
      IO.println(s"server agreed to: ${sub.acknowledged}") *>
        sub.events.evalMap {
          case ChangeEvent.ResourceUpdated(uri) => client.readResource(uri).flatMap(c => IO.println(s"$uri: $c"))
          case other                            => IO.println(s"changed: $other")
        }.compile.drain
    }
  // snip:end

  // snip:start completion
  def reposOf(owner: String): IO[Seq[String]] = IO.pure(if (owner == "typelevel") Seq("cats", "cats-effect") else Nil)

  val repos: ServerResourceTemplate[IO] =
    ServerResourceTemplate[IO](ResourceTemplate("github://{owner}/{repo}", "repository")) { (uri, vars, _) =>
      IO.pure(Reply.complete(List(ResourceContents.text(uri, s"${vars("owner")}/${vars("repo")}"))))
    }
      .withVariableValues("owner")(_ => IO.pure(Seq("typelevel", "http4s")))
      .withVariableValues("repo")(chosen => reposOf(chosen.getOrElse("owner", ""))) // sees what is already filled

  def suggest(client: McpClient[IO]): IO[List[String]] =
    client.complete(CompletionRef.ResourceRef("github://{owner}/{repo}"), "owner", "type").map(_.values)
  // snip:end

  // snip:start pagination
  def paged(info: Implementation, tools: List[ServerTool[IO]]): McpServer[IO] =
    tools.foldLeft(McpServer.builder[IO](info).withPageSize(50))(_.withTool(_)).build
  // McpClient.listTools follows the cursors. Cursors are opaque and stateless: any instance serves any page.
  // snip:end
}
