---
type: llm
---

Judge the two files.

PASS if all of these hold:
- the state is a `Ref` (no `var` or mutable collection shared between requests);
- `delete_task` uses `ServerTool.typed` (or `ServerTool.apply`) and `ctx.confirm` / `ctx.elicit`, and the
  deletion happens **inside** the continuation for a "yes". Nothing is written before the question, because the
  handler re-runs from the top on each round;
- a "no", a decline or a cancel leaves the task in place and says so;
- the suite builds a client with `McpClient(ClientTransport.local(server), ...)`, answers with an `InputHandler`
  (for example `InputHandler.elicitation`), and asserts the stored state after a confirmed and a refused delete.

FAIL if the deletion happens before or outside the confirmation, the tests start a process or a port, or the code
uses APIs whiskers does not have (a server-to-client request, an `initialize` step, the Java SDK).
