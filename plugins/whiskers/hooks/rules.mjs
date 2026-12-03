// Cheap, high-precision checks on a file Claude just wrote. They warn and never block: a false alarm costs one
// sentence of context, and a missed one costs nothing that the reviewer agent will not catch later.

// The whiskers release the skill documents and verify/ compiles against.
export const WHISKERS_VERSION = '0.2.0'

const lineOf = (text, index) => text.slice(0, index).split('\n').length

const SCALA = /\.(scala|sc|sbt)$/i
// A file is about whiskers when it imports it or names the artifact; the bare word is too common to go by.
const USES = /^\s*import\s+whiskers\b|"whiskers(?:-model|-http4s)?"|io\.github\.zakariahere::whiskers/m

export function check(filePath, text) {
  const warnings = []
  const at = (index, message) => warnings.push(`line ${lineOf(text, index)}: ${message}`)

  if (!SCALA.test(filePath) || !USES.test(text)) return warnings

  if (/\.sbt$/i.test(filePath) || /[\\/]project[\\/][^\\/]+\.scala$/i.test(filePath)) {
    const old = /"whiskers[\w-]*"\s*%\s*"(0\.1\.[^"]*)"/.exec(text)
    if (old) at(old.index, `whiskers ${old[1]} predates subscriptions/listen, completion, OAuth and the extensions. ${WHISKERS_VERSION} is on Maven Central and is what the whiskers skill documents.`)
    return warnings
  }

  const cliOld = /io\.github\.zakariahere::whiskers[\w-]*:(0\.1\.\S+)/.exec(text)
  if (cliOld) at(cliOld.index, `whiskers ${cliOld[1]} is outdated; use ${WHISKERS_VERSION}.`)

  const javaSdk = /^\s*import\s+io\.modelcontextprotocol\b/m.exec(text)
  if (javaSdk) at(javaSdk.index, 'mixes the official Java MCP SDK (io.modelcontextprotocol) with whiskers. whiskers covers the same protocol in Scala; use one.')

  if (/McpServer\b/.test(text)) {
    const legacy = /"initialize"|Mcp-Session-Id/i.exec(text)
    if (legacy) at(legacy.index, 'MCP 2026-07-28 has no initialize handshake and no sessions. A whiskers server is stateless and answers server/discover itself; McpClient alone falls back to 2025 servers.')
  }

  if (/StdioServer\s*\.\s*(run|serve)\b/.test(text)) {
    const stdout = /(?<![\w.])println\s*\(|\bIO\.println\s*\(|\bIO\.print\s*\(|Console\[IO\]\.println|System\.out\b|IO\.consoleForIO\.println/.exec(text)
    if (stdout) at(stdout.index, 'this file serves MCP over stdio, where stdout carries JSON-RPC: one stray line breaks the client. Log to stderr (IO.consoleForIO.errorln, System.err).')
  }

  const literalKey = /RequestState\.signed\(\s*"/.exec(text)
  if (literalKey) at(literalKey.index, 'a requestState signing key written in the code. Read it from the environment or a secret store (32+ random bytes, the same on every instance).')

  const anyOrigin = /allowOrigin\s*=\s*(?:McpRoutes\.)?Config\.anyOrigin\b|allowOrigin\s*=\s*_\s*=>\s*true\b/.exec(text)
  if (anyOrigin) at(anyOrigin.index, 'accepting any Origin turns off the DNS-rebinding defence. Name the origins you trust in allowOrigin.')

  const exposed = /(?:ipv4|host)"0\.0\.0\.0"|Host\.fromString\(\s*"0\.0\.0\.0"\s*\)|ipv6"::"/.exec(text)
  if (exposed && /WhiskersEmber\.server|McpRoutes\s*\(/.test(text) && !/ResourceAuth|auth\s*=\s*Some\(/.test(text))
    at(exposed.index, 'binds MCP to every interface with no ResourceAuth: anyone who can reach the port can call every tool. Keep the default 127.0.0.1, or pass auth = Some(ResourceAuth(...)).')

  const unsafe = /\.unsafeRun(Sync|AndForget)\s*\(/.exec(text)
  if (unsafe) at(unsafe.index, `unsafeRun${unsafe[1]} leaves the effect. Handlers return F[...]; compose them (IOApp, Resource.use).`)

  const task = /ServerTool\s*\.\s*(?:typedTask|task)\b/.exec(text)
  if (task && /McpServer\s*\.\s*builder\b/.test(text) && !/\.withTasks\s*\(/.test(text))
    at(task.index, 'a task tool on a builder without .withTasks(manager): it never runs as a task (required = true even fails the build). Open TaskManager.inMemory[IO]() and pass it to withTasks.')

  return warnings
}

// The build file of a project root that depends on whiskers, and the version it pins, if any.
export function detect(files) {
  for (const [name, text] of files) {
    const dep = /"io\.github\.zakariahere"\s*%%\s*"whiskers(?:-model|-http4s)?"(?:\s*%\s*"([^"]+)")?/.exec(text)
    const cli = /io\.github\.zakariahere::whiskers(?:-model|-http4s)?:([\w.-]+)/.exec(text)
    if (!dep && !cli) continue
    const version = dep?.[1] ?? cli?.[1] ?? /whiskers\w*Version\s*=\s*"([^"]+)"/i.exec(text)?.[1]
    return { file: name, version }
  }
  return null
}
