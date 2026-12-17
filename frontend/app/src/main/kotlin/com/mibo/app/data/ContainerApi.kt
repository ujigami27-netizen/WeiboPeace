package com.mibo.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Share 3.9.6 客户端容器协议通道（`https://api.weibo.cn/2/`）。
 *
 * 所有客户端登录账号（`LOGIN_TYPE_CLIENT`）的业务读/写请求优先走这一层：
 * 用 `gsid` + `s` + `i` + `aid` + `cum` 签名认证，不依赖 `m.weibo.cn` 或 `weibo.com`
 * 的网页 `SUB` Cookie，因此网页侧会话被风控/踢出时仍可稳定使用。
 */
object ContainerApi {

    val AUTH_ERRNOS = setOf("-100", "21327", "21315", "21301", "50113002")

    private const val SHARE_SOURCE = "7501641714"
    private const val PIC_DISCOVERY_TTL_MS = 180_000L
    private const val DEFAULT_CHUNK_BYTES = 4096 * 1024

    data class UploadedMedia(
        val fid: String,
        val md5: String = "",
        val bypass: String = "unistore.image",
        /** 发布媒体类型：普通图片 pic；动态照片勾选实况时 livephoto。 */
        val type: String = "pic",
        /** MSS 计划的原始 media_id（如 "1042018:m1"）；Legacy 计划为空。 */
        val mediaId: String = "",
        /** 上传分片响应里原生的 `fid` 字段（若有）；发微博用不到，私信 fids 只认它。 */
        val dmFid: String = "",
        /** 实况图子类型标记（livephoto）；空 = 普通图片。 */
        val subtype: String = "",
        /** 实况图视频段的 usid（视频段走 livephoto 分支上传所得）；空 = 普通图片。 */
        val videoFid: String = "",
    ) {
        val isLivePhoto: Boolean
            get() = subtype.isNotBlank() && videoFid.isNotBlank()
    }

    internal data class PicDiscovery(
        val initUrl: String,
        val uploadUrl: String,
        val bypass: String,
    )

    internal sealed interface PicUploadInit {
        val chunkBytes: Int
        val auth: String

        data class Mss(
            val uploadId: String,
            val mediaId: String,
            val uploadProtocol: String,
            val uploadUrl: String,
            override val chunkBytes: Int,
            override val auth: String,
        ) : PicUploadInit

        data class Legacy(
            val fileToken: String,
            val urlTag: String,
            val uploadUrl: String,
            override val chunkBytes: Int,
            override val auth: String,
        ) : PicUploadInit
    }

    private data class DiscoverySet(
        val pic: PicDiscovery,
        val livephoto: PicDiscovery?,
        val video: PicDiscovery?,
        /** multidiscovery 根部下发的水印 JSON（本账号专属，含 nick/uid），video 上传透传用。 */
        val watermark: String = "",
    )

    /**
     * 按偏移取片的字节来源：图片走内存 [ByteArray]，视频走文件随机读，
     * 避免几十 MB～数 GB 的视频整读入内存（v1.93）。
     */
    internal interface ChunkSource {
        val length: Long
        fun readChunk(offset: Long, maxLen: Int): ByteArray
    }

    internal class ByteArrayChunkSource(private val bytes: ByteArray) : ChunkSource {
        override val length: Long get() = bytes.size.toLong()

        override fun readChunk(offset: Long, maxLen: Int): ByteArray {
            val start = offset.toInt()
            val end = minOf(bytes.size, start + maxLen)
            return if (start == 0 && end == bytes.size) bytes else bytes.copyOfRange(start, end)
        }
    }

    internal class FileChunkSource(private val file: File) : ChunkSource {
        override val length: Long get() = file.length()

