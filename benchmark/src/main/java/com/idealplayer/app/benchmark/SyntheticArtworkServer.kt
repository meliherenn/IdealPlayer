package com.idealplayer.app.benchmark

import android.content.Context
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Loopback-only distinct image keys with fixed synthetic JPEG/PNG bodies. */
internal class SyntheticArtworkServer(context: Context) : Closeable {
    private val images = listOf("portrait.jpg", "portrait.png", "landscape.jpg", "small.jpg")
        .map { name -> context.assets.open("artwork-fixture/$name").use { it.readBytes() } }
    private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val running = AtomicBoolean(true)
    private val executor = Executors.newCachedThreadPool { task ->
        Thread(task, "idealplayer-synthetic-artwork").apply { isDaemon = true }
    }
    val port: Int = socket.localPort
    val requests = AtomicInteger()

    init {
        executor.execute {
            while (running.get()) {
                try {
                    val connection = socket.accept()
                    executor.execute {
                        connection.use {
                            it.soTimeout = 10_000
                            val reader = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                            val line = reader.readLine() ?: return@use
                            val path = line.split(' ').getOrNull(1).orEmpty()
                            while (!reader.readLine().isNullOrEmpty()) { /* discard headers */ }
                            val id = Regex("/artwork/(?:movie|series)/([0-9]+)").matchEntire(path)
                                ?.groupValues?.get(1)?.toIntOrNull() ?: return@use
                            val index = (id - 1).mod(images.size)
                            val body = images[index]
                            val mime = if (index == 1) "image/png" else "image/jpeg"
                            requests.incrementAndGet()
                            val output = it.getOutputStream()
                            output.write(("HTTP/1.1 200 OK\r\nContent-Type: $mime\r\n" +
                                "Content-Length: ${body.size}\r\nCache-Control: public, max-age=86400\r\n" +
                                "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                            output.write(body)
                            output.flush()
                        }
                    }
                } catch (error: SocketException) {
                    if (running.get()) throw error
                }
            }
        }
    }

    override fun close() {
        running.set(false)
        socket.close()
        executor.shutdownNow()
    }
}
