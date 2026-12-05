/*
 * Copyright (c) 2026 OkHttp Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package okhttp.android.test

import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import java.security.Security
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.junit5.StartStop
import okhttp3.ConnectionSpec
import okhttp3.NamedGroup
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.internal.platform.PlatformRegistry
import okhttp3.tls.internal.TlsUtil.localhost
import org.conscrypt.Conscrypt
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * [ConnectionSpec.namedGroups] on Android, per TLS provider and API level.
 */
@Tag("Slow")
class NamedGroupsTest {
  @StartStop
  private val server = MockWebServer()

  private val handshakeCertificates = localhost()

  private var conscryptInstalled = false

  @BeforeEach
  fun setUp() {
    // Needed because of Platform.resetForTests
    PlatformRegistry.applicationContext = ApplicationProvider.getApplicationContext<Context>()
  }

  @AfterEach
  fun tearDown() {
    if (conscryptInstalled) {
      Security.removeProvider("Conscrypt")
    }
  }

  @Test
  fun platformAndroid17AppliesNamedGroups() {
    assumeTrue(Build.VERSION.SDK_INT >= 37)

    server.namedGroups = listOf(NamedGroup.SECP384R1)

    assertNull(call(NamedGroup.SECP384R1))
    assertThrows(SSLHandshakeException::class.java) {
      call(NamedGroup.X25519)
    }
  }

  /**
   * Android 17 offers x25519, secp256r1, secp384r1 but supports X25519MLKEM768.
   * This is the main point.
   */
  @Test
  fun platformAndroid17PostQuantum() {
    assumeTrue(Build.VERSION.SDK_INT >= 37)

    server.namedGroups = listOf(NamedGroup.X25519MLKEM768)

    assertNull(call(NamedGroup.X25519MLKEM768))
    assertThrows(SSLHandshakeException::class.java) {
      call(NamedGroup.X25519)
    }
  }

  @Test
  fun platformAndroid17ToleratesUnknownGroup() {
    assumeTrue(Build.VERSION.SDK_INT >= 37)
    val futureGroup = NamedGroup.forJavaName("FutureGroup")

    server.namedGroups = listOf(NamedGroup.X25519)
    assertNull(call(futureGroup, NamedGroup.X25519))

    server.namedGroups = listOf(NamedGroup.SECP384R1)
    assertThrows(SSLHandshakeException::class.java) {
      call(futureGroup, NamedGroup.X25519)
    }
  }

  @Test
  fun platformBeforeAndroid17IgnoresNamedGroups() {
    assumeTrue(Build.VERSION.SDK_INT < 37)

    server.namedGroups = listOf(NamedGroup.SECP384R1)

    // Neither side can apply its setting, so the mismatch connects with the platform defaults.
    assertNull(call(NamedGroup.X25519))
  }

  @Test
  fun conscryptAppliesNamedGroups() {
    installConscrypt()

    server.namedGroups = listOf(NamedGroup.SECP384R1)

    // Conscrypt reports BoringSSL's name for the group.
    assertEquals("P-384", call(NamedGroup.SECP384R1))
    assertThrows(SSLHandshakeException::class.java) {
      call(NamedGroup.X25519)
    }
  }

  /** Conscrypt offers X25519MLKEM768 first by default, so negotiate x25519. */
  @Test
  fun conscryptClientNamedGroupsOverrideTheDefault() {
    installConscrypt()

    assertEquals("X25519", call(NamedGroup.X25519))
  }

  @Test
  fun conscryptToleratesUnknownGroup() {
    installConscrypt()

    assertEquals("X25519", call(NamedGroup.forJavaName("FutureGroup"), NamedGroup.X25519))
  }

  @Test
  fun conscryptPostQuantum() {
    installConscrypt()

    server.namedGroups = listOf(NamedGroup.X25519MLKEM768)

    assertEquals("X25519MLKEM768", call(NamedGroup.X25519MLKEM768))
  }

  private fun installConscrypt() {
    assumeTrue(Conscrypt.isAvailable(), "Conscrypt's native library is unavailable")
    Security.insertProviderAt(Conscrypt.newProviderBuilder().build(), 1)
    conscryptInstalled = true
  }

  /**
   * Makes an HTTPS call offering only [namedGroups], and returns the group Conscrypt reports
   * negotiating. Returns null on a platform socket because Android has no public API for the
   * negotiated group. The platform tests prove the setting with a restricted server instead.
   */
  private fun call(vararg namedGroups: NamedGroup): String? {
    server.useHttps(handshakeCertificates.sslSocketFactory())
    server.enqueue(MockResponse(body = "abc"))

    var groupName: String? = null
    val client =
      OkHttpClient
        .Builder()
        .sslSocketFactory(handshakeCertificates.sslSocketFactory(), handshakeCertificates.trustManager)
        .connectionSpecs(
          listOf(
            ConnectionSpec
              .Builder(ConnectionSpec.MODERN_TLS)
              .namedGroups(*namedGroups)
              .build(),
          ),
        ).addNetworkInterceptor { chain ->
          // Handshake has no negotiated group, and adding one isn't
          // simple. Only Conscrypt exposes it and reading it needs the SSLSocket.
          val socket = chain.connection()!!.socket() as SSLSocket
          if (conscryptInstalled && Conscrypt.isConscrypt(socket)) {
            groupName = Conscrypt.getGroupName(socket)
          }
          chain.proceed(chain.request())
        }.build()

    try {
      client.newCall(Request(server.url("/"))).execute().use {
        assertEquals("abc", it.body.string())
      }
    } finally {
      client.connectionPool.evictAll()
    }
    return groupName
  }
}
