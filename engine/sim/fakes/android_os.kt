package android.os

import java.io.File
import sim.Clock

class Build {
    class VERSION {
        companion object {
            @JvmField val SDK_INT = 34
            @JvmField val RELEASE = "14"
        }
    }

    companion object {
        @JvmField val MODEL = "sim"
        @JvmField val MANUFACTURER = "sim"
    }
}

class Environment {
    companion object {
        @JvmStatic
        fun getExternalStorageDirectory() = File(System.getProperty("sim.home"), "sdcard")

        @JvmStatic
        fun isExternalStorageManager() = true
    }
}

class SystemClock {
    companion object {
        @JvmStatic
        fun elapsedRealtime() = Clock.now - 1_799_999_000_000L

        @JvmStatic
        fun uptimeMillis() = elapsedRealtime()
    }
}
