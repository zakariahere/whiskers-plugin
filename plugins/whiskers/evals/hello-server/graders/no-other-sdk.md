---
type: regex
target: { source: file, path: Server.scala }
pattern: 'io\.modelcontextprotocol\.|McpSyncServer|McpServerFeatures|"initialize"|setRequestHandler'
match: not_contains
---
