package com.example.xrimageviewer

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.common.PlaybackException
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.protocol.commons.socket.ProxySocketFactory
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.EnumSet
import java.util.concurrent.TimeUnit

@androidx.annotation.OptIn(UnstableApi::class)
internal class SmbNetworkShare(
    host: String,
    share: String,
    username: String,
    domain: String,
    password: CharArray,
) : NetworkShare {
    private val hostname = host.trim()
    private val shareName = share.trim()
    private val credentials: AuthenticationContext

    init {
        require(smbHost.matches(hostname) && !hostname.startsWith('-')) { "SMB 호스트 이름 또는 IPv4 주소를 입력하세요." }
        require(isSmbPathSegment(shareName)) { "공유 폴더 이름 하나를 입력하세요." }
        require(username.isNotBlank() && password.isNotEmpty()) { "SMB 사용자 이름과 비밀번호를 입력하세요." }
        credentials = AuthenticationContext(username, password, domain.trim().ifEmpty { null })
    }

    override val label = "SMB · $shareName"
    override val rootId = ""

    override fun list(folder: String): List<NetworkEntry> = smbIo {
        SMBClient(config).use { client ->
            connectDisk(client).use { disk ->
                disk.openDirectory(
                    folder, EnumSet.of(AccessMask.FILE_LIST_DIRECTORY, AccessMask.FILE_READ_ATTRIBUTES),
                    null, readSharing, SMB2CreateDisposition.FILE_OPEN, exactEntry,
                ).use { directory ->
                    val entries = directory.iterator().asSequence().take(5_001).toList()
                    if (entries.size > 5_000) throw IOException("Too many SMB directory entries")
                    entries.mapNotNull { entry ->
                        val name = entry.fileName
                        if (!isSmbPathSegment(name) ||
                            entry.fileAttributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L
                        ) return@mapNotNull null
                        val path = if (folder.isEmpty()) name else "$folder\\$name"
                        val isDirectory = entry.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
                        val type = if (isDirectory) null else networkMediaType(name) ?: return@mapNotNull null
                        NetworkEntry(path, name, isDirectory, type)
                    }
                }
            }
        }
    }

    override fun withImage(id: String, read: (InputStream) -> Unit) = smbIo {
        SMBClient(config).use { client ->
            connectDisk(client).use { disk ->
                openFile(disk, id).use { file -> file.inputStream.use(read) }
            }
        }
    }

    override fun video(id: String): Pair<Uri, DataSource.Factory> {
        val uri = Uri.Builder().scheme("smb").authority(hostname).appendPath(shareName).apply {
            id.split('\\').forEach(::appendPath)
        }.build()
        return uri to DataSource.Factory { SmbDataSource(id) }
    }

    private fun connectDisk(client: SMBClient): DiskShare {
        val session = client.connect(hostname).authenticate(credentials)
        if (session.isGuest || session.isAnonymous) throw IOException("SMB requires an authenticated session")
        return session.connectShare(shareName) as? DiskShare ?: throw IOException("SMB share is not a disk")
    }

    private fun openFile(disk: DiskShare, id: String): File {
        val file = disk.openFile(
            id, EnumSet.of(AccessMask.FILE_READ_DATA, AccessMask.FILE_READ_ATTRIBUTES),
            null, readSharing, SMB2CreateDisposition.FILE_OPEN, exactEntry,
        )
        try {
            if (file.fileInformation.basicInformation.fileAttributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L) {
                throw IOException("SMB reparse points are unsupported")
            }
            return file
        } catch (error: Exception) {
            try {
                file.close()
            } catch (closeError: Exception) {
                error.addSuppressed(closeError)
            }
            throw error
        }
    }

    private inner class SmbDataSource(private val path: String) : BaseDataSource(true) {
        private var client: SMBClient? = null
        private var disk: DiskShare? = null
        private var file: File? = null
        private var currentUri: Uri? = null
        private var position = 0L
        private var remaining = 0L

        override fun open(dataSpec: DataSpec): Long {
            transferInitializing(dataSpec)
            try {
                smbIo {
                    val openedClient = SMBClient(config).also { client = it }
                    val openedDisk = connectDisk(openedClient).also { disk = it }
                    val openedFile = openFile(openedDisk, path).also { file = it }
                    val size = openedFile.fileInformation.standardInformation.endOfFile
                    position = dataSpec.position
                    if (position > size) {
                        throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
                    }
                    val available = size - position
                    remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) available else minOf(available, dataSpec.length)
                }
            } catch (error: IOException) {
                try {
                    close()
                } catch (closeError: IOException) {
                    error.addSuppressed(closeError)
                }
                throw error
            }
            currentUri = dataSpec.uri
            transferStarted(dataSpec)
            return remaining
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            val count = smbIo { checkNotNull(file).read(buffer, position, offset, minOf(remaining, length.toLong()).toInt()) }
            if (count <= 0) return C.RESULT_END_OF_INPUT
            position += count
            remaining -= count
            bytesTransferred(count)
            return count
        }

        override fun getUri(): Uri? = currentUri

        override fun close() {
            try {
                smbIo { client.use { disk.use { file?.close() } } }
            } finally {
                client = null
                disk = null
                file = null
                if (currentUri != null) {
                    currentUri = null
                    transferEnded()
                }
            }
        }
    }

    companion object {
        private val smbHost = Regex("[A-Za-z0-9._-]{1,253}")
        private val readSharing = SMB2ShareAccess.ALL
        private val exactEntry = EnumSet.of(SMB2CreateOptions.FILE_OPEN_REPARSE_POINT)
        private val config by lazy {
            SmbConfig.builder()
                // SMBJ calls BC's lightweight API directly, without Android's system JCE provider.
                .withSecurityProvider(BCSecurityProvider())
                .withSigningRequired(true)
                .withDfsEnabled(false)
                .withTimeout(20, TimeUnit.SECONDS)
                .withSocketFactory(object : ProxySocketFactory() {
                    override fun createSocket(host: String, port: Int): Socket =
                        Socket(Proxy.NO_PROXY).also { socket ->
                            try {
                                socket.connect(InetSocketAddress(host, port), 10_000)
                            } catch (error: IOException) {
                                try {
                                    socket.close()
                                } catch (closeError: IOException) {
                                    error.addSuppressed(closeError)
                                }
                                throw error
                            }
                        }
                })
                .build()
        }

        private inline fun <T> smbIo(action: () -> T): T = try {
            action()
        } catch (error: SMBRuntimeException) {
            throw IOException("SMB request failed", error)
        }
    }
}

internal fun isSmbPathSegment(name: String): Boolean =
    name.isNotBlank() && name != "." && name != ".." && name.none { it in "\\/:*?\"<>|" || it.isISOControl() }
