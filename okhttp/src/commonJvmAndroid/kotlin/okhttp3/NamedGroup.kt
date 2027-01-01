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
package okhttp3

/**
 * Named groups (formerly "supported groups" / "elliptic curves") offered in the TLS 1.3
 * `supported_groups` extension. These select the key exchange algorithm used to establish the shared
 * secret, including the post-quantum hybrid schemes standardized in
 * [RFC 9794](https://www.rfc-editor.org/rfc/rfc9794.html).
 *
 * Named groups are configured separately from [cipher suites][CipherSuite]: in TLS 1.3 the key
 * exchange algorithm is negotiated via the `supported_groups` extension, not via the cipher suite.
 * To require or prefer post-quantum key exchange, set the desired groups on a [ConnectionSpec] with
 * [ConnectionSpec.Builder.namedGroups].
 *
 * Not all named groups are supported on all platforms, and availability depends on the
 * underlying TLS provider:
 *
 *  * On the JDK, [javax.net.ssl.SSLParameters.setNamedGroups] is available on Java 20+. The
 *    hybrid groups below ([X25519MLKEM768], [SECP256R1MLKEM768], [SECP384R1MLKEM1024]) are
 *    implemented natively starting with JDK 27 (JEP 527), or earlier via Conscrypt / Bouncy Castle.
 *  * On the JVM, OkHttp applies named groups to Conscrypt 2.6+ sockets. On Android, this
 *    requires the app to bundle `org.conscrypt:conscrypt-android` 2.6+ and use its sockets.
 *  * On Android, the platform TLS stack supports [javax.net.ssl.SSLParameters.setNamedGroups] on
 *    Android 17+ (API 37). Older releases ignore named groups unless the app bundles Conscrypt.
 *
 * The constants' [javaName] values match the standard algorithm names accepted by the JDK system
 * property `jdk.tls.namedGroups` and by [javax.net.ssl.SSLParameters.setNamedGroups]. As with
 * [CipherSuite], [forJavaName] accepts arbitrary names so callers may request groups that are not
 * yet enumerated here.
 */
class NamedGroup private constructor(
  /** Returns the name of this named group as used by Java APIs and `jdk.tls.namedGroups`. */
  @get:JvmName("javaName") val javaName: String,
) {
  init {
    require(javaName.isNotBlank()) { "named group must not be blank" }
  }

  private val lowercaseName = javaName.lowercase()

  override fun equals(other: Any?): Boolean = other is NamedGroup && other.lowercaseName == lowercaseName

  override fun hashCode(): Int = lowercaseName.hashCode()

  override fun toString(): String = javaName

  companion object {
    private val knownGroups = mutableMapOf<String, NamedGroup>()

    private fun createWellKnown(javaName: String): NamedGroup {
      val group = NamedGroup(javaName)
      knownGroups[group.lowercaseName] = group
      return group
    }

    // Post-quantum hybrid key exchange (ML-KEM + classical ECDHE), RFC 9794.
    @JvmField val X25519MLKEM768 = createWellKnown("X25519MLKEM768")

    @JvmField val SECP256R1MLKEM768 = createWellKnown("SecP256r1MLKEM768")

    @JvmField val SECP384R1MLKEM1024 = createWellKnown("SecP384r1MLKEM1024")

    // Classical elliptic-curve groups.
    @JvmField val X25519 = createWellKnown("x25519")

    @JvmField val X448 = createWellKnown("x448")

    @JvmField val SECP256R1 = createWellKnown("secp256r1")

    @JvmField val SECP384R1 = createWellKnown("secp384r1")

    @JvmField val SECP521R1 = createWellKnown("secp521r1")

    // Finite-field Diffie-Hellman groups, RFC 7919.
    @JvmField val FFDHE2048 = createWellKnown("ffdhe2048")

    @JvmField val FFDHE3072 = createWellKnown("ffdhe3072")

    @JvmField val FFDHE4096 = createWellKnown("ffdhe4096")

    @JvmField val FFDHE6144 = createWellKnown("ffdhe6144")

    @JvmField val FFDHE8192 = createWellKnown("ffdhe8192")

    /**
     * Returns the named group for [javaName]. Names that aren't enumerated here are supported too.
     * Names are compared case-insensitively. Known groups use their standard spelling, and
     * unknown groups retain the supplied spelling.
     *
     * @throws IllegalArgumentException if [javaName] is blank.
     */
    @JvmStatic
    fun forJavaName(javaName: String): NamedGroup = knownGroups[javaName.lowercase()] ?: NamedGroup(javaName)
  }
}
