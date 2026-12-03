package snippets

import cats.effect.{IO, Resource}
import java.nio.file.Paths
import whiskers._
import whiskers.client.McpClient
import whiskers.server._

object Deploy {

  def rollOut: IO[Unit] = IO.unit

  // snip:start task-tool
  def deployServer(info: Implementation): Resource[IO, McpServer[IO]] =
    for {
      notifier <- Resource.eval(ServerNotifier[IO]())
      tasks    <- TaskManager.inMemory[IO](notifier = Some(notifier)) // tasks live and die with this Resource
    } yield McpServer
      .builder[IO](info)
      .withNotifier(notifier) // so clients can listen for notifications/tasks instead of polling
      .withTasks(tasks)
      .withTool(ServerTool.task[IO](Tool("deploy", "Deploys the app to production. Takes minutes.", Tool.NoArguments)) {
        (_, ctx) =>
          for {
            ok <- ctx.confirm("go", "Deploy to production?") // a task waits in input_required meanwhile
            _  <- if (ok) ctx.status("rolling out") *> rollOut else IO.unit
          } yield CallToolResult.text(if (ok) "Deployed." else "Aborted.")
      })
      .build
  // snip:end

  // snip:start task-client
  def deploy(client: McpClient[IO]): IO[String] =
    client.withTasks().callTool("deploy").map(_.text) // polls, and answers input_required with the InputHandler

  def deployInBackground(client: McpClient[IO]): IO[String] =
    client.withTasks().startTool("deploy").flatMap {
      case Left(task)    => IO.println(s"started ${task.taskId}") *> client.withTasks().awaitTask(task).map(_.text)
      case Right(result) => IO.pure(result.text) // the server ran it inline
    }
  // snip:end
}

object SkillsAndApps {

  // snip:start skills
  // Every directory under ./skills that holds a SKILL.md becomes a skill://<path>/SKILL.md resource.
  def skillServer(info: Implementation): IO[McpServer[IO]] =
    SkillRegistry.fromDirectory[IO](Paths.get("skills")).map { skills =>
      McpServer.builder[IO](info).withSkills(skills).build
    }

  // Or in memory. Left(reason) when a name does not match its directory or the frontmatter is invalid.
  val inMemory: Either[String, SkillRegistry[IO]] =
    SkillRegistry.of[IO](
      SkillRegistry.Bundle("release-notes")(
        SkillRegistry.File.text(
          "SKILL.md",
          "---\nname: release-notes\ndescription: Writes release notes from merged PRs.\n---\n\nRead the PR titles, group them...\n"
        )
      )
    )
  // snip:end

  // snip:start app
  val dashboardHtml: String = "<!doctype html><html><body><div id=\"app\"></div></body></html>"

  val dashboard: ServerResource[IO] =
    ServerResource.app[IO](
      "ui://weather/dashboard",
      "Weather dashboard",
      Apps.ResourceMeta(csp = Some(Apps.Csp(connectDomains = List("https://api.weather.example"))))
    )(IO.pure(dashboardHtml)) // no data in the HTML: the app gets the tool's input and result from the host

  val forecastWithApp: Tool = Servers.forecast.tool.withApp("ui://weather/dashboard")
  // snip:end
}
