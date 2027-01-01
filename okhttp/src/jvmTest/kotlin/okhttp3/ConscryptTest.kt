/*
 * Copyright (C) 2018 Square, Inc.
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
package okhttp3

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import kotlin.test.assertFailsWith
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.junit5.StartStop
import okhttp3.TestUtil.assumeNetwork
import okhttp3.internal.platform.ConscryptPlatform
import okhttp3.internal.platform.Platform
import okhttp3.testing.PlatformRule
import org.conscrypt.Conscrypt
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

class ConscryptTest {
  @JvmField @RegisterExtension
  val platform = PlatformRule()

  @JvmField @RegisterExtension
  val clientTestRule = OkHttpClientTestRule()

  private val client = clientTestRule.newClient()

  private val handshakeCertificates = platform.localhostHandshakeCertificates()

  @StartStop
  private val server = MockWebServer()

  @BeforeEach fun setUp() {
    platform.assumeConscrypt()
  }

  @Test
  fun testTrustManager() {
    assertThat(Conscrypt.isConscrypt(Platform.get().platformTrustManager())).isTrue()
  }

  @Test
  @Disabled
  fun testMozilla() {
    assumeNetwork()

    val request = Request.Builder().url("https://mozilla.org/robots.txt").build()

    client.newCall(request).execute().use {
      assertThat(it.protocol).isEqualTo(Protocol.HTTP_2)
      assertThat(it.handshake!!.tlsVersion).isEqualTo(TlsVersion.TLS_1_3)
    }
  }

  @Test
  @Disabled
  fun testGoogle() {
    assumeNetwork()

    val request = Request.Builder().url("https://google.com/robots.txt").build()

    client.newCall(request).execute().use {
      assertThat(it.protocol).isEqualTo(Protocol.HTTP_2)
      if (it.handshake!!.tlsVersion != TlsVersion.TLS_1_3) {
        System.err.println("Flaky TLSv1.3 with google")
//    assertThat(it.handshake()!!.tlsVersion).isEqualTo(TlsVersion.TLS_1_3)
      }
    }
  }

  @Test
  fun testBuildIfSupported() {
    val actual = ConscryptPlatform.buildIfSupported()
    assertThat(actual).isNotNull()
  }

  @Test
  fun testVersion() {
    val version = Conscrypt.version()

    assertTrue(ConscryptPlatform.atLeastVersion(1, 4, 9))
    assertTrue(ConscryptPlatform.atLeastVersion(version.major()))
    assertTrue(ConscryptPlatform.atLeastVersion(version.major(), version.minor()))
    assertTrue(ConscryptPlatform.atLeastVersion(version.major(), version.minor(), version.patch()))
    assertFalse(ConscryptPlatform.atLeastVersion(version.major(), version.minor(), version.patch() + 1))
    assertFalse(ConscryptPlatform.atLeastVersion(version.major(), version.minor() + 1))
    assertFalse(ConscryptPlatform.atLeastVersion(version.major() + 1))
  }

  @Test
  fun namedGroupsPostQuantum() {
    val groupName = negotiatedGroupName(NamedGroup.X25519MLKEM768)
    assertThat(groupName).isEqualTo("X25519MLKEM768")
  }

  /** Conscrypt prefers PQC by default, so negotiating x25519 proves the client groups applied. */
  @Test
  fun namedGroupsClassical() {
    val groupName = negotiatedGroupName(NamedGroup.X25519)
    assertThat(groupName).isEqualTo("X25519")
  }

  @Test
  fun namedGroupsMixedCase() {
    val groupName = negotiatedGroupName(NamedGroup.forJavaName("X25519mlkem768"))
    assertThat(groupName).isEqualTo("X25519MLKEM768")
  }

  /** Conscrypt accepts the JDK name `secp384r1`, but reports the negotiated group as `P-384`. */
  @Test
  fun namedGroupsJdkNameForNistCurve() {
    val groupName = negotiatedGroupName(NamedGroup.SECP384R1)
    assertThat(groupName).isEqualTo("P-384")
  }

  /** Conscrypt 2.10 rejects an empty list before sending the ClientHello. */
  @Test
  fun namedGroupsEmptyFailsHandshake() {
    val failure = assertFailsWith<SSLHandshakeException> { negotiatedGroupName() }
    assertThat(failure.message).isEqualTo("No valid known group found in: []")
  }

  @Test
  fun namedGroupsMismatchFailsHandshake() {
    server.namedGroups = listOf(NamedGroup.X25519MLKEM768)

    assertFailsWith<SSLHandshakeException> {
      negotiatedGroupName(NamedGroup.X25519)
    }
  }

  /**
   * Returns Conscrypt's raw group name. It may differ from [NamedGroup.javaName], for example
   * `P-384` instead of `secp384r1`.
   */
  private fun negotiatedGroupName(vararg namedGroups: NamedGroup): String? {
    server.useHttps(handshakeCertificates.sslSocketFactory())
    server.enqueue(MockResponse(body = "abc"))

    var groupName: String? = null
    val client =
      client
        .newBuilder()
        .sslSocketFactory(handshakeCertificates.sslSocketFactory(), handshakeCertificates.trustManager)
        .connectionSpecs(
          listOf(
            ConnectionSpec
              .Builder(ConnectionSpec.MODERN_TLS)
              .namedGroups(*namedGroups)
              .build(),
          ),
        ).addNetworkInterceptor { chain ->
          groupName = Conscrypt.getGroupName(chain.connection()!!.socket() as SSLSocket)
          chain.proceed(chain.request())
        }.build()

    client.newCall(Request(server.url("/"))).execute().use {
      assertThat(it.body.string()).isEqualTo("abc")
    }
    return groupName
  }
}
