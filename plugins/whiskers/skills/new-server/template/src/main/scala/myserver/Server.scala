package myserver

import cats.effect.IO
import whiskers.*
import whiskers.server.*

/** The MCP server, independent of its transport, so that tests can drive it in memory. */
object Server:

  val info: Implementation = Implementation("my-server", "0.1.0")

  /** What the model reads first: what the server is for, and which tool to use when. */
  val instructions: String = "Tells the time. Use current_time with an IANA zone id."

  def apply(tools: List[ServerTool[IO]] = Tools.all): McpServer[IO] =
    tools
      .foldLeft(McpServer.builder[IO](info).withInstructions(instructions))(_.withTool(_))
      .build // fails fast on duplicate tool names
