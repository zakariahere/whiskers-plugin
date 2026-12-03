// node --test test/
import test from 'node:test'
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { check, detect, WHISKERS_VERSION } from '../plugins/whiskers/hooks/rules.mjs'

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), '..')
const hooks = path.join(root, 'plugins', 'whiskers', 'hooks')
const uses = 'import whiskers._\nimport whiskers.server._\n'

test('clean whiskers code passes', () => {
  const code = uses + 'val s = McpServer.builder[IO](Implementation("a", "1")).build\nStdioServer.run(s)\n'
  assert.deepEqual(check('A.scala', code), [])
})

test('every verify snippet is clean', () => {
  const dir = path.join(root, 'verify', 'src')
  const files = fs.readdirSync(dir, { recursive: true }).filter((f) => f.endsWith('.scala'))
  assert.ok(files.length > 5)
  for (const f of files) assert.deepEqual(check(f, fs.readFileSync(path.join(dir, f), 'utf8')), [], f)
})

test('the scaffold template is clean', () => {
  const dir = path.join(root, 'plugins', 'whiskers', 'skills', 'new-server', 'template')
  const files = fs.readdirSync(dir, { recursive: true }).filter((f) => /\.(scala|sbt)$/.test(f))
  assert.ok(files.length >= 4)
  for (const f of files) assert.deepEqual(check(f, fs.readFileSync(path.join(dir, f), 'utf8')), [], f)
})

test('stdout in a stdio server', () => {
  const server = uses + 'StdioServer.run(server)\n'
  assert.match(check('A.scala', server + 'IO.println("starting")').join(), /stdout carries JSON-RPC/)
  assert.match(check('A.scala', server + 'println("x")').join(), /stderr/)
  assert.match(check('A.scala', server + 'System.out.println("x")').join(), /stderr/)
  assert.deepEqual(check('A.scala', server + 'IO.consoleForIO.errorln("x")\nSystem.err.println("y")'), [])
  // a client may print what it likes
  assert.deepEqual(check('A.scala', uses + 'StdioClient.process[IO]("java")\nIO.println("x")'), [])
})

test('legacy protocol code in a server', () => {
  assert.match(check('A.scala', uses + 'McpServer.builder\ncase "initialize" =>').join(), /no initialize handshake/)
  assert.match(check('A.scala', uses + 'McpServer.builder\nheaders.get("Mcp-Session-Id")').join(), /no sessions/)
})

test('requestState key literals, any Origin, and an exposed port', () => {
  assert.match(check('A.scala', uses + 'RequestState.signed("hunter2hunter2".getBytes)').join(), /signing key/)
  assert.deepEqual(check('A.scala', uses + 'RequestState.signed(key)'), [])
  assert.match(check('A.scala', uses + 'McpRoutes.Config(allowOrigin = McpRoutes.Config.anyOrigin)').join(), /DNS-rebinding/)
  assert.match(check('A.scala', uses + 'McpRoutes.Config(allowOrigin = _ => true)').join(), /DNS-rebinding/)
  const open = uses + 'WhiskersEmber.server(server, host = ipv4"0.0.0.0")'
  assert.match(check('A.scala', open).join(), /every interface/)
  assert.deepEqual(check('A.scala', open.replace(')', ', auth = Some(auth))')), [])
})

test('task tools without a TaskManager', () => {
  const tool = uses + 'val t = ServerTool.task[IO](deploy) { (_, ctx) => ??? }\nMcpServer.builder[IO](info).withTool(t)'
  assert.match(check('A.scala', tool).join(), /withTasks/)
  assert.deepEqual(check('A.scala', tool + '.withTasks(tasks)'), [])
  // the tool alone, defined in another file than the builder
  assert.deepEqual(check('A.scala', uses + 'val t = ServerTool.typedTask[IO, A](deploy) { (a, ctx) => ??? }'), [])
})

