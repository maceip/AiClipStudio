package com.clipstudio.core.ml

import com.clipstudio.core.ml.llm.ResumableFileDownloader
import com.clipstudio.core.ml.llm.ResumableFileDownloader.Outcome
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Exercises the real OkHttp Range/resume/verify path against a local HTTP server. */
class ResumableFileDownloaderTest {
  private lateinit var server: MockWebServer
  private lateinit var dir: File
  private val client = OkHttpClient.Builder().readTimeout(500, TimeUnit.MILLISECONDS).build()
  private val payload = ByteArray(1_500_000) { (it * 31 + 7).toByte() }
  private val payloadSha = sha(payload)

  @Before fun setUp() {
    server = MockWebServer().apply { start() }
    dir = Files.createTempDirectory("dl-test").toFile()
  }

  @After fun tearDown() {
    server.close()
    dir.deleteRecursively()
  }

  private fun sha(bytes: ByteArray) =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

  private fun body(bytes: ByteArray, code: Int = 200) =
    MockResponse.Builder().code(code).body(Buffer().write(bytes))

  private fun run(
    target: File,
    sha: String? = payloadSha,
    size: Long = payload.size.toLong(),
    stopped: () -> Boolean = { false },
    stages: MutableList<String> = mutableListOf(),
  ): Outcome = runBlocking {
    ResumableFileDownloader(client).download(
      url = server.url("/model.bin").toString(),
      targetFile = target,
      expectedSize = size,
      expectedSha256 = sha,
      isStopped = stopped,
    ) { _, _, _, stage -> stages += stage }
  }

  @Test fun freshDownloadVerifiesAndPromotes() {
    server.enqueue(body(payload).build())
    val target = File(dir, "model.bin")
    val stages = mutableListOf<String>()
    val outcome = run(target, stages = stages)

    assertEquals(Outcome.Success(target, payloadSha), outcome)
    assertArrayEquals(payload, target.readBytes())
    assertFalse(File(dir, "model.bin.part").exists())
    assertNull(server.takeRequest().headers["Range"])
    assertTrue(stages.contains("Downloading"))
    assertEquals(ResumableFileDownloader.STAGE_VERIFYING, stages.last())
  }

  @Test fun resumesFromPartFileWithRangeRequest() {
    val split = 400_000
    File(dir, "model.bin.part").writeBytes(payload.copyOfRange(0, split))
    server.enqueue(body(payload.copyOfRange(split, payload.size), code = 206).build())
    val target = File(dir, "model.bin")

    assertEquals(Outcome.Success(target, payloadSha), run(target))
    assertEquals("bytes=$split-", server.takeRequest().headers["Range"])
    assertArrayEquals(payload, target.readBytes())
  }

  @Test fun serverIgnoringRangeRestartsFromZeroInsteadOfAppending() {
    File(dir, "model.bin.part").writeBytes(payload.copyOfRange(0, 100_000))
    server.enqueue(body(payload, code = 200).build())
    val target = File(dir, "model.bin")

    assertEquals(Outcome.Success(target, payloadSha), run(target))
    assertArrayEquals(payload, target.readBytes())
  }

  @Test fun droppedConnectionIsRetryableAndKeepsPartThenResumes() {
    val sent = 300_000
    // Server promises the full length but only delivers part of it, then stalls.
    server.enqueue(
      body(payload.copyOfRange(0, sent)).setHeader("Content-Length", payload.size.toString()).build(),
    )
    val target = File(dir, "model.bin")
    val first = run(target)

    assertTrue("expected retryable failure, got $first", first is Outcome.Failed && first.retryable)
    val part = File(dir, "model.bin.part")
    assertFalse(target.exists())
    assertTrue(part.length() in 1..sent.toLong())

    val have = part.length().toInt()
    server.takeRequest()
    server.enqueue(body(payload.copyOfRange(have, payload.size), code = 206).build())
    assertEquals(Outcome.Success(target, payloadSha), run(target))
    assertEquals("bytes=$have-", server.takeRequest().headers["Range"])
    assertArrayEquals(payload, target.readBytes())
  }

  @Test fun shaMismatchOnCleanDownloadFailsPermanentlyAndDeletesPart() {
    server.enqueue(body(payload).build())
    val target = File(dir, "model.bin")
    val outcome = run(target, sha = "00".repeat(32))

    assertTrue(outcome is Outcome.Failed && !outcome.retryable)
    assertFalse(target.exists())
    assertFalse(File(dir, "model.bin.part").exists())
  }

  @Test fun corruptResumedPartIsDiscardedAndRetryable() {
    File(dir, "model.bin.part").writeBytes(ByteArray(400_000) { 1 })
    server.enqueue(body(payload.copyOfRange(400_000, payload.size), code = 206).build())
    val outcome = run(File(dir, "model.bin"))

    assertTrue(outcome is Outcome.Failed && outcome.retryable)
    assertFalse(File(dir, "model.bin.part").exists())
  }

  @Test fun http404IsPermanentAnd503IsRetryable() {
    server.enqueue(MockResponse.Builder().code(404).build())
    val notFound = run(File(dir, "model.bin"))
    assertTrue(notFound is Outcome.Failed && !notFound.retryable && notFound.message.contains("404"))

    server.enqueue(MockResponse.Builder().code(503).build())
    val unavailable = run(File(dir, "model.bin"))
    assertTrue(unavailable is Outcome.Failed && unavailable.retryable)
  }

  @Test fun http416DiscardsStalePartAndIsRetryable() {
    File(dir, "model.bin.part").writeBytes(ByteArray(10) { 1 })
    server.enqueue(MockResponse.Builder().code(416).build())
    val outcome = run(File(dir, "model.bin"))

    assertTrue(outcome is Outcome.Failed && outcome.retryable)
    assertFalse(File(dir, "model.bin.part").exists())
  }

  @Test fun stopRequestKeepsPartForLaterResume() {
    server.enqueue(body(payload).build())
    var polls = 0
    val outcome = run(File(dir, "model.bin"), stopped = { ++polls > 3 })

    assertTrue("got $outcome", outcome is Outcome.Stopped)
    val part = File(dir, "model.bin.part")
    assertTrue(part.length() > 0L && part.length() < payload.size)
    assertFalse(File(dir, "model.bin").exists())
  }

  @Test fun completePartIsPromotedWithoutNetwork() {
    File(dir, "model.bin.part").writeBytes(payload)
    val target = File(dir, "model.bin")

    assertEquals(Outcome.Success(target, payloadSha), run(target))
    assertEquals(0, server.requestCount)
  }

  @Test fun alreadyInstalledFileIsVerifiedWithoutNetwork() {
    val target = File(dir, "model.bin").apply { writeBytes(payload) }

    assertEquals(Outcome.Success(target, payloadSha), run(target))
    assertEquals(0, server.requestCount)
  }

  @Test fun sizeMismatchWithoutShaFails() {
    server.enqueue(body(payload.copyOfRange(0, 1000)).build())
    val outcome = run(File(dir, "model.bin"), sha = null)

    assertTrue(outcome is Outcome.Failed)
    assertFalse(File(dir, "model.bin").exists())
  }
}
