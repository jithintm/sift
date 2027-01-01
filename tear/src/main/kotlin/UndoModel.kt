import com.jithintm.sift.core.*
import com.jithintm.sift.data.*
import dev.tear.host.*
import dev.tear.host.json.JsonValue

/** Undo puts back exactly what the screens could see before the change. */
class UndoModel : Model<UndoModel.Book>("undo", "undo restores", 10, ::Book) {
    class Book : Model.App {
        private val library = Library(Db(), "a")
        private val profile = library.profiles.first().id
        private var back: List<Change>? = null
        private var before: Map<String, Any>? = null
        private var after: Map<String, Any>? = null
        private var n = 0

        private fun live() = library.records[profile].orEmpty().values.filter { !it.deleted }.associate { it.key to it.body as Any }

        override fun choices(): List<Choice> = buildList {
            for (id in 0..1) { add(op("set", "id" to id)); add(op("delete", "id" to id)); add(op("twice", "id" to id)) }
            if (back != null) add(op("undo"))
        }

        override fun run(action: JsonValue) {
            fun change(body: Map<String, Any>?) = Change(profile, Kind.NOTE, "n${action.arg("id")}", body)
            if (action.op == "undo") {
                val want = before
                library.apply(back!!)
                back = null
                after = live(); before = want
                return
            }
            before = live(); after = null
            back = library.apply(when (action.op) {
                "set" -> listOf(change(mapOf("v" to "${++n}")))
                "delete" -> listOf(change(null))
                // One action that writes the same record twice, as a bulk edit may.
                else -> listOf(change(mapOf("v" to "${++n}")), change(mapOf("v" to "${++n}")))
            })
        }

        override fun invariants() {
            after?.let { assertCond(it == before, "undo-restores", "before $before, after undo $it") }
        }
    }
}
