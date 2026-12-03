package myserver

import cats.effect.{IO, IOApp}
import whiskers.stdio.StdioServer

/**
 * Serves MCP over stdio, which is how desktop hosts such as Claude Code launch a server.
 *
 * stdout carries JSON-RPC: everything else goes to stderr.
 */
object Main extends IOApp.Simple:
  def run: IO[Unit] =
    IO.consoleForIO.errorln(s"${Server.info.name} ${Server.info.version} on stdio") *>
      StdioServer.run(Server())
