---
type: regex
target: { source: file, path: Server.scala }
pattern: 'IO\.println|[^.\w]println\(|System\.out'
match: not_contains
---
