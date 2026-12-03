# Extensions: Tasks, Skills, MCP Apps

Extensions are negotiated per request in `capabilities.extensions`. A feature applies only to a client that
declared the extension on that very request.

## Tasks (`io.modelcontextprotocol/tasks`): long-running tools

`tools/call` returns a task handle at once. The client polls `tasks/get`, or listens for
`notifications/tasks`, until the task is done. In a task tool, `ctx.ask`/`confirm`/`elicit` **wait** for the
answer, because a task lives in one fiber. Meanwhile the task sits in `input_required`.

<!-- snip: Extensions.scala#task-tool -->
```scala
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
```

- The same body serves clients that did not declare the extension: it runs inline, and its questions turn into
  MRTR rounds. **The body then re-runs from the top on each round**, so the re-run rule still applies: no writes
  before the last question.
- `ServerTool.task(tool, required = true)` refuses those clients with `-32021`. Use it for work that cannot
  finish within one HTTP request. `build` fails when such a tool has no `withTasks`.
- `ctx.status(message)` sets the `statusMessage` that pollers see. A tool result with `isError` still ends
  `completed`; `failed` is only for JSON-RPC errors.
- `TaskManager.inMemory` keeps tasks in one process (ttl 1 hour by default). Over HTTP, requests about a task carry
  `Mcp-Name: <taskId>` so that a load balancer can pin them to the right instance.

<!-- snip: Extensions.scala#task-client -->
```scala
def deploy(client: McpClient[IO]): IO[String] =
  client.withTasks().callTool("deploy").map(_.text) // polls, and answers input_required with the InputHandler

def deployInBackground(client: McpClient[IO]): IO[String] =
  client.withTasks().startTool("deploy").flatMap {
    case Left(task)    => IO.println(s"started ${task.taskId}") *> client.withTasks().awaitTask(task).map(_.text)
    case Right(result) => IO.pure(result.text) // the server ran it inline
  }
```

Cancelling the fiber that waits on a task also sends `tasks/cancel`. `getTask`, `updateTask` and `cancelTask`
are there for manual control.

## Skills (`io.modelcontextprotocol/skills`)

Publishes [Agent Skills](https://agentskills.io) as `skill://` resources:

<!-- snip: Extensions.scala#skills -->
```scala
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
```

The server answers `skills/list` and `skills/get` with the frontmatter, passed on verbatim, plus a manifest
with each file's `sha256` digest and size. Files are served through `resources/read` and directories through
`resources/directory/read`. A skill's `name` must match its directory, and dotfiles are skipped. On the client,
`listSkills`, `getSkill` and `readDirectory` fetch them, and `Skill.verify(entry, contents)` checks a file against
its digest before a host uses it.

## MCP Apps (`io.modelcontextprotocol/ui`), server side

A tool names an HTML `ui://` resource that the host renders in a sandboxed iframe next to the result:

<!-- snip: Extensions.scala#app -->
```scala
val dashboardHtml: String = "<!doctype html><html><body><div id=\"app\"></div></body></html>"

val dashboard: ServerResource[IO] =
  ServerResource.app[IO](
    "ui://weather/dashboard",
    "Weather dashboard",
    Apps.ResourceMeta(csp = Some(Apps.Csp(connectDomains = List("https://api.weather.example"))))
  )(IO.pure(dashboardHtml)) // no data in the HTML: the app gets the tool's input and result from the host

val forecastWithApp: Tool = Servers.forecast.tool.withApp("ui://weather/dashboard")
```

`Apps.Csp` lists the origins the app may reach (empty means no network), and `Apps.Permissions` lists camera,
microphone, geolocation and clipboard. `Apps.supported(ctx.clientCapabilities)` says whether the host will render
the app, so that the text result can say more when it will not. `withApp(uri, List(Apps.Visibility.App))` hides a
tool from the model so that only the app can call it. The host side (the iframe and its bridge) is out of scope.