test('the Java MCP SDK and unsafeRunSync', () => {
  assert.match(check('A.scala', 'import io.modelcontextprotocol.server.McpServer\n' + uses).join(), /Java MCP SDK/)
  assert.match(check('A.scala', uses + 'io.unsafeRunSync()').join(), /leaves the effect/)
})

test('files that do not use whiskers are left alone', () => {
  assert.deepEqual(check('A.scala', 'val whiskers = 3\nStdioServer.run(x)\nprintln("hi")'), [])
  assert.deepEqual(check('A.ts', 'import whiskers._\nprintln("x")'), [])
})

test('build files: old versions', () => {
  assert.match(check('build.sbt', '"io.github.zakariahere" %% "whiskers" % "0.1.0"').join(), new RegExp(WHISKERS_VERSION.replace(/\./g, '\\.')))
  assert.deepEqual(check('build.sbt', `"io.github.zakariahere" %% "whiskers" % "${WHISKERS_VERSION}"`), [])
  assert.match(check('Main.scala', '//> using dep io.github.zakariahere::whiskers-http4s:0.1.0\nimport whiskers._').join(), /outdated/)
})

test('detect finds the dependency and its version', () => {
  assert.deepEqual(detect([['build.sbt', '"io.github.zakariahere" %% "whiskers-http4s" % "0.2.0"']]), { file: 'build.sbt', version: '0.2.0' })
  assert.deepEqual(detect([['build.sbt', 'val whiskersVersion = "0.2.0"\n"io.github.zakariahere" %% "whiskers" % whiskersVersion']]), { file: 'build.sbt', version: '0.2.0' })
  assert.deepEqual(detect([['project.scala', '//> using dep io.github.zakariahere::whiskers:0.2.0']]), { file: 'project.scala', version: '0.2.0' })
  assert.equal(detect([['build.sbt', 'libraryDependencies += "org.typelevel" %% "cats-core" % "2.13.0"']]), null)
})

const run = (script, input) =>
  spawnSync(process.execPath, [path.join(hooks, script)], { input: JSON.stringify(input), encoding: 'utf8' })

test('check-scala.mjs emits additionalContext for a bad file and nothing for a clean one', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wsk-'))
  const bad = path.join(dir, 'Bad.scala')
  fs.writeFileSync(bad, uses + 'StdioServer.run(server)\nIO.println("ready")')
  const out = run('check-scala.mjs', { hook_event_name: 'PostToolUse', tool_name: 'Write', tool_input: { file_path: bad } })
  assert.equal(out.status, 0)
  const json = JSON.parse(out.stdout)
  assert.equal(json.hookSpecificOutput.hookEventName, 'PostToolUse')
  assert.match(json.hookSpecificOutput.additionalContext, /stderr/)

  const good = path.join(dir, 'Good.scala')
  fs.writeFileSync(good, uses + 'StdioServer.run(server)')
  const quiet = run('check-scala.mjs', { tool_input: { file_path: good } })
  assert.equal(quiet.status, 0)
  assert.equal(quiet.stdout, '')
})

test('check-scala.mjs survives garbage input and missing files', () => {
  const garbage = spawnSync(process.execPath, [path.join(hooks, 'check-scala.mjs')], { input: 'not json', encoding: 'utf8' })
  assert.equal(garbage.status, 0)
  assert.equal(run('check-scala.mjs', { tool_input: { file_path: '/no/such/file.scala' } }).status, 0)
})

test('session-start.mjs speaks up only in whiskers projects', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wsk-'))
  assert.equal(run('session-start.mjs', { cwd: dir, source: 'startup' }).stdout, '')
  fs.writeFileSync(path.join(dir, 'build.sbt'), '"io.github.zakariahere" %% "whiskers" % "0.2.0"')
  const out = run('session-start.mjs', { cwd: dir, source: 'startup' })
  assert.equal(out.status, 0)
  assert.match(JSON.parse(out.stdout).hookSpecificOutput.additionalContext, /whiskers 0\.2\.0 \(build\.sbt\)/)
})
