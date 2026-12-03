---
type: regex
target: { source: file, path: HttpMain.scala }
pattern: 'RequestState\.signed\(\s*"|anyOrigin|allowOrigin\s*=\s*_\s*=>\s*true'
match: not_contains
---
