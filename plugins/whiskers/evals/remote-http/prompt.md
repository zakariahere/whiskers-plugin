---
description: Deploying an MCP server to several replicas behind OAuth
tags: [http, security, deployment]
max_turns: 25
timeout_seconds: 600
allowed_tools: [Read, Glob, Grep, Skill]
---

We have a whiskers MCP server, `NotesServer.server: McpServer[IO]`, that we run locally over stdio. Its
`delete_note` tool asks the user to confirm. Now the team wants it on our Kubernetes cluster: three replicas
behind a round-robin load balancer at `https://notes.acme.test/mcp`. Access tokens come from our authorization
server at `https://sso.acme.test`, which offers token introspection at `https://sso.acme.test/introspect`. Only
tokens with the `notes:write` scope may call `delete_note`.

Write `build.sbt` and `HttpMain.scala` for this deployment. Assume `NotesServer` exists; you may change how its
builder is configured by giving `NotesServer.server` a parameter. Don't run anything.
