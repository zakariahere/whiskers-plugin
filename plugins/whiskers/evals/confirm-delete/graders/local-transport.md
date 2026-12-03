---
type: regex
target: { source: file, path: src/test/scala/todo/TodoServerSuite.scala }
pattern: 'ClientTransport\.local[\s\S]*InputHandler|InputHandler[\s\S]*ClientTransport\.local'
---
