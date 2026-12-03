package myserver

import cats.effect.IO
import io.circe.Decoder
import whiskers.*
import whiskers.server.*

import java.time.{ZoneId, ZonedDateTime}
import scala.util.Try

/**
 * The server's tools. Each one gets a snake_case name, a description that says what it does and when to use it,
 * an input schema with a description on every field whose format is not obvious, and a decoded argument type.
 *
 * Failures the model should react to are `CallToolResult.error`, not exceptions.
 */
object Tools:

  final case class TimeIn(zone: String) derives Decoder

  val currentTime: ServerTool[IO] =
    ServerTool.simple[IO, TimeIn](
      Tool(
        "current_time",
        "The current date and time in a time zone. Use it whenever an answer depends on the current time.",
        Schema.obj(List("zone"), "zone" -> Schema.string("IANA zone id, e.g. Europe/Luxembourg"))
      ).withAnnotations(ToolAnnotations(readOnlyHint = Some(true)))
    ) { in =>
      Try(ZoneId.of(in.zone)).toOption match
        case None       => IO.pure(CallToolResult.error(s"Unknown time zone ${in.zone}. Use an IANA id such as Europe/Paris."))
        case Some(zone) => IO.realTimeInstant.map(now => CallToolResult.text(ZonedDateTime.ofInstant(now, zone).toString))
    }

  val all: List[ServerTool[IO]] = List(currentTime)
