package xyz.stignarnia.dataWebdav

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy

/**
 * Refuses plain HTTP to anything but a private address.
 *
 * The manifest can only permit cleartext for the whole app or for fixed host names, and a self-hosted server can be at any of them, so the limit is applied here.
 * It must be a network interceptor: that runs once the connection exists but before anything is written to it, and again for every redirect.
 * The address checked is therefore the one actually connected to, whatever the name resolved to a moment earlier.
 */
internal class PrivateCleartextInterceptor(
  private val isPrivate: (InetAddress) -> Boolean = { it.isLoopbackAddress || it.isLocalNetwork() },
) : Interceptor {
  override fun intercept(chain: Interceptor.Chain): Response {
    val request = chain.request()
    if (!request.isHttps) {
      val route = chain.connection()?.route()
      // Behind a proxy the address is the proxy's own and says nothing about the server.
      val address = route?.takeIf { it.proxy.type() == Proxy.Type.DIRECT }?.socketAddress?.address
      if (address == null || !isPrivate(address)) throw PublicCleartextException()
    }
    return chain.proceed(request)
  }
}

internal class PublicCleartextException : IOException("Plain HTTP is only allowed to private addresses.")
