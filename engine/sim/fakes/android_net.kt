package android.net

/** No network: the app must not need one to judge a recitation. */
class Network
class NetworkCapabilities {
    fun hasTransport(i: Int) = false
}
class ConnectivityManager {
    fun getActiveNetwork(): Network? = null
    fun getNetworkCapabilities(n: Network?): NetworkCapabilities? = null
}