        override fun readChunk(offset: Long, maxLen: Int): ByteArray {
            val size = minOf(maxLen.toLong(), length - offset).toInt()
            if (size <= 0) return ByteArray(0)
            val buf = ByteArray(size)
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(offset)
                raf.readFully(buf)
            }
            return buf
        }
    }

    internal fun chunkCount(totalBytes: Long, chunkBytes: Int): Long =
        if (totalBytes <= 0L || chunkBytes <= 0) 0L else (totalBytes + chunkBytes - 1L) / chunkBytes

    /** 第 [index] 片的 (起点偏移, 字节长度)；越界返回 null。 */
    internal fun chunkRange(totalBytes: Long, chunkBytes: Int, index: Long): Pair<Long, Int>? {
        if (index < 0 || index >= chunkCount(totalBytes, chunkBytes)) return null
        val start = index * chunkBytes
        val len = minOf(chunkBytes.toLong(), totalBytes - start).toInt()
        return start to len
    }

    private data class PicDiscoveryCache(
        val uid: String,
        val fetchedAtMs: Long,
        val info: DiscoverySet,
    )

    @Volatile
    private var picDiscoveryCache: PicDiscoveryCache? = null

    private fun buildQuery(
        path: String,
        uid: String,
        gsid: String,
        aid: String,
        extra: Map<String, String?>,
    ): LinkedHashMap<String, String?> {
        val query = linkedMapOf<String, String?>()
        ClientLogin.putCommonParams(query, ClientLogin.FROM)
        query["s"] = ClientLogin.signInfo(uid)
        val iVal = ClientLogin.iValue()
        if (iVal.isNotBlank()) query["i"] = iVal
        query["gsid"] = gsid
        extra.forEach { (k, v) -> if (v != null) query[k] = v }
        ClientLogin.signQuery(path, query, aid)
        return query
    }

    private fun buildBodyParts(
        uid: String,
        gsid: String,
        extra: Map<String, String> = emptyMap(),
    ): LinkedHashMap<String, String> {
        val common = linkedMapOf<String, String?>()
        ClientLogin.putCommonParams(common, ClientLogin.FROM)
        val parts = linkedMapOf<String, String>()
        common.forEach { (k, v) -> if (v != null) parts[k] = v }
        parts["s"] = ClientLogin.signInfo(uid)
        parts["gsid"] = gsid
        extra.forEach { (k, v) -> parts[k] = v }
        return parts
    }

    internal fun checkSuccess(root: JSONObject): JSONObject {
        val errno = ClientLogin.errorCode(root)
        if (errno != null) {
            throw ApiException(ClientLogin.errorMessage(root), errno)
        }
        if (root.has("ok") && root.optInt("ok", 1) != 1) {
            throw ApiException(ClientLogin.errorMessage(root))
        }
        return root
    }

    suspend fun get(
        path: String,
        uid: String,
        gsid: String,
        aid: String = "",
        extra: Map<String, String?> = emptyMap(),
    ): JSONObject {
        val resolvedAid = aid.ifBlank { ClientLogin.ensureAid() }
        val query = buildQuery(path, uid, gsid, resolvedAid, extra)
        val resp = Api.containerGetShare(path, query, ClientLogin.validatorHeaders(uid))
        ClientLogin.recordValidator(resp.xValidator)
        return checkSuccess(resp.json)
    }

    suspend fun getRaw(
        path: String,
        uid: String,
        gsid: String,
        aid: String = "",
        extra: Map<String, String?> = emptyMap(),
    ): String {
        val resolvedAid = aid.ifBlank { ClientLogin.ensureAid() }
        val query = buildQuery(path, uid, gsid, resolvedAid, extra)
        val (text, validator) = Api.containerGetRawShare(path, query, ClientLogin.validatorHeaders(uid))
        ClientLogin.recordValidator(validator)
        return text
    }

    suspend fun post(
        path: String,
        uid: String,
        gsid: String,
        aid: String = "",
        form: Map<String, String> = emptyMap(),
        queryExtra: Map<String, String?> = emptyMap(),
    ): JSONObject {
        val resolvedAid = aid.ifBlank { ClientLogin.ensureAid() }
        val query = buildQuery(path, uid, gsid, resolvedAid, queryExtra)
        val resp = Api.containerPostShare(path, query, form, ClientLogin.validatorHeaders(uid))
        ClientLogin.recordValidator(resp.xValidator)
        return checkSuccess(resp.json)
    }

    suspend fun postMultipart(
        path: String,
        uid: String,
        gsid: String,
        aid: String = "",
        parts: Map<String, String> = emptyMap(),
        queryExtra: Map<String, String?> = emptyMap(),
        includeAuthInBody: Boolean = true,
    ): JSONObject {
        val resolvedAid = aid.ifBlank { ClientLogin.ensureAid() }
        val query = buildQuery(path, uid, gsid, resolvedAid, queryExtra)
        val body = if (includeAuthInBody) buildBodyParts(uid, gsid, parts) else parts
        val resp = Api.containerPostShare(
            path = path,
            query = query,
            form = body,
            headers = ClientLogin.validatorHeaders(uid),
            multipart = true,
        )
        ClientLogin.recordValidator(resp.xValidator)
        return checkSuccess(resp.json)
    }

    suspend fun postFileMultipart(
        path: String,
        uid: String,
        gsid: String,
        aid: String = "",
        parts: Map<String, String> = emptyMap(),
        fileField: String,
        fileName: String,
        bytes: ByteArray,
        mimeType: String = "image/jpeg",
        queryExtra: Map<String, String?> = emptyMap(),
        includeAuthInBody: Boolean = true,
    ): JSONObject {
        val resolvedAid = aid.ifBlank { ClientLogin.ensureAid() }
        val query = buildQuery(path, uid, gsid, resolvedAid, queryExtra)
        val body = if (includeAuthInBody) buildBodyParts(uid, gsid, parts) else parts
        val resp = Api.containerPostFileShare(
            path = path,
            query = query,
            form = body,
            fileField = fileField,
            fileName = fileName,
            bytes = bytes,
            mimeType = mimeType,
            headers = ClientLogin.validatorHeaders(uid),
        )
        ClientLogin.recordValidator(resp.xValidator)
        return checkSuccess(resp.json)
    }

    /** 上传并更换头像：走 Share 容器通道 `account/avatar_upload`。 */
    suspend fun uploadAvatar(
        uid: String,
        gsid: String,
        aid: String = "",
        bytes: ByteArray,
        fileName: String = "avatar.jpg",
        mimeType: String = "image/jpeg",
        cropWidth: Int = 720,
    ): JSONObject {
        if (bytes.isEmpty()) throw ApiException("图片内容为空")
        val parts = mapOf(
            "trim_x" to "0",
            "trim_y" to "0",
            "trim_width" to cropWidth.coerceAtLeast(1).toString(),
        )
        return try {
            postFileMultipart(
                path = "account/avatar_upload",
                uid = uid,
                gsid = gsid,
                aid = aid,
                parts = parts,
                fileField = "avatar",
                fileName = fileName,
                bytes = bytes,
                mimeType = mimeType,
            )
        } catch (e: ApiException) {
            val msg = e.message.orEmpty()
            val retryWithImageField = e.errno in setOf("10008", "20002", "20003") ||
                msg.contains("image", ignoreCase = true) ||
                msg.contains("参数")
            if (!retryWithImageField) throw e
            postFileMultipart(
                path = "account/avatar_upload",
                uid = uid,
                gsid = gsid,
                aid = aid,
                parts = parts,
                fileField = "image",
                fileName = fileName,
                bytes = bytes,
                mimeType = mimeType,
            )
        }
    }

    /** 更新昵称 / 个人简介：走 Share 容器通道 `users/update`。 */
    suspend fun updateProfileBasic(
        uid: String,
        gsid: String,
        aid: String = "",
        screenName: String? = null,
        description: String? = null,
    ): JSONObject {
        val form = LinkedHashMap<String, String>()
        if (screenName != null) form["screen_name"] = screenName
        if (description != null) form["description"] = description
        if (form.isEmpty()) throw ApiException("没有需要修改的资料")
        return post(
            path = "users/update",
            uid = uid,
            gsid = gsid,
            aid = aid,
            form = form,
        )
    }

    /** 上传并更换主页背景图：先上传图片拿到媒体 ID，再提交 `profile/set/pure/covers`。 */
    suspend fun updateCover(
        uid: String,
        gsid: String,
        aid: String = "",
        bytes: ByteArray,
        fileName: String = "cover.jpg",
    ): JSONObject {
        val uploaded = uploadPic(
            uid = uid,
            gsid = gsid,
            aid = aid,
            bytes = bytes,
            fileName = fileName,
            md5Hex = md5Hex(bytes),
        )
        return post(
            path = "profile/set/pure/covers",
            uid = uid,
            gsid = gsid,
            aid = aid,
            form = mapOf(
                "covers" to uploaded.fid,
                "pic_id" to uploaded.fid,
            ),
        )
    }

    internal fun buildPublishMediaJson(media: List<UploadedMedia>): String {
        val arr = JSONArray()
        for (item in media) {
            val obj = JSONObject()
                .put("createtype", "localfile")
                .put("fid", item.fid)
                .put("type", if (item.isLivePhoto) "pic" else item.type)
                .put("pic_source", "0")
                .put("picStatus", "0")
            if (item.bypass.isNotBlank()) obj.put("bypass", item.bypass)
            if (item.md5.isNotBlank()) obj.put("pic_raw_md5", item.md5)
            if (item.isLivePhoto) {
                obj.put("subtype", item.subtype)
                obj.put("video", item.videoFid)
            }
            arr.put(obj)
        }
        val json = arr.toString()
        if (media.any { it.isLivePhoto || it.type == "video" }) {
            ProbeLog.appendText("publish_media", json)
        }
        return json
    }

    internal fun buildPublishParts(
        text: String,
        visible: Int = 0,
        media: List<UploadedMedia> = emptyList(),
        listId: String? = null,
    ): LinkedHashMap<String, String> {
        val parts = linkedMapOf<String, String>()
        parts["content"] = text
        parts["visible"] = visible.toString()
        if (visible == 3 && !listId.isNullOrBlank()) {
            parts["list_id"] = listId
        }
        if (media.isNotEmpty()) {
            parts["media"] = buildPublishMediaJson(media)
        }
        return parts
    }

    internal fun buildRepostParts(
        id: String,
        text: String,
        visible: Int = 0,
        media: List<UploadedMedia> = emptyList(),
        listId: String? = null,
    ): LinkedHashMap<String, String> {
        val parts = linkedMapOf<String, String>()
        parts["id"] = id
        parts["status"] = text
        parts["visible"] = visible.toString()
        if (visible == 3 && !listId.isNullOrBlank()) {
            parts["list_id"] = listId
        }
        if (media.isNotEmpty()) {
            parts["media"] = buildPublishMediaJson(media)
        }
        return parts
    }

    internal fun buildCommentParts(
        id: String,
        text: String,
        media: List<UploadedMedia> = emptyList(),
    ): LinkedHashMap<String, String> {
        val parts = linkedMapOf<String, String>()
        parts["id"] = id
        parts["comment"] = if (media.isNotEmpty() && text.isBlank()) "图片评论" else text
        if (media.isNotEmpty()) {
            parts["media"] = buildPublishMediaJson(media)
        }
        return parts
    }

    internal fun buildReplyCommentParts(
        id: String,
        cid: String,
        text: String,
        media: List<UploadedMedia> = emptyList(),
    ): LinkedHashMap<String, String> {
        val parts = linkedMapOf<String, String>()
        parts["id"] = id
        parts["cid"] = cid
        parts["comment"] = if (media.isNotEmpty() && text.isBlank()) "图片评论" else text
        if (media.isNotEmpty()) {
            parts["media"] = buildPublishMediaJson(media)
        }
        return parts
    }

    internal fun parsePicDiscovery(root: JSONObject): PicDiscovery {
        val pic = root.optJSONObject("pic") ?: root.optJSONObject("image")
        val initUrl = pic?.str("init_url").orEmpty()
        val uploadUrl = pic?.str("upload_url").orEmpty()
        val bypass = pic?.str("bypass").orEmpty().ifBlank { "unistore.image" }
        if (initUrl.isBlank()) throw ApiException("获取图片上传配置失败")
        return PicDiscovery(initUrl = initUrl, uploadUrl = uploadUrl, bypass = bypass)
    }

    /** The multidiscovery livephoto branch (uniupload endpoints, bypass unistore.video); null when absent. */
    internal fun parseLivephotoDiscovery(root: JSONObject): PicDiscovery? {
        val lp = root.optJSONObject("livephoto") ?: return null
        val initUrl = lp.str("init_url").orEmpty()
        if (initUrl.isBlank()) return null
        return PicDiscovery(
            initUrl = initUrl,
            uploadUrl = lp.str("upload_url").orEmpty(),
            bypass = lp.str("bypass").orEmpty().ifBlank { "unistore.video" },
        )
    }

    /**
     * The multidiscovery video branch (v1.93); null when the server does not offer
     * one for this account/source. The unified file-service doc puts the video
     * bypass at `multimedia.video`; the branch value wins when present.
     */
    internal fun parseVideoDiscovery(root: JSONObject): PicDiscovery? {
        val v = root.optJSONObject("video") ?: return null
        val initUrl = v.str("init_url").orEmpty()
        if (initUrl.isBlank()) return null
        return PicDiscovery(
            initUrl = initUrl,
            uploadUrl = v.str("upload_url").orEmpty(),
            bypass = v.str("bypass").orEmpty().ifBlank { "multimedia.video" },
        )
    }

    /**
     * multidiscovery 根部的 `watermark` 字段：服务端按账号下发的水印 JSON 串
     * （真机探针 2026-11-30 确有此字段，形如 {"logo":1,...,"nick":"@…","url":"weibo.com/u/<uid>"}）。
     * video 的 init/分片要带 watermark 时以这串为准，不用本地猜测值。
     */
    internal fun parseDiscoveryWatermark(root: JSONObject): String = root.str("watermark")

    internal fun parseUploadInit(
        root: JSONObject,
        fallbackUploadUrl: String,
        preferInitUploadUrl: Boolean = false,
    ): PicUploadInit {
        checkSuccess(root)
        val auth = root.str("auth")
        val uploadId = root.str("upload_id")
        if (uploadId.isNotBlank()) {
            val mediaId = root.str("media_id")
            val strategy = root.optJSONObject("strategy")
            val chunkKb = strategy?.int("chunk_size", 4096) ?: 4096
            val chunkBytes = if (chunkKb > 0) chunkKb * 1024 else DEFAULT_CHUNK_BYTES
            val uploadProtocol = strategy?.str("upload_protocol").orEmpty()
            // Legacy 分支一直优先用 init 响应自带的 upload_url，MSS 此前一律用
            // discovery 的兜底地址。视频分支的 auth 是 init 按其自有上传主机签发
            // 的，兜底地址若指向另一台主机，分片必然 auth faild!（v1.94：仅视频
            // 打开优先，图片/实况图行为不变）。
            val initUploadUrl = root.str("upload_url")
            val mssUploadUrl = if (preferInitUploadUrl && initUploadUrl.isNotBlank()) {
                initUploadUrl
            } else {
                fallbackUploadUrl
            }
            if (mediaId.isBlank() || mssUploadUrl.isBlank()) {
                throw ApiException("图片上传初始化失败")
            }
            return PicUploadInit.Mss(
                uploadId = uploadId,
                mediaId = mediaId,
                uploadProtocol = uploadProtocol,
                uploadUrl = mssUploadUrl,
                chunkBytes = chunkBytes,
                auth = auth,
            )
        }
        val fileToken = root.str("fileToken")
        val urlTag = root.str("urlTag")
        val chunkKb = root.int("length", 4096)
        val chunkBytes = if (chunkKb > 0) chunkKb * 1024 else DEFAULT_CHUNK_BYTES
        val uploadUrl = root.str("upload_url").ifBlank { fallbackUploadUrl }
        if (fileToken.isBlank() || uploadUrl.isBlank()) {
            throw ApiException("图片上传初始化失败")
        }
        return PicUploadInit.Legacy(
            fileToken = fileToken,
            urlTag = urlTag,
            uploadUrl = uploadUrl,
            chunkBytes = chunkBytes,
            auth = auth,
        )
    }

    private suspend fun discoverUploadEndpoints(uid: String, gsid: String, aid: String): DiscoverySet {
        val now = System.currentTimeMillis()
        val cached = picDiscoveryCache
        if (cached != null && cached.uid == uid && now - cached.fetchedAtMs < PIC_DISCOVERY_TTL_MS) {
            return cached.info
        }
        val root = get(
            path = "multimedia/multidiscovery",
            uid = uid,
            gsid = gsid,
            aid = aid,
            extra = mapOf(
                "source" to SHARE_SOURCE,
                "moduleID" to "700",
                "version" to "3",
                "auth_accept" to "video",
            ),
        )
        ProbeLog.append("multidiscovery", root)
        val info = DiscoverySet(
            pic = parsePicDiscovery(root),
            livephoto = parseLivephotoDiscovery(root),
            video = parseVideoDiscovery(root),
            watermark = parseDiscoveryWatermark(root),
        )
        picDiscoveryCache = PicDiscoveryCache(uid = uid, fetchedAtMs = now, info = info)
        return info
    }

    private fun uploadNetworkStatus(): String = when (Api.networkType()) {
        "wifi" -> "wifi"
        "4g" -> "4g"
        else -> "N/A"
    }

    internal fun md5Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun buildUploadQueryBase(
        uid: String,
        gsid: String,
        aid: String,
        includeGsid: Boolean,
        includeSource: Boolean,
    ): LinkedHashMap<String, String?> {
        val query = linkedMapOf<String, String?>()
        ClientLogin.putCommonParams(query, ClientLogin.FROM)
        query["s"] = ClientLogin.signInfo(uid)
        if (includeGsid) query["gsid"] = gsid
        if (includeSource) {
            query["source"] = SHARE_SOURCE
            query["moduleID"] = "700"
        }
        val iVal = ClientLogin.iValue()
        if (iVal.isNotBlank()) query["i"] = iVal
        query["status"] = uploadNetworkStatus()
        if (aid.isNotBlank()) query["aid"] = aid
        return query
    }

    suspend fun uploadPic(
        uid: String,
        gsid: String,
        aid: String = "",
        bytes: ByteArray,
        fileName: String,
        md5Hex: String,
        mediaType: String = "pic",
        ori: String = "0",
    ): UploadedMedia = uploadMedia(
        uid = uid,
        gsid = gsid,
        aid = aid,
        source = ByteArrayChunkSource(bytes),
        fileName = fileName,
        md5Hex = md5Hex,
        mediaType = mediaType,
        ori = ori,
    )

    /**
     * 视频上传（v1.93）：走 multidiscovery 的 video 分支，文件按偏移流式取片，
     * 拿到 media_id 后由发布 media 条目以 type=video 引用。discovery 未下发
     * video 分支、或 init 的 strategy.upload_protocol 是 sve（按 GOP 切片、
     * 现有字节分片机不适用）时明确失败，并把原始响应记入 ProbeLog 待适配——
     * 不硬编猜测协议。
     */
    suspend fun uploadVideo(
        uid: String,
        gsid: String,
        aid: String = "",
        file: File,
        fileName: String,
        md5Hex: String,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): UploadedMedia = uploadMedia(
        uid = uid,
        gsid = gsid,
        aid = aid,
        source = FileChunkSource(file),
        fileName = fileName,
        md5Hex = md5Hex,
        mediaType = "video",
        ori = "0",
        onProgress = onProgress,
    )

    private suspend fun uploadMedia(
        uid: String,
        gsid: String,
        aid: String = "",
        source: ChunkSource,
        fileName: String,
        md5Hex: String,
        mediaType: String = "pic",
        ori: String = "0",
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): UploadedMedia {
        if (source.length <= 0L) {
            throw ApiException(if (mediaType == "video") "视频内容为空" else "图片内容为空")
        }
        val resolvedAid = aid.ifBlank { ClientLogin.ensureAid() }
        val discoverySet = discoverUploadEndpoints(uid, gsid, resolvedAid)
        // A livephoto upload must go to the discovery livephoto branch (uniupload +
        // bypass unistore.video); the pic branch accepts the init but the stored media
        // is then unresolvable (trial A, 2026-11-27: post had no image at all).
        val discovery = when {
            mediaType == "livephoto" && discoverySet.livephoto != null -> discoverySet.livephoto
            mediaType == "video" -> discoverySet.video ?: run {
                ProbeLog.appendText("upload_video", "multidiscovery 未下发 video 分支")
                throw ApiException("服务端未下发视频上传通道，暂时无法发布视频")
            }
            else -> discoverySet.pic
        }
        if (mediaType == "video") {
            // 分支摘要（主机 + bypass，URL 已去查询串）：与 upload_init 响应对照，
            // 一眼确认 video 分支的 init/upload 落在哪台主机、bypass 原值是什么。
            fun branchDesc(label: String, d: PicDiscovery?): String =
                if (d == null) "$label=<absent>" else {
                    "$label init=${d.initUrl.substringBefore('?')} upload=${d.uploadUrl.substringBefore('?')} bypass=${d.bypass}"
                }
            ProbeLog.appendText(
                "upload_discovery",
                branchDesc("pic", discoverySet.pic) + "\n" +
                    branchDesc("livephoto", discoverySet.livephoto) + "\n" +
                    branchDesc("video", discoverySet.video),
            )
        }
        val initProps = JSONObject().put("ori", ori).toString()
        val initQuery = buildUploadQueryBase(
            uid = uid,
            gsid = gsid,
            aid = resolvedAid,
            includeGsid = true,
            // video 的 init 落在 fileplatform 系主机：该服务的鉴权按 (source, 登录态)
            // 定位应用与用户，已知调用方（网页 multi-uploader、开放平台文件接口、本
            // 服务的分片请求）都带 source；v1.93/1.94 的 init 唯独漏了它，真机回
            // 20304「auth faild!」（v1.95）。pic/livephoto 的 init 在 unistore 系、
            // 靠 gsid+s+from 识别，保持不带 source 的原口径。
            includeSource = mediaType == "video",
        ).apply {
            put("type", mediaType)
            put("check", md5Hex)
            put("name", fileName)
            put("length", source.length.toString())
            put("mediaprops", initProps)
            if (mediaType == "video") {
                // 统一文件服务文档口径：video 的 init 额外带 createtype（v1.94）。
                put("createtype", "localfile")
                // 与 MSS 分片同口径补显式 uid（分片一直有、init 一直漏）。
                put("uid", uid)
                // watermark 透传 discovery 根部按账号下发的 JSON（v1.95），
                // 服务端没下发时不带此参数。
                if (discoverySet.watermark.isNotBlank()) put("watermark", discoverySet.watermark)
            }
        }
        if (mediaType == "video") {
            ProbeLog.appendText(
                "upload_init_request",
                "type=$mediaType name=$fileName length=${source.length} check=$md5Hex " +
                    "init=${discovery.initUrl.substringBefore('?')} mediaprops=$initProps createtype=localfile " +
                    "source=$SHARE_SOURCE uid=$uid watermarkLen=${discoverySet.watermark.length}",
            )
        }
        val plan = try {
            val initResp = Api.containerUrlGetShare(discovery.initUrl, initQuery, ClientLogin.validatorHeaders(uid))
            ClientLogin.recordValidator(initResp.xValidator)
            ProbeLog.append("upload_init type=" + mediaType, initResp.json)
            parseUploadInit(initResp.json, discovery.uploadUrl, preferInitUploadUrl = mediaType == "video")
        } catch (e: ApiException) {
            if (mediaType == "video") {
                ProbeLog.appendText("upload_error", "type=video step=init msg=" + e.message)
            }
            throw e
        }
        if (mediaType == "video") {
            val planDesc = when (plan) {
                is PicUploadInit.Mss ->
                    "plan=Mss protocol=${plan.uploadProtocol} chunkBytes=${plan.chunkBytes} " +
                        "authPresent=${plan.auth.isNotBlank()} upload=${plan.uploadUrl.substringBefore('?')}"
                is PicUploadInit.Legacy ->
                    "plan=Legacy chunkBytes=${plan.chunkBytes} " +
                        "authPresent=${plan.auth.isNotBlank()} upload=${plan.uploadUrl.substringBefore('?')}"
            }
            ProbeLog.appendText("upload_strategy type=video", planDesc)
        }
        if (mediaType == "video" && plan is PicUploadInit.Mss &&
            plan.uploadProtocol.contains("sve", ignoreCase = true)
        ) {
            // sve 按 GOP/时长切片，与下面的字节分片协议不是一回事；原始 strategy
            // 已随 upload_init 一起落盘，这里只留一行结论并明确失败。
            ProbeLog.appendText("upload_strategy type=video", "upload_protocol=" + plan.uploadProtocol)
            throw ApiException("视频上传协议暂不支持（" + plan.uploadProtocol + "），已记录日志待适配")
        }

        val totalChunks = chunkCount(source.length, plan.chunkBytes)
        var legacyFid = ""
        var rawFid = ""
        var lastChunkJson: JSONObject? = null
        var sentBytes = 0L
        var index = 0L
        while (index < totalChunks) {
            val (start, chunkLen) = chunkRange(source.length, plan.chunkBytes, index) ?: break
            val chunk = source.readChunk(start, chunkLen)
            val chunkMd5 = if (totalChunks == 1L) md5Hex else md5Hex(chunk)
            val headers = ClientLogin.validatorHeaders(uid).apply {
                if (plan.auth.isNotBlank()) put("X-Up-Auth", plan.auth)
            }
            val uploadQuery = buildUploadQueryBase(
                uid = uid,
                gsid = gsid,
                aid = resolvedAid,
                includeGsid = plan.auth.isBlank(),
                includeSource = true,
            )
            val targetUrl = when (plan) {
                is PicUploadInit.Mss -> {
                    uploadQuery["uid"] = uid
                    uploadQuery["count"] = totalChunks.toString()
                    uploadQuery["index"] = index.toString()
                    uploadQuery["size"] = chunk.size.toString()
                    uploadQuery["check"] = chunkMd5
                    uploadQuery["startloc"] = start.toString()
                    uploadQuery["upload_id"] = plan.uploadId
                    uploadQuery["media_id"] = plan.mediaId
                    uploadQuery["upload_protocol"] = plan.uploadProtocol
                    if (mediaType == "video") {
                        // docs/01 §5.2 分片协议：视频额外带这三项（v1.94）；
                        // watermark 改透传 discovery 下发值，缺失才回退 "0"（v1.95）。
                        uploadQuery["createtype"] = "localfile"
                        uploadQuery["raw_md5"] = md5Hex
                        uploadQuery["watermark"] = discoverySet.watermark.ifBlank { "0" }
                    }
                    plan.uploadUrl
                }
                is PicUploadInit.Legacy -> {
                    val sendProps = JSONObject()
                        .put("ori", ori.toIntOrNull() ?: 0)
                        .put("pri", 0)
                        .put("print_mark", 0)
                        .toString()
                    uploadQuery["act"] = "send"
                    uploadQuery["chunkcount"] = totalChunks.toString()
                    uploadQuery["chunkindex"] = index.toString()
                    uploadQuery["chunksize"] = chunk.size.toString()
                    uploadQuery["urltag"] = plan.urlTag
                    uploadQuery["sectioncheck"] = chunkMd5
                    uploadQuery["startloc"] = start.toString()
                    uploadQuery["filecheck"] = md5Hex
                    uploadQuery["filetoken"] = plan.fileToken
                    uploadQuery["filelength"] = source.length.toString()
                    uploadQuery["type"] = mediaType
                    uploadQuery["file_source"] = "9"
                    uploadQuery["mediaprops"] = sendProps
                    if (mediaType == "video") {
                        // docs/01 §5.2 分片协议：视频额外带这三项（v1.94）；
                        // watermark 改透传 discovery 下发值，缺失才回退 "0"（v1.95）。
                        uploadQuery["createtype"] = "localfile"
                        uploadQuery["raw_md5"] = md5Hex
                        uploadQuery["watermark"] = discoverySet.watermark.ifBlank { "0" }
                    }
                    plan.uploadUrl
                }
            }
            val resp = Api.containerUrlPostBytesShare(
                fullUrl = targetUrl,
                query = uploadQuery,
                bytes = chunk,
                headers = headers,
                longTimeout = mediaType == "video",
            )
            ClientLogin.recordValidator(resp.xValidator)
            try {
                checkSuccess(resp.json)
                resp.json.str("fid").takeIf { it.isNotBlank() }?.let { rawFid = it }
                when (plan) {
                    is PicUploadInit.Mss -> {
                        if (!resp.json.optBoolean("result", false)) {
                            throw ApiException(ClientLogin.errorMessage(resp.json))
                        }
                    }
                    is PicUploadInit.Legacy -> {
                        val picId = resp.json.str("pic_id").ifBlank { resp.json.str("fid") }
                            .ifBlank { resp.json.str("media_id") }.ifBlank { resp.json.str("file_id") }
                            .ifBlank { resp.json.str("usid") }
                        if (picId.isNotBlank()) legacyFid = picId
                        lastChunkJson = resp.json
                    }
                }
            } catch (e: ApiException) {
                // 失败分片的响应原文 + 步位标记：与 upload_init 对照即可定死
                // 「auth faild!」出在 init 还是某片分片（v1.94 探针补全）。
                if (mediaType == "video") {
                    ProbeLog.append("upload_chunk_error type=video index=" + index, resp.json)
                    ProbeLog.appendText("upload_error", "type=video step=chunk index=$index msg=" + e.message)
                }
                throw e
            }
            if (mediaType == "video") {
                if (index == 0L) ProbeLog.append("upload_chunk_first type=video", resp.json)
                lastChunkJson = resp.json
            }
            sentBytes += chunk.size
            onProgress?.invoke(sentBytes, source.length)
            index++
        }
        if (mediaType == "livephoto" || mediaType == "video") {
            lastChunkJson?.let { ProbeLog.append("upload_chunk_last", it) }
        }
        if (plan is PicUploadInit.Legacy && legacyFid.isBlank()) {
            // The unistore-service branches (livephoto) do not inline the final id in
            // chunk responses (trial A2, 2026-11-27): finalize with act=check.
            legacyFid = finalizeLegacyUpload(plan, discovery, uid, gsid, resolvedAid, md5Hex, mediaType)
            if (legacyFid.isBlank() && mediaType == "video") {
                ProbeLog.appendText("upload_error", "type=video step=check msg=act=check 未返回媒体 id")
            }
        }
        val fid = when (plan) {
            is PicUploadInit.Mss -> plan.mediaId
            is PicUploadInit.Legacy -> legacyFid.ifBlank {
                throw ApiException(if (mediaType == "video") "视频上传失败" else "图片上传失败")
            }
        }
        ProbeLog.appendText("upload_result", "type=" + mediaType + " plan=" + plan.javaClass.simpleName + " fid=" + fid)
        return UploadedMedia(
            fid = fid,
            type = mediaType,
            md5 = md5Hex,
            bypass = discovery.bypass,
            mediaId = (plan as? PicUploadInit.Mss)?.mediaId.orEmpty(),
            dmFid = rawFid,
        )
    }

    /**
     * 实况图双路上传（2026-11-27 按上游 COBO 已上线实现移植）：静图走 pic 分支
     * 拿 pid，视频段走 livephoto 分支拿 usid；发布媒体项保持 type=pic +
     * fid=静图 pid，另带 subtype=livephoto 与 video=usid 关联视频段。
     * 之前把整个动态照片文件按 type=livephoto 发布（fid=usid）会被服务端
     * 静默丢弃（A5 探针：send 响应 pic_ids=[]），不要再那样发。
     */
    suspend fun uploadLivePhoto(
        uid: String,
        gsid: String,
        aid: String = "",
        stillBytes: ByteArray,
        videoBytes: ByteArray,
        stillFileName: String = "pic.jpg",
        videoFileName: String = "live.mov",
        subtype: String = "livephoto",
    ): UploadedMedia {
        if (stillBytes.isEmpty()) throw ApiException("图片内容为空")
        if (videoBytes.isEmpty()) throw ApiException("实况视频内容为空")
        val resolvedAid = aid.ifBlank { ClientLogin.ensureAid() }
        val discoverySet = discoverUploadEndpoints(uid, gsid, resolvedAid)
        if (discoverySet.livephoto == null) throw ApiException("获取实况图上传配置失败")
        val still = uploadPic(
            uid, gsid, resolvedAid, stillBytes, stillFileName, md5Hex(stillBytes),
            mediaType = "pic", ori = "1",
        )
        val video = uploadPic(
            uid, gsid, resolvedAid, videoBytes, videoFileName, md5Hex(videoBytes),
            mediaType = "livephoto", ori = "1",
        )
        return UploadedMedia(
            fid = still.fid,
            md5 = still.md5,
            bypass = still.bypass,
            subtype = subtype,
            videoFid = video.fid,
        )
    }

    /** Legacy-plan finalize: act=check against the session host, then the branch host. */
    private suspend fun finalizeLegacyUpload(
        plan: PicUploadInit.Legacy,
        discovery: PicDiscovery,
        uid: String,
        gsid: String,
        aid: String,
        md5Hex: String,
        mediaType: String,
    ): String {
        val hosts = listOf(plan.uploadUrl, discovery.uploadUrl).distinct().filter { it.isNotBlank() }
        for (host in hosts) {
            val query = buildUploadQueryBase(
                uid = uid,
                gsid = gsid,
                aid = aid,
                includeGsid = true,
                includeSource = true,
            ).apply {
                put("act", "check")
                put("filetoken", plan.fileToken)
                put("filecheck", md5Hex)
                put("type", mediaType)
                put("urltag", plan.urlTag)
            }
            val resp = runCatching {
                Api.containerUrlGetShare(host, query, ClientLogin.validatorHeaders(uid))
            }.getOrNull() ?: continue
            ClientLogin.recordValidator(resp.xValidator)
            ProbeLog.append("upload_check type=" + mediaType, resp.json)
            val id = resp.json.str("pic_id").ifBlank { resp.json.str("fid") }
                .ifBlank { resp.json.str("media_id") }.ifBlank { resp.json.str("file_id") }
            if (id.isNotBlank()) return id
        }
        return ""
    }

    /**
     * `page/get_search_suggest` 返回顶层数组：`["关键词", [{"card": {...}}, ...]]`。
     * 兼容普通词条（`desc_dark` / `desc`）以及内嵌大V卡片（`card.user` / `card.users`）。
     */
    internal fun parseSearchSuggestResult(rawText: String): SearchSuggestResult {
        val root = runCatching { JSONArray(rawText) }.getOrNull() ?: return SearchSuggestResult(emptyList())
        val arr = root.optJSONArray(1) ?: return SearchSuggestResult(emptyList())
        val keywords = ArrayList<String>(arr.length())
        val directUsers = LinkedHashMap<String, User>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val card = item.optJSONObject("card") ?: item
            val embeddedUser = User.from(card.optJSONObject("user") ?: item.optJSONObject("user"))
            if (embeddedUser != null) {
                directUsers.putIfAbsent(embeddedUser.id, embeddedUser)
            }
            card.optJSONArray("users")?.let { arrUsers ->
                for (j in 0 until arrUsers.length()) {
                    User.from(arrUsers.optJSONObject(j))?.let { directUsers.putIfAbsent(it.id, it) }
                }
            }
            if (embeddedUser == null) {
                val word = card.str("desc_dark").ifBlank { card.str("desc") }.trim()
                if (word.isNotBlank() && word !in keywords) keywords.add(word)
            }
        }
        return SearchSuggestResult(keywords = keywords, users = directUsers.values.toList())
    }
}
