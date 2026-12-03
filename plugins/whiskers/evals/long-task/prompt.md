---
description: A long-running tool as a Tasks extension tool
tags: [tasks, extensions]
max_turns: 25
timeout_seconds: 600
allowed_tools: [Read, Glob, Grep, Skill]
---

Using whiskers, write `Reindex.scala`: an MCP server with one tool, `reindex(repo)`, that rebuilds the search
index of a large repository. It takes 10 to 20 minutes, which is longer than one HTTP request should stay open.
Before it deletes the old index, it must ask the user to confirm. Clients should be able to see its progress.

Assume a `trait Indexer { def build(repo: String): IO[Unit]; def dropOld(repo: String): IO[Unit] }`. Don't run
anything.
