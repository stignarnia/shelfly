package xyz.stignarnia.dataWebdav

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Whether the system lets this app talk to addresses on the local network.
 */
internal fun interface LocalNetworkAccess {
  fun isGranted(): Boolean
}

/**
 * ACCESS_LOCAL_NETWORK became a runtime permission in Android 17; below that INTERNET covers local addresses too.
 */
internal class AndroidLocalNetworkAccess(
  private val context: Context,
) : LocalNetworkAccess {
  override fun isGranted(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
      context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
}

private const val BYTE_MASK = 0xFF

/**
 * Names that only ever resolve on the local network: mDNS ones, and bare ones with no domain.
 * They are recognised without a lookup because the lookup itself can be what the system blocks.
 */
internal fun isLocalHostName(host: String): Boolean = host.endsWith(".local", ignoreCase = true) || ('.' !in host && ':' !in host)

internal fun InetAddress.isLocalNetwork(): Boolean {
  if (isLoopbackAddress) return false
  if (isSiteLocalAddress || isLinkLocalAddress) return true
  val first = address[0].toInt() and BYTE_MASK
  val second = address[1].toInt() and BYTE_MASK
  return when (this) {
    // Unique local addresses, fc00::/7.
    is Inet6Address -> first and 0xFE == 0xFC

    // Carrier-grade NAT, 100.64.0.0/10.
    else -> first == 100 && second and 0xC0 == 64
  }
}
