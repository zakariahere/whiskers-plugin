---
type: llm
focus: { source: file, path: Server.scala }
---

PASS if Server.scala is plausible whiskers code: `import whiskers._` (or `.*`), a `Tool("add", <description>,
<schema>)` whose schema is a JSON object with integer properties `a` and `b`, a circe `Decoder` for the arguments,
`ServerTool.simple` (or `typed`) returning `CallToolResult`, `McpServer.builder[IO](Implementation(...))...build`,
and `StdioServer.run(server)` from an `IOApp`. Nothing may be written to stdout.
FAIL if it uses the Java or TypeScript MCP SDK's API, writes an `initialize` handler or session state, invents
methods, or prints to stdout.
