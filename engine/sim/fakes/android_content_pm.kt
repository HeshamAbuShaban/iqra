package android.content.pm

class PackageInfo {
    @JvmField
    var versionCode = 0

    @JvmField
    var versionName: String? = "sim"

    fun getLongVersionCode() = 0L
}

class PackageManager {
    class PackageInfoFlags {
        companion object {
            @JvmStatic
            fun of(flags: Long) = PackageInfoFlags()
        }
    }

    fun getPackageInfo(name: String, flags: Int) = PackageInfo()
    fun getPackageInfo(name: String, flags: PackageInfoFlags) = PackageInfo()
}
