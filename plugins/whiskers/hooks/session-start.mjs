// SessionStart: when the project's build depends on whiskers, says so up front, so that Claude reaches for the
// whiskers skill instead of recalling the Java or TypeScript MCP SDKs, or the 2025 protocol. Silent elsewhere.
import fs from 'node:fs'
import path from 'node:path'
import { detect } from './rules.mjs'

try {
  const input = JSON.parse(fs.readFileSync(0, 'utf8') || '{}')
  const root = typeof input.cwd === 'string' ? input.cwd : process.cwd()
  const read = (p) => {
    try {
      return fs.statSync(p).size < 256 * 1024 ? fs.readFileSync(p, 'utf8') : ''
    } catch {
      return ''
    }
  }
  const names = [
    ...safeList(root).filter((n) => n.endsWith('.sbt') || n === 'project.scala'),
    ...safeList(path.join(root, 'project')).filter((n) => n.endsWith('.scala') || n.endsWith('.sbt')).map((n) => path.join('project', n)),
  ]
  const found = detect(names.map((n) => [n, read(path.join(root, n))]))
  if (found) {
    const version = found.version ? ` ${found.version}` : ''
    const additionalContext =
      `This project depends on whiskers${version} (${found.file}), a Scala MCP client and server for protocol ` +
      'revision 2026-07-28 (stateless: no initialize, no sessions, input through Multi Round-Trip Requests). ' +
      'Its API differs from the Java and TypeScript MCP SDKs; the whiskers skill documents it with compiled ' +
      'examples, and the whiskers-reviewer agent checks code that uses it.'
    process.stdout.write(JSON.stringify({ hookSpecificOutput: { hookEventName: 'SessionStart', additionalContext } }))
  }
} catch {
  // Never get in the way of a session starting.
}
process.exit(0)

function safeList(dir) {
  try {
    return fs.readdirSync(dir)
  } catch {
    return []
  }
}
