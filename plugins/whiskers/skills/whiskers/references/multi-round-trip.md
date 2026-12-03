# Asking the user mid-call: Multi Round-Trip Requests

In MCP 2026-07-28 a server can no longer send requests to the client during a call. When it needs input, it
**returns** `input_required` with the questions. The client asks the user and sends the **same** request again with
`inputResponses`. Earlier answers ride along in `requestState`, so no instance keeps anything in memory.

`ctx.confirm`, `ctx.elicit` and `ctx.ask` all work this way. When the answer is present, the continuation runs.
When it is not, the request ends there with `input_required`.

## A confirmation

<!-- snip: Rounds.scala#confirm -->
```scala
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
```

The key (`"confirm_delete"`) names the question. Use a different key for each question in a handler, and keep
the keys stable between rounds.

## A form

`InputRequest.elicitForm(message, schema)` asks for a flat object of primitive fields (string, number, integer,
boolean, enum). The answer is `ElicitResult.Accept(content)`, `Decline` or `Cancel`: handle all three.

<!-- snip: Rounds.scala#elicit-form -->
```scala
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
```

`InputRequest.elicitUrl(message, url)` sends the user to a page instead (a consent or payment page). Never ask
for passwords, API keys or card numbers through a form.

## The re-run rule

Each round runs the handler **again from the top**, with one more answer than the round before. Everything
before a question therefore runs once per round: three times for two questions. Keep that part to reads and
checks, and put every write after the last answer.

<!-- snip: Rounds.scala#rerun -->
```scala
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
```

Wrong: `orders.create(...) *> ctx.confirm(...)`. That creates one order per round.

## Signing `requestState`

The spec treats `requestState` as attacker-controlled. By default whiskers sends it unsigned, which suits a
single local process. Sign it for anything deployed:

<!-- snip: Rounds.scala#signed-state -->
```scala
// Every instance behind the load balancer must use the same key, so read it from the environment.
// At least 32 random bytes, e.g. `openssl rand -base64 32`.
def production(info: Implementation): IO[McpServer.Builder[IO]] =
  IO(sys.env.get("MCP_STATE_KEY")).flatMap {
    case Some(base64) =>
      IO(java.util.Base64.getDecoder.decode(base64))
        .map(key => McpServer.builder[IO](info).withRequestState(RequestState.signed(key)))
    case None => IO.raiseError(new IllegalStateException("MCP_STATE_KEY is not set"))
  }
```

Signed state is bound to the method and to the tool, prompt or resource name, and it expires (10 minutes by
default, `RequestState.signed(key, ttlMs)`). A client cannot forge it, replay it later, or move it to another
tool.

## Clients that cannot answer

A question needs the matching client capability (`elicitation`, or `elicitation.url` for URL mode). When the
client did not declare it, the server answers JSON-RPC `-32021` at once rather than waiting for an answer that
will never come. On the whiskers client, declaring the capability and answering both come from
`InputHandler.elicitation` (`clients.md`).

Sampling (`InputRequest.sampling`) and roots (`InputRequest.listRoots`) also exist as input requests, but the
spec deprecates them. To call a model from a tool, call a model API directly.
