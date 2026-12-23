package com.iqra.quran.data

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A large file over a poor connection. */
class DataFetcherTest {
    private val file = ByteArray(300_000) { (it * 31 / 7).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(file).joinToString("") { "%02x".format(it) }

    /** Serves [file], [each] bytes a time, and remembers what it was asked for. */
    private class Server(private val file: ByteArray, private val each: Int, private val ranges: Boolean = true) : AutoCloseable {
        val asked = ArrayList<Int>()
        private val socket = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val url = "http://${socket.inetAddress.hostAddress}:${socket.localPort}/model"

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val c = runCatching { socket.accept() }.getOrNull() ?: break
                    c.use {
                        val lines = generateSequence(it.getInputStream().bufferedReader()::readLine).takeWhile(String::isNotEmpty).toList()
                        val range = lines.firstOrNull { l -> l.startsWith("Range", true) }?.substringAfter("bytes=")?.substringBefore("-")?.toInt() ?: 0
                        synchronized(asked) { asked.add(range) }
                        val from = if (ranges) range else 0
                        val out = it.getOutputStream()
                        if (from >= file.size) {
                            out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        } else {
                            val status = if (from > 0) "206 Partial Content" else "200 OK"
                            out.write("HTTP/1.1 $status\r\nContent-Length: ${file.size - from}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(file, from, minOf(each, file.size - from))
                        }
                        out.flush()
                    }
                }
            }
        }

        override fun close() = socket.close()
    }

    private fun place() = File(kotlin.io.path.createTempDirectory("fetch").toFile(), "model.onnx")

    @Test
    fun `a transfer that breaks off goes on where it stopped`() {
        val dest = place()
        Server(file, each = 120_000).use { s ->
            var seen = 0L
            repeat(2) { assertTrue(runCatching { DataFetcher.download("m", s.url, dest, sha) { seen = it } }.isFailure) }
            assertFalse("half a file never counts", dest.exists())
            DataFetcher.download("m", s.url, dest, sha) { seen = it }
            assertArrayEquals(file, dest.readBytes())
            assertEquals(file.size.toLong(), seen)
            assertEquals(listOf(0, 120_000, 240_000), s.asked)
        }
        assertEquals("nothing is left beside it", listOf("model.onnx"), dest.parentFile.list()!!.toList())
    }

    @Test
    fun `a server that cannot go on sends it all again`() {
        val dest = place()
        File(dest.parentFile, "model.onnx.part").writeBytes(file.copyOf(1000))
        Server(file, each = file.size, ranges = false).use { DataFetcher.download("m", it.url, dest, sha) {} }
        assertArrayEquals(file, dest.readBytes())
    }

    @Test
    fun `what was already whole is not fetched twice`() {
        val dest = place()
        File(dest.parentFile, "model.onnx.part").writeBytes(file)
        Server(file, each = 1).use { DataFetcher.download("m", it.url, dest, sha) {} }
        assertArrayEquals(file, dest.readBytes())
    }

    @Test
    fun `a file that is not the one asked for is thrown away`() {
        val dest = place()
        Server(file.copyOf(299_999) + 1, each = file.size).use { s ->
            assertTrue(runCatching { DataFetcher.download("m", s.url, dest, sha) {} }.isFailure)
        }
        assertEquals("nor is it built upon next time", 0, dest.parentFile.list()!!.size)
    }

    @Test
    fun `without a hash a broken transfer starts again`() {
        val dest = place()
        Server(file, each = 100_000).use { s ->
            repeat(2) { assertTrue(runCatching { DataFetcher.download("m", s.url, dest) {} }.isFailure) }
            assertEquals(listOf(0, 0), s.asked)
        }
        assertFalse(dest.exists())
    }
}
