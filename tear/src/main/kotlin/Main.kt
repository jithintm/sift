import dev.tear.host.serveTests

fun main() = serveTests(listOf(SyncModel(), ImportModel(), RepeatModel(), UndoModel()))
