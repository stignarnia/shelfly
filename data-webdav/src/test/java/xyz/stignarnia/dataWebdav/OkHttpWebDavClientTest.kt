package xyz.stignarnia.dataWebdav

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.net.InetAddress

class OkHttpWebDavClientTest {
  private lateinit var server: MockWebServer
  private lateinit var SUT: OkHttpWebDavClient

  private fun credentials() =
    WebDavCredentials(
      url = server.url("/backups").toString(),
      username = "user",
      password = "secret",
    )

  @Before
  fun setUp() {
    server = MockWebServer().apply { start() }
    SUT = createClient()
  }

  private fun createClient(
    isLocalNetworkGranted: Boolean = true,
    addresses: List<String>? = null,
    isPrivate: (InetAddress) -> Boolean = { true },
  ): OkHttpWebDavClient {
    val builder = OkHttpClient.Builder().addNetworkInterceptor(PrivateCleartextInterceptor(isPrivate))
    if (addresses != null) {
      builder.dns { addresses.map(InetAddress::getByName) }
    }
    return OkHttpWebDavClient(builder.build(), { isLocalNetworkGranted }, Dispatchers.Unconfined)
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  @Test
  fun `Should PUT the backup to the directory with basic auth`() =
    runTest {
      server.enqueue(MockResponse().setResponseCode(201))

      val result = SUT.put(credentials(), "shelfly_export_1.json", """{"version":3}""")

      assertThat(result.isSuccess).isTrue()
      val request = server.takeRequest()
      assertThat(request.method).isEqualTo("PUT")
      assertThat(request.path).isEqualTo("/backups/shelfly_export_1.json")
      assertThat(request.getHeader("Authorization")).startsWith("Basic ")
      assertThat(request.body.readUtf8()).isEqualTo("""{"version":3}""")
    }

  @Test
  fun `Should send no credentials to an anonymous server`() =
    runTest {
      server.enqueue(MockResponse().setResponseCode(207))

      val result = SUT.testConnection(credentials().copy(username = "", password = ""))

      assertThat(result.isSuccess).isTrue()
      assertThat(server.takeRequest().getHeader("Authorization")).isNull()
    }

  @Test
  fun `Should need local network access only for local servers`() =
    runTest {
      val expected =
        mapOf(
          "192.168.1.191" to true,
          "10.0.0.2" to true,
          "172.16.0.1" to true,
          "169.254.1.1" to true,
          "100.64.0.1" to true,
          "fd00::1" to true,
          "fe80::1" to true,
          "127.0.0.1" to false,
          "100.128.0.1" to false,
          "93.184.216.34" to false,
          "2606:4700::1111" to false,
        )

      expected.forEach { (address, isLocal) ->
        val client = createClient(isLocalNetworkGranted = false, addresses = listOf(address))
        val credentials = credentials().copy(url = "https://dav.example.com/")
        assertThat(client.needsLocalNetworkAccess(credentials)).isEqualTo(isLocal)
      }
    }

  @Test
  fun `Should recognise local host names without resolving them`() =
    runTest {
      val client = createClient(isLocalNetworkGranted = false, addresses = emptyList())

      assertThat(client.needsLocalNetworkAccess(credentials().copy(url = "http://nas.local:5000/"))).isTrue()
      assertThat(client.needsLocalNetworkAccess(credentials().copy(url = "http://nas/"))).isTrue()
    }

  @Test
  fun `Should not need local network access once it is granted`() =
    runTest {
      val client = createClient(isLocalNetworkGranted = true, addresses = listOf("192.168.1.191"))

      assertThat(client.needsLocalNetworkAccess(credentials().copy(url = "http://192.168.1.191/"))).isFalse()
    }

  @Test
  fun `Should blame the missing permission when a local server cannot be reached`() =
    runTest {
      val client = createClient(isLocalNetworkGranted = false, addresses = emptyList())

      val result = client.testConnection(credentials().copy(url = "http://nas.local/"))

      assertThat(result.exceptionOrNull()).isInstanceOf(WebDavError.LocalNetworkBlocked::class.java)
    }

  @Test
  fun `Should send nothing over plain HTTP to a server that is not private`() =
    runTest {
      val client = createClient(isPrivate = { false })

      val result = client.testConnection(credentials())

      assertThat(result.exceptionOrNull()).isInstanceOf(WebDavError.InsecureConnection::class.java)
      assertThat(server.requestCount).isEqualTo(0)
    }

  @Test
  fun `Should append a trailing slash to a directory url that lacks one`() =
    runTest {
      server.enqueue(MockResponse().setResponseCode(201))

      val noSlash = credentials().copy(url = server.url("/backups").toString())
      SUT.put(noSlash, "file.json", "{}")

      assertThat(server.takeRequest().path).isEqualTo("/backups/file.json")
    }

  @Test
  fun `Should read a backup back`() =
    runTest {
      server.enqueue(MockResponse().setResponseCode(200).setBody("""{"version":3}"""))

      val result = SUT.get(credentials(), "shelfly_export_1.json")

      assertThat(result.getOrNull()).isEqualTo("""{"version":3}""")
      assertThat(server.takeRequest().method).isEqualTo("GET")
    }

  @Test
  fun `Should report a wrong password as Unauthorized rather than a generic failure`() =
    runTest {
      server.enqueue(MockResponse().setResponseCode(401))

      val result = SUT.testConnection(credentials())

      assertThat(result.exceptionOrNull()).isInstanceOf(WebDavError.Unauthorized::class.java)
    }

  @Test
  fun `Should report a forbidden response as Unauthorized too`() =
    runTest {
      server.enqueue(MockResponse().setResponseCode(403))

      val result = SUT.get(credentials(), "file.json")

      assertThat(result.exceptionOrNull()).isInstanceOf(WebDavError.Unauthorized::class.java)
    }

  @Test
  fun `Should create the directory when the test finds it missing`() =
    runTest {
      server.enqueue(MockResponse().setResponseCode(404))
      server.enqueue(MockResponse().setResponseCode(201))

      val result = SUT.testConnection(credentials())

      assertThat(result.isSuccess).isTrue()
      assertThat(server.takeRequest().method).isEqualTo("PROPFIND")
      assertThat(server.takeRequest().method).isEqualTo("MKCOL")
    }

  @Test
  fun `Should surface a directory that cannot be created as NotFound`() =
    runTest {
      server.enqueue(MockResponse().setResponseCode(404))
      server.enqueue(MockResponse().setResponseCode(404))

      val result = SUT.testConnection(credentials())

      assertThat(result.exceptionOrNull()).isInstanceOf(WebDavError.NotFound::class.java)
    }

  @Test
  fun `Should report an unreachable server rather than throwing`() =
    runTest {
      server.shutdown()

      val result = SUT.testConnection(credentials())

      assertThat(result.exceptionOrNull()).isInstanceOf(WebDavError.Unreachable::class.java)
    }

  @Test
  fun `Should reject an incomplete configuration without a network call`() =
    runTest {
      val result = SUT.testConnection(WebDavCredentials.EMPTY)

      assertThat(result.isFailure).isTrue()
      assertThat(server.requestCount).isEqualTo(0)
    }

  @Test
  fun `Should treat a delete of something already gone as success`() =
    runTest {
      server.enqueue(MockResponse().setResponseCode(404))

      val result = SUT.delete(credentials(), "gone.json")

      assertThat(result.isSuccess).isTrue()
    }

  @Test
  fun `Should list files and skip the directory itself`() =
    runTest {
      server.enqueue(
        MockResponse()
          .setResponseCode(207)
          .setBody(MULTISTATUS),
      )

      val files = SUT.list(credentials()).getOrThrow()

      assertThat(files.map { it.name })
        .containsExactly("shelfly_export_20260101000000.json", "shelfly_export_20260102000000.json")
      val request = server.takeRequest()
      assertThat(request.method).isEqualTo("PROPFIND")
      assertThat(request.getHeader("Depth")).isEqualTo("1")
    }

  @Test
  fun `Should parse last modified so retention can sort by age`() =
    runTest {
      server.enqueue(MockResponse().setResponseCode(207).setBody(MULTISTATUS))

      val files = SUT.list(credentials()).getOrThrow()

      val first = files.first { it.name == "shelfly_export_20260101000000.json" }
      val second = files.first { it.name == "shelfly_export_20260102000000.json" }
      assertThat(first.lastModifiedMillis).isGreaterThan(0)
      assertThat(second.lastModifiedMillis).isGreaterThan(first.lastModifiedMillis)
    }
}

/** Nextcloud-shaped response: uppercase "D:" prefix, directory listed first. */
private val MULTISTATUS =
  """
  <?xml version="1.0"?>
  <D:multistatus xmlns:D="DAV:">
    <D:response>
      <D:href>/backups/</D:href>
      <D:propstat>
        <D:prop>
          <D:resourcetype><D:collection/></D:resourcetype>
        </D:prop>
        <D:status>HTTP/1.1 200 OK</D:status>
      </D:propstat>
    </D:response>
    <D:response>
      <D:href>/backups/shelfly_export_20260101000000.json</D:href>
      <D:propstat>
        <D:prop>
          <D:getlastmodified>Thu, 01 Jan 2026 00:00:00 GMT</D:getlastmodified>
          <D:resourcetype/>
        </D:prop>
        <D:status>HTTP/1.1 200 OK</D:status>
      </D:propstat>
    </D:response>
    <D:response>
      <D:href>/backups/shelfly_export_20260102000000.json</D:href>
      <D:propstat>
        <D:prop>
          <D:getlastmodified>Fri, 02 Jan 2026 00:00:00 GMT</D:getlastmodified>
          <D:resourcetype/>
        </D:prop>
        <D:status>HTTP/1.1 200 OK</D:status>
      </D:propstat>
    </D:response>
  </D:multistatus>
  """.trimIndent()
