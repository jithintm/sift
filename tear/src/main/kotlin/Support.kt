import dev.tear.host.*
import dev.tear.host.json.*

fun op(name: String, vararg args: Pair<String, Int>): Choice =
    Choice.exact(jsonObj(listOf("op" to jsonStr(name)).plus(args.map { it.first to jsonInt(it.second) }).toMap()))

val JsonValue.op: String get() = (this as JsonObject)["op"]!!.asString!!
fun JsonValue.arg(name: String): Int = (this as JsonObject)[name]!!.asInt!!

/** One model: an app object that takes actions and checks itself once quiet. */
abstract class Model<A : Model.App>(
    private val id: String, private val about: String, private val steps: Int, private val make: () -> A,
) : TearTest<Unit> {
    interface App : TearHostApp {
        fun choices(): List<Choice>
        fun run(action: JsonValue)
        fun invariants()
        override fun act(action: JsonValue): JsonValue { run(action); return JsonNull }
    }

    override fun info() = dev.tear.host.wire.TestInfo(id = id, description = about, maxSteps = steps, hosts = listOf("app"))
    override fun hosts(): Map<String, (HostCtx) -> TearHostApp> = mapOf("app" to { _ -> make() })
    override fun state() = Unit
    override fun choices(w: World<Unit>) = app(w).choices()
    override fun act(w: World<Unit>, action: JsonValue) { w.send("app", action) }
    override fun check(w: World<Unit>) = app(w).invariants()
    @Suppress("UNCHECKED_CAST")
    private fun app(w: World<Unit>) = w.hostApp("app") as A
}
