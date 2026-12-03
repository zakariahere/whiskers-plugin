---
type: llm
focus: { source: file, path: Reindex.scala }
---

PASS if Reindex.scala defines `reindex` with `ServerTool.task` or `ServerTool.typedTask` (optionally
`required = true`, since the work outlasts a request), opens `TaskManager.inMemory[IO](...)` as a `Resource` and
passes it to `.withTasks(...)`, reports progress with `ctx.status(...)`, and asks with `ctx.confirm` before
`dropOld`, which runs only on a "yes". Bonus, not required: a `ServerNotifier` passed to both the manager and
`withNotifier`.
FAIL if it blocks a normal tool call for the whole duration, writes its own polling protocol, starts the work
before or regardless of the confirmation, or invents APIs.
