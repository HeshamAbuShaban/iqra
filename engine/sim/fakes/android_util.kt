package android.util

/** Quiet, except for errors. `-Dlog=1` prints everything. */
class Log {
    companion object {
        private val all = System.getProperty("log") != null

        private fun say(level: String, tag: String, message: String?, e: Throwable?): Int {
            if (all || level == "E") println("$level/$tag $message" + (e?.let { " $it" } ?: ""))
            return 0
        }

        @JvmStatic fun d(tag: String, message: String) = say("D", tag, message, null)
        @JvmStatic fun i(tag: String, message: String) = say("I", tag, message, null)
        @JvmStatic fun w(tag: String, message: String) = say("W", tag, message, null)
        @JvmStatic fun w(tag: String, message: String?, e: Throwable?) = say("W", tag, message, e)
        @JvmStatic fun e(tag: String, message: String?, e: Throwable?) = say("E", tag, message, e)
    }
}
