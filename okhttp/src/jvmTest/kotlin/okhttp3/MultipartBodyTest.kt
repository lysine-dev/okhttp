/*
 * Copyright (C) 2014 Square, Inc.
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
import assertk.assertions.hasMessage
import assertk.assertions.isEqualTo
import java.io.IOException
import java.nio.charset.StandardCharsets
import kotlin.test.assertFailsWith
import okhttp3.Headers.Companion.headersOf
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.internal.http.GzipRequestBody
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer
import okio.utf8Size
import org.junit.jupiter.api.Test

class MultipartBodyTest {
  @Test
  fun onePartRequired() {
    assertFailsWith<IllegalStateException> {
      MultipartBody.Builder().build()
    }.also { expected ->
      assertThat(expected.message)
        .isEqualTo("Multipart body must have at least one part.")
    }
  }

  @Test
  fun singlePart() {
    val expected =
      """
      |--123
      |
      |Hello, World!
      |--123--
      |
      """.trimMargin().replace("\n", "\r\n")
    val body =
      MultipartBody
        .Builder("123")
        .addPart("Hello, World!".toRequestBody(null))
        .build()
    assertThat(body.boundary).isEqualTo("123")
    assertThat(body.type).isEqualTo(MultipartBody.MIXED)
    assertThat(body.contentType().toString())
      .isEqualTo("multipart/mixed; boundary=123")
    assertThat(body.parts.size).isEqualTo(1)
    assertThat(body.contentLength()).isEqualTo(33L)
    val buffer = Buffer()
    body.writeTo(buffer)
    assertThat(body.contentLength()).isEqualTo(buffer.size)
    assertThat(buffer.readUtf8()).isEqualTo(expected)
  }

  @Test
  fun threeParts() {
    val expected =
      """
      |--123
      |
      |Quick
      |--123
      |
      |Brown
      |--123
      |
      |Fox
      |--123--
      |
      """.trimMargin().replace("\n", "\r\n")
    val body =
      MultipartBody
        .Builder("123")
        .addPart("Quick".toRequestBody(null))
        .addPart("Brown".toRequestBody(null))
        .addPart("Fox".toRequestBody(null))
        .build()
    assertThat(body.boundary).isEqualTo("123")
    assertThat(body.type).isEqualTo(MultipartBody.MIXED)
    assertThat(body.contentType().toString())
      .isEqualTo("multipart/mixed; boundary=123")
    assertThat(body.parts.size).isEqualTo(3)
    assertThat(body.contentLength()).isEqualTo(55L)
    val buffer = Buffer()
    body.writeTo(buffer)
    assertThat(body.contentLength()).isEqualTo(buffer.size)
    assertThat(buffer.readUtf8()).isEqualTo(expected)
  }

  @Test
  fun boundaryWithNonTokenCharactersAreRejected() {
    assertThat(assertFailsWith<IllegalArgumentException> { MultipartBody.Builder("abc:def") })
      .hasMessage("invalid boundary: abc:def")
    assertThat(assertFailsWith<IllegalArgumentException> { MultipartBody.Builder("abc\\def") })
      .hasMessage("invalid boundary: abc\\def")
    assertThat(assertFailsWith<IllegalArgumentException> { MultipartBody.Builder("abc?def") })
      .hasMessage("invalid boundary: abc?def")
  }

  @Test
  fun boundaryContainingQuoteIsRejected() {
    val expected =
      assertFailsWith<IllegalArgumentException> {
        MultipartBody.Builder(boundary = "a\"; charset=\"evil")
      }
    assertThat(expected.message)
      .isEqualTo("invalid boundary: a\"; charset=\"evil")
  }

  @Test
  fun boundaryWithPermittedCharactersIsAccepted() {
    val body =
      MultipartBody
        .Builder("AZaz09-!#$%&'*+.^_`{|}~")
        .addPart("Hello, World!".toRequestBody(null))
        .build()
    assertThat(body.contentType().toString())
      .isEqualTo("multipart/mixed; boundary=AZaz09-!#$%&'*+.^_`{|}~")
    val encodedBody =
      Buffer()
        .apply { body.writeTo(this) }
        .readUtf8()
    assertThat(encodedBody).isEqualTo(
      """
      |--AZaz09-!#$%&'*+.^_`{|}~
      |
      |Hello, World!
      |--AZaz09-!#$%&'*+.^_`{|}~--
      |
      """.trimMargin().replace("\n", "\r\n"),
    )
  }

  @Test
  fun fieldAndTwoFiles() {
    val expected =
      """
      |--AaB03x
      |Content-Disposition: form-data; name="submit-name"
      |
      |Larry
      |--AaB03x
      |Content-Disposition: form-data; name="files"
      |Content-Type: multipart/mixed; boundary=BbC04y
      |
      |--BbC04y
      |Content-Disposition: file; filename="file1.txt"
      |Content-Type: text/plain; charset=utf-8
      |
      |... contents of file1.txt ...
      |--BbC04y
      |Content-Disposition: file; filename="file2.gif"
      |Content-Transfer-Encoding: binary
      |Content-Type: image/gif
      |
      |... contents of file2.gif ...
      |--BbC04y--
      |
      |--AaB03x--
      |
      """.trimMargin().replace("\n", "\r\n")
    val body =
      MultipartBody
        .Builder("AaB03x")
        .setType(MultipartBody.FORM)
        .addFormDataPart("submit-name", "Larry")
        .addFormDataPart(
          "files",
          null,
          MultipartBody
            .Builder("BbC04y")
            .addPart(
              headersOf("Content-Disposition", "file; filename=\"file1.txt\""),
              "... contents of file1.txt ...".toRequestBody("text/plain".toMediaType()),
            ).addPart(
              headersOf(
                "Content-Disposition",
                "file; filename=\"file2.gif\"",
                "Content-Transfer-Encoding",
                "binary",
              ),
              "... contents of file2.gif ..."
                .toByteArray(StandardCharsets.UTF_8)
                .toRequestBody("image/gif".toMediaType()),
            ).build(),
        ).build()
    assertThat(body.boundary).isEqualTo("AaB03x")
    assertThat(body.type).isEqualTo(MultipartBody.FORM)
    assertThat(body.contentType().toString()).isEqualTo(
      "multipart/form-data; boundary=AaB03x",
    )
    assertThat(body.parts.size).isEqualTo(2)
    assertThat(body.contentLength()).isEqualTo(488L)
    val buffer = Buffer()
    body.writeTo(buffer)
    assertThat(body.contentLength()).isEqualTo(buffer.size)
    assertThat(buffer.readUtf8()).isEqualTo(expected)
  }

  @Test
  fun stringEscapingIsWeird() {
    val expected =
      """
      |--AaB03x
      |Content-Disposition: form-data; name="field with spaces"; filename="filename with spaces.txt"
      |Content-Type: text/plain; charset=utf-8
      |
      |okay
      |--AaB03x
      |Content-Disposition: form-data; name="field with %22"
      |
      |"
      |--AaB03x
      |Content-Disposition: form-data; name="field with %22"
      |
      |%22
      |--AaB03x
      |Content-Disposition: form-data; name="field with ~"
      |
      |Alpha
      |--AaB03x--
      |
      """.trimMargin().replace("\n", "\r\n")
    val body =
      MultipartBody
        .Builder("AaB03x")
        .setType(MultipartBody.FORM)
        .addFormDataPart(
          "field with spaces",
          "filename with spaces.txt",
          "okay".toRequestBody("text/plain; charset=utf-8".toMediaType()),
        ).addFormDataPart("field with \"", "\"")
        .addFormDataPart("field with %22", "%22")
        .addFormDataPart("field with \u007e", "Alpha")
        .build()
    val buffer = Buffer()
    body.writeTo(buffer)
    assertThat(buffer.readUtf8()).isEqualTo(expected)
  }

  @Test
  fun streamingPartHasNoLength() {
    class StreamingBody(
      private val body: String,
    ) : RequestBody() {
      override fun contentType(): MediaType? = null

      @Throws(IOException::class)
      override fun writeTo(sink: BufferedSink) {
        sink.writeUtf8(body)
      }
    }

    val expected =
      """
      |--123
      |
      |Quick
      |--123
      |
      |Brown
      |--123
      |
      |Fox
      |--123--
      |
      """.trimMargin().replace("\n", "\r\n")
    val body =
      MultipartBody
        .Builder("123")
        .addPart("Quick".toRequestBody(null))
        .addPart(StreamingBody("Brown"))
        .addPart("Fox".toRequestBody(null))
        .build()
    assertThat(body.boundary).isEqualTo("123")
    assertThat(body.type).isEqualTo(MultipartBody.MIXED)
    assertThat(body.contentType().toString())
      .isEqualTo("multipart/mixed; boundary=123")
    assertThat(body.parts.size).isEqualTo(3)
    assertThat(body.contentLength()).isEqualTo(-1)
    val buffer = Buffer()
    body.writeTo(buffer)
    assertThat(buffer.readUtf8()).isEqualTo(expected)
  }

  @Test
  fun partThatClosesTheSink() {
    class ClosingBody(
      private val body: String,
    ) : RequestBody() {
      override fun contentType(): MediaType? = null

      @Throws(IOException::class)
      override fun writeTo(sink: BufferedSink) {
        sink.writeUtf8(body)
        sink.close()
      }
    }

    val expected =
      """
      |--123
      |
      |hello
      |--123
      |
      |world
      |--123--
      |
      """.trimMargin().replace("\n", "\r\n")
    val body =
      MultipartBody
        .Builder("123")
        .addPart(ClosingBody("hello"))
        .addPart("world".toRequestBody(null))
        .build()
    val buffer = Buffer()
    // Don't write to Buffer directly: Buffer.close() is a no-op. Wrap it so close()
    // actually closes the sink, like a real HTTP write.
    val sink = object : ForwardingSink(buffer) {}.buffer()
    body.writeTo(sink)
    sink.close()
    assertThat(buffer.readUtf8()).isEqualTo(expected)
  }

  @Test
  fun gzippedParts() {
    val body =
      MultipartBody
        .Builder("123")
        .addPart(GzipRequestBody("part1".toRequestBody(null)))
        .addPart(GzipRequestBody("part2".toRequestBody(null)))
        .build()

    val expected = Buffer()
    expected.writeUtf8("--123\r\n\r\n")
    GzipRequestBody("part1".toRequestBody(null)).writeTo(expected)
    expected.writeUtf8("\r\n--123\r\n\r\n")
    GzipRequestBody("part2".toRequestBody(null)).writeTo(expected)
    expected.writeUtf8("\r\n--123--\r\n")

    val buffer = Buffer()
    // Don't write to Buffer directly: Buffer.close() is a no-op. Wrap it so close()
    // actually closes the sink, like a real HTTP write.
    val sink = object : ForwardingSink(buffer) {}.buffer()
    body.writeTo(sink)
    sink.close()
    assertThat(buffer.readUtf8()).isEqualTo(expected.readUtf8())
  }

  @Test
  fun contentTypeHeaderIsForbidden() {
    val multipart = MultipartBody.Builder()
    assertFailsWith<IllegalArgumentException> {
      multipart.addPart(
        headersOf("Content-Type", "text/plain"),
        "Hello, World!".toRequestBody(null),
      )
    }
  }

  /**
   * Verifies that the builder preserves an explicit part-level Content-Length
   * header and includes its bytes in the total multipart content length.
   */
  @Test
  fun contentLengthHeaderIsPreserved() {
    val body =
      MultipartBody
        .Builder("123")
        .addPart(
          headersOf("Content-Length", "13"),
          "Hello, World!".toRequestBody(null),
        ).build()

    val expected =
      """
    |--123
    |Content-Length: 13
    |
    |Hello, World!
    |--123--
    |
      """.trimMargin().replace("\n", "\r\n")

    val buffer = Buffer()
    body.writeTo(buffer)

    assertThat(body.contentLength()).isEqualTo(buffer.size)
    assertThat(buffer.readUtf8()).isEqualTo(expected)
  }

  @Test
  @Throws(IOException::class)
  fun partAccessors() {
    val body =
      MultipartBody
        .Builder()
        .addPart(headersOf("Foo", "Bar"), "Baz".toRequestBody(null))
        .build()
    assertThat(body.parts.size).isEqualTo(1)
    val part1Buffer = Buffer()
    val part1 = body.part(0)
    part1.body.writeTo(part1Buffer)
    assertThat(part1.headers).isEqualTo(headersOf("Foo", "Bar"))
    assertThat(part1Buffer.readUtf8()).isEqualTo("Baz")
  }

  @Test
  fun nonAsciiFilename() {
    val expected =
      """
      |--AaB03x
      |Content-Disposition: form-data; name="attachment"; filename="resumé.pdf"
      |Content-Type: application/pdf; charset=utf-8
      |
      |Jesse’s Resumé
      |--AaB03x--
      |
      """.trimMargin().replace("\n", "\r\n")
    val body =
      MultipartBody
        .Builder("AaB03x")
        .setType(MultipartBody.FORM)
        .addFormDataPart(
          "attachment",
          "resumé.pdf",
          "Jesse’s Resumé".toRequestBody("application/pdf".toMediaTypeOrNull()),
        ).build()
    val buffer = Buffer()
    body.writeTo(buffer)
    assertThat(buffer.readUtf8()).isEqualTo(expected)
  }

  @Test
  fun writeTwice() {
    val expected =
      """
      |--123
      |
      |Hello, World!
      |--123--
      |
      """.trimMargin().replace("\n", "\r\n")
    val body =
      MultipartBody
        .Builder("123")
        .addPart("Hello, World!".toRequestBody(null))
        .build()

    assertThat(body.isOneShot()).isEqualTo(false)

    val buffer = Buffer()
    body.writeTo(buffer)
    assertThat(body.contentLength()).isEqualTo(buffer.size)
    assertThat(buffer.readUtf8()).isEqualTo(expected)

    val buffer2 = Buffer()
    body.writeTo(buffer2)
    assertThat(body.contentLength()).isEqualTo(buffer2.size)
    assertThat(buffer2.readUtf8()).isEqualTo(expected)
  }

  @Test
  fun writeTwiceWithOneShot() {
    val expected =
      """
      |--123
      |
      |Hello, World!
      |--123--
      |
      """.trimMargin().replace("\n", "\r\n")
    val body =
      MultipartBody
        .Builder("123")
        .addPart("Hello, World!".toOneShotRequestBody())
        .build()

    assertThat(body.isOneShot()).isEqualTo(true)

    val buffer = Buffer()
    body.writeTo(buffer)
    assertThat(body.contentLength()).isEqualTo(buffer.size)
    assertThat(buffer.readUtf8()).isEqualTo(expected)
  }

  fun String.toOneShotRequestBody(): RequestBody =
    object : RequestBody() {
      override fun contentType() = null

      override fun isOneShot(): Boolean = true

      override fun contentLength() = this@toOneShotRequestBody.utf8Size()

      override fun writeTo(sink: BufferedSink) {
        sink.writeUtf8(this@toOneShotRequestBody)
      }
    }

  /**
   * Verifies that an explicit part-level Content-Length header is preserved
   * and that the multipart content length matches the bytes written.
   */
  @Test
  fun explicitContentLengthHeader() {
    val part =
      MultipartBody.Part.create(
        headersOf("Content-Length", "13"),
        "Hello, World!".toRequestBody(null),
      )

    val body =
      MultipartBody
        .Builder("123")
        .setType(MultipartBody.MIXED)
        .addPart(part)
        .build()

    val expected =
      """
    |--123
    |Content-Length: 13
    |
    |Hello, World!
    |--123--
    |
      """.trimMargin().replace("\n", "\r\n")

    val buffer = Buffer()
    body.writeTo(buffer)

    assertThat(body.contentLength()).isEqualTo(buffer.size)
    assertThat(buffer.readUtf8()).isEqualTo(expected)
  }

  /**
   * Verifies that an explicit part-level Content-Length header is preserved
   * without determining the multipart length when the body length is unknown.
   */
  @Test
  fun explicitContentLengthDoesNotDetermineUnknownBodyLength() {
    val streamingBody =
      object : RequestBody() {
        override fun contentType(): MediaType? = null

        override fun contentLength(): Long = -1L

        override fun writeTo(sink: BufferedSink) {
          sink.writeUtf8("Hello, World!")
        }
      }

    val body =
      MultipartBody
        .Builder("123")
        .addPart(
          headersOf("Content-Length", "13"),
          streamingBody,
        ).build()

    assertThat(body.contentLength()).isEqualTo(-1L)

    val buffer = Buffer()
    body.writeTo(buffer)

    val expected =
      """
    |--123
    |Content-Length: 13
    |
    |Hello, World!
    |--123--
    |
      """.trimMargin().replace("\n", "\r\n")

    assertThat(buffer.readUtf8()).isEqualTo(expected)
    assertThat(body.contentLength()).isEqualTo(-1L)
  }
}
