---
description: A destructive tool that asks the user first, with tests for both answers
tags: [mrtr, testing, trigger]
max_turns: 30
timeout_seconds: 600
allowed_tools: [Read, Glob, Grep, Skill]
---

Using whiskers, write a small MCP server in Scala that keeps a to-do list in memory, with two tools:

- `add_task(title)` adds a task and returns its id
- `delete_task(id)` deletes a task, but only after the user confirms it in their MCP client

Write exactly these files:

- `src/main/scala/todo/TodoServer.scala`: the tools and a `def server(...): McpServer[IO]`
- `src/test/scala/todo/TodoServerSuite.scala`: tests with no network and no processes, covering a delete the user
  confirms and one the user refuses

Don't run sbt.
