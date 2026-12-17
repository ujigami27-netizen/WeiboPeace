package com.mibo.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPublishTest {

    @Test
    fun parseVideoDiscoveryReadsBranchAndFallsBackBypass() {
        val withBypass = ContainerApi.parseVideoDiscovery(
            JSONObject(
                """
                {
                  "video": {
                    "bypass": "unistore.video",
                    "init_url": "https://upload.api.weibo.com/2/mss/init.json",
                    "upload_url": "https://upload.api.weibo.com/2/mss/upload.json"
                  }
                }
                """.trimIndent(),
            ),
        )
        assertEquals("https://upload.api.weibo.com/2/mss/init.json", withBypass?.initUrl)
        assertEquals("https://upload.api.weibo.com/2/mss/upload.json", withBypass?.uploadUrl)
        assertEquals("unistore.video", withBypass?.bypass)

        val noBypass = ContainerApi.parseVideoDiscovery(
            JSONObject("""{"video": {"init_url": "https://u.example/init"}}"""),
        )
        assertEquals("multimedia.video", noBypass?.bypass)

        assertNull(ContainerApi.parseVideoDiscovery(JSONObject("""{"pic": {}}""")))
        assertNull(ContainerApi.parseVideoDiscovery(JSONObject("""{"video": {"upload_url": "x"}}""")))
    }

    @Test
    fun parseDiscoveryWatermarkReadsRootField() {
        // 形状照真机探针（2026-11-30）的 multidiscovery 根字段，nick/uid 为测试值。
        val root = JSONObject(
            """
            {
              "video": {"init_url": "https://u.example/init"},
              "watermark": "{\"logo\":1,\"version\":1,\"markpos\":1,\"nick\":\"@测试\",\"url\":\"weibo.com/u/1234567890\"}"
            }
            """.trimIndent(),
        )
        assertEquals(
            "{\"logo\":1,\"version\":1,\"markpos\":1,\"nick\":\"@测试\",\"url\":\"weibo.com/u/1234567890\"}",
            ContainerApi.parseDiscoveryWatermark(root),
        )
        // 缺失时回退空串（调用方据此决定不带参数/回退默认值）。
        assertEquals("", ContainerApi.parseDiscoveryWatermark(JSONObject("""{"pic": {}}""")))
        assertEquals("", ContainerApi.parseDiscoveryWatermark(JSONObject("""{"watermark": null}""")))
    }

    @Test
    fun chunkMathCoversExactRemainderAndEmpty() {
        val chunk = 4 * 1024 * 1024
        assertEquals(0L, ContainerApi.chunkCount(0, chunk))
        assertEquals(1L, ContainerApi.chunkCount(1, chunk))
        assertEquals(1L, ContainerApi.chunkCount(chunk.toLong(), chunk))
        assertEquals(2L, ContainerApi.chunkCount(chunk.toLong() + 1, chunk))
        assertEquals(3L, ContainerApi.chunkCount(10, 4))

        assertEquals(0L to 4, ContainerApi.chunkRange(10, 4, 0))
        assertEquals(4L to 4, ContainerApi.chunkRange(10, 4, 1))
        assertEquals(8L to 2, ContainerApi.chunkRange(10, 4, 2))
        assertNull(ContainerApi.chunkRange(10, 4, 3))
        assertNull(ContainerApi.chunkRange(10, 4, -1))
        assertNull(ContainerApi.chunkRange(0, 4, 0))

        // 分片首尾相接、无重叠无空洞。
        var covered = 0L
        var index = 0L
        while (true) {
            val range = ContainerApi.chunkRange(10, 4, index) ?: break
            assertEquals(covered, range.first)
            covered += range.second
            index++
        }
        assertEquals(10L, covered)
    }

    @Test
    fun chunkSourcesReadByOffset() {
        val bytes = ByteArray(10) { it.toByte() }
        val mem = ContainerApi.ByteArrayChunkSource(bytes)
        assertEquals(10L, mem.length)
        assertTrue(mem.readChunk(8, 4).contentEquals(byteArrayOf(8, 9)))
        assertTrue(mem.readChunk(0, 10).contentEquals(bytes))

        val file = java.io.File.createTempFile("chunk_source", ".bin")
        try {
            file.writeBytes(bytes)
            val fs = ContainerApi.FileChunkSource(file)
            assertEquals(10L, fs.length)
            assertTrue(fs.readChunk(8, 4).contentEquals(byteArrayOf(8, 9)))
            assertTrue(fs.readChunk(0, 3).contentEquals(byteArrayOf(0, 1, 2)))
            assertEquals(0, fs.readChunk(10, 4).size)
        } finally {
            file.delete()
        }
    }

    @Test
    fun buildPublishPartsEmitsVideoMediaEntry() {
        val parts = ContainerApi.buildPublishParts(
            text = "带视频微博",
            visible = 1,
            media = listOf(
                ContainerApi.UploadedMedia(
                    fid = "4288232720938283",
                    md5 = "d41d8cd98f00b204e9800998ecf8427e",
                    bypass = "multimedia.video",
                    type = "video",
                    mediaId = "4288232720938283",
                ),
            ),
        )
        assertEquals("带视频微博", parts["content"])
        assertEquals("1", parts["visible"])
        val mediaArr = JSONArray(parts.getValue("media"))
        assertEquals(1, mediaArr.length())
        val first = mediaArr.getJSONObject(0)
        assertEquals("video", first.getString("type"))
        assertEquals("4288232720938283", first.getString("fid"))
        assertEquals("localfile", first.getString("createtype"))
        assertEquals("multimedia.video", first.getString("bypass"))
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", first.getString("pic_raw_md5"))
        assertEquals("0", first.getString("pic_source"))
        assertEquals("0", first.getString("picStatus"))
    }

    @Test
    fun resolveMediaPickEnforcesVideoImageExclusion() {
        // 新选视频 → 清图片。
        val (imgs1, vid1) = resolveMediaPick(listOf("a", "b"), null, emptyList(), "v")
        assertTrue(imgs1.isEmpty())
        assertEquals("v", vid1)
        // 新选图片 → 清视频。
        val (imgs2, vid2) = resolveMediaPick(emptyList(), "v", listOf("a"), null)
        assertEquals(listOf("a"), imgs2)
        assertNull(vid2)
        // 本次没选任何东西 → 保持现状。
        val (imgs3, vid3) = resolveMediaPick(listOf("a"), null, emptyList(), null)
        assertEquals(listOf("a"), imgs3)
        assertNull(vid3)
        val (imgs4, vid4) = resolveMediaPick(emptyList(), "v", emptyList(), null)
        assertTrue(imgs4.isEmpty())
        assertEquals("v", vid4)
    }
}
