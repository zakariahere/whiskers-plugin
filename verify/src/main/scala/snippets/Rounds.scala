package snippets

import cats.effect.{IO, Ref}
import io.circe.{Decoder, Json}
import whiskers._
import whiskers.server._

object Rounds {

  final case class NoteId(id: Int)
  object NoteId {
    implicit val decoder: Decoder[NoteId] = Decoder.forProduct1("id")(NoteId.apply)
  }

  // snip:start confirm
  def deleteNote(notes: Ref[IO, Map[Int, String]]): ServerTool[IO] =
    ServerTool.typed[IO, NoteId](
      Tool("delete_note", "Deletes a note after the user confirms", Schema.obj(List("id"), "id" -> Schema.integer("The note's id")))
        .withAnnotations(ToolAnnotations(destructiveHint = Some(true)))
    ) { (in, ctx) =>
      ctx.confirm("confirm_delete", s"Delete note ${in.id}?") {
        case true  => notes.update(_ - in.id).as(Reply.complete(CallToolResult.text(s"Deleted note ${in.id}")))
        case false => IO.pure(Reply.complete(CallToolResult.text("Kept it.")))
      }
    }
  // snip:end

  // snip:start elicit-form
  final case class Booking(date: String, guests: Int)
  object Booking {
    implicit val decoder: Decoder[Booking] = Decoder.forProduct2("date", "guests")(Booking.apply)
  }

  val bookTable: ServerTool[IO] =
    ServerTool[IO](Tool("book_table", "Books a table. Asks the user for the date and party size.", Tool.NoArguments)) {
      (_, ctx) =>
        // A flat object of primitive fields: that is all a form elicitation may ask for.
        val form = InputRequest.elicitForm(
          "When, and for how many people?",
          Schema.obj(List("date", "guests"), "date" -> Schema.string("ISO date, e.g. 2026-12-24"), "guests" -> Schema.integer("Party size"))
        )
        ctx.elicit("details", form) {
          case ElicitResult.Accept(content) =>
            Json.fromJsonObject(content).as[Booking] match {
              case Right(b) => IO.pure(Reply.complete(CallToolResult.text(s"Booked for ${b.guests} on ${b.date}.")))
              case Left(_)  => IO.pure(Reply.complete(CallToolResult.error("The form came back incomplete.")))
            }
          case ElicitResult.Decline | ElicitResult.Cancel =>
            IO.pure(Reply.complete(CallToolResult.text("No booking made.")))
        }
    }
  // snip:end

  final case class Transfer(from: String, to: String, amount: BigDecimal)
  object Transfer {
    implicit val decoder: Decoder[Transfer] = Decoder.forProduct3("from", "to", "amount")(Transfer.apply)
  }

  trait Bank {
    def balance(account: String): IO[BigDecimal]
    def send(t: Transfer, code: String): IO[Unit]
  }

  val transferTool: Tool = Tool(
    "transfer",
    "Sends money between accounts. Asks the user to confirm and to enter a one-time code.",
    Schema.obj(
      List("from", "to", "amount"),
      "from"   -> Schema.string("Source account"),
      "to"     -> Schema.string("Target account"),
      "amount" -> Schema.number("Amount in EUR")
    )
  )

  // snip:start rerun
  // On each round the handler runs again from the top, with one more answer. Code before a question
  // therefore runs once per round: keep it to reads and checks. The write goes after the last answer.
  def transfer(bank: Bank): ServerTool[IO] =
    ServerTool.typed[IO, Transfer](transferTool) { (t, ctx) =>
      bank.balance(t.from).flatMap { balance => // a read: harmless to repeat
        ctx.confirm("confirm", s"Send ${t.amount} EUR from ${t.from} (balance $balance) to ${t.to}?") {
          case false => IO.pure(Reply.complete(CallToolResult.text("Cancelled.")))
          case true =>
            val otp = InputRequest.elicitForm("Enter the code we sent you", Schema.obj(List("code"), "code" -> Schema.string("6 digits")))
            ctx.elicit("otp", otp) {
              case ElicitResult.Accept(form) =>
                val code = form("code").flatMap(_.asString).getOrElse("")
                bank.send(t, code).as(Reply.complete(CallToolResult.text("Sent."))) // the only write
              case _ => IO.pure(Reply.complete(CallToolResult.text("Cancelled.")))
            }
        }
      }
    }
  // snip:end

  // snip:start signed-state
  // Every instance behind the load balancer must use the same key, so read it from the environment.
  // At least 32 random bytes, e.g. `openssl rand -base64 32`.
  def production(info: Implementation): IO[McpServer.Builder[IO]] =
    IO(sys.env.get("MCP_STATE_KEY")).flatMap {
      case Some(base64) =>
        IO(java.util.Base64.getDecoder.decode(base64))
          .map(key => McpServer.builder[IO](info).withRequestState(RequestState.signed(key)))
      case None => IO.raiseError(new IllegalStateException("MCP_STATE_KEY is not set"))
    }
  // snip:end
}
