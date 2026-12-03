---
description: The smallest whiskers MCP server over stdio, without the Java SDK or the 2025 handshake
tags: [basics, trigger]
max_turns: 15
allowed_tools: [Read, Glob, Grep, Skill]
---

I want to write an MCP server in Scala with whiskers. Create two files in the current directory:

- `build.sbt` for Scala 3 with the whiskers dependency
- `Server.scala`: a complete stdio MCP server with one tool, `add`, that adds two integers `a` and `b`.

Don't run anything.
