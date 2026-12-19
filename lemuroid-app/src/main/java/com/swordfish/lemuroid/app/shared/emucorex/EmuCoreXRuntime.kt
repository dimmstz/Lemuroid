package com.swordfish.lemuroid.app.shared.emucorex

import android.content.Context
import android.os.Build
import android.system.Os
import android.system.OsConstants
import android.util.Base64
import android.util.Log
import com.sbro.emucorex.core.NativeApp
import java.io.File
import java.io.FileOutputStream
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Process-local bootstrap for the separately hosted EmuCoreX backend.
 * The runtime is deliberately not wired into the Libretro loader.
 */
object EmuCoreXRuntime {
    private const val TAG = "EmuCoreXRuntime"
    private const val DATA_DIRECTORY = "emucorex"
    private const val RESOURCE_ASSET_ROOT = "resources"
    private const val UPSTREAM_REVISION = "8baf362906ffb2df2e3a336b71a78ba449dc5c2f"

    @Volatile
    private var initialized = false

    fun isPackaged(context: Context): Boolean {
        val libraryDir = File(context.applicationInfo.nativeLibraryDir)
        return libraryDir.resolve("liblibrashader_capi.so").isFile &&
            libraryDir.resolve("libc++_shared.so").isFile &&
            libraryDir.resolve(selectedCoreLibrary()).isFile &&
            context.assets.list(RESOURCE_ASSET_ROOT).orEmpty().isNotEmpty()
    }

    @Synchronized
    fun initialize(
        context: Context,
        systemDirectory: File? = null,
    ) {
        if (initialized) return
        verifyJniBridgeClasses(context)
        loadLibraries()
        val appContext = context.applicationContext
        val dataRoot = File(appContext.filesDir, DATA_DIRECTORY)
        ensureDataDirectories(dataRoot)
        val assetVersion = File(dataRoot, ".emucorex-assets-version")
        if (!assetVersion.isFile || assetVersion.readText() != UPSTREAM_REVISION) {
            copyAssetTree(appContext, RESOURCE_ASSET_ROOT, File(dataRoot, RESOURCE_ASSET_ROOT))
            assetVersion.writeText(UPSTREAM_REVISION)
        }
        systemDirectory?.let { copyBiosFiles(File(it, "pcsx2/bios"), File(dataRoot, "bios")) }
        val caBundle = File(dataRoot, "cacert.pem")
        writeSystemCaBundle(caBundle)
        NativeApp.setNativeCrashLogFilePath(File(dataRoot, "emucorex-crash.log").absolutePath)
        if (caBundle.isFile && caBundle.length() > 0L) {
            NativeApp.setSystemCaBundlePath(caBundle.absolutePath)
        }
        NativeApp.initialize(dataRoot.absolutePath, Build.VERSION.SDK_INT)
        initialized = true
    }

    /**
     * JNI_OnLoad resolves these exact app classes by fully-qualified name.
     * Verify they are visible before loading libemucore, otherwise CheckJNI
     * can abort the process while native registration is in progress.
     */
    private fun verifyJniBridgeClasses(context: Context) {
        val required = listOf(
            "com.sbro.emucorex.core.utils.SDLControllerManager",
            "com.sbro.emucorex.core.hid.HIDDeviceManager",
        )
        required.forEach { className ->
            try {
                Class.forName(className, false, context.classLoader)
                Log.i(TAG, "JNI bridge available: $className")
            } catch (error: ClassNotFoundException) {
                throw IllegalStateException("JNI bridge class missing from APK: $className", error)
            } catch (error: LinkageError) {
                throw IllegalStateException("JNI bridge class cannot be linked: $className", error)
            }
        }
    }

    /**
     * Load the existing per-game PCSX2 save state only after runVMThread
     * has completed and the native VM reports itself valid.
     */
    fun tryLoadAutoSave(gamePath: String): Boolean {
        if (!NativeApp.hasValidVm()) {
            Log.w(TAG, "Auto-load skipped: native VM is not ready")
            return false
        }

        val serial = NativeApp.getGameSerial().orEmpty()
        val path = NativeApp.getSaveStatePathForFile(gamePath, 0)
        val saveFile = path?.let(::File)
        val exists = saveFile?.isFile == true
        val size = if (exists) saveFile!!.length() else 0L
        Log.i(
            TAG,
            "Auto-load slot=0 serial=$serial path=$path exists=$exists size=$size",
        )

        if (!exists || size <= 0L) {
            Log.i(TAG, "Auto-load skipped: no valid slot-0 save state")
            return false
        }

        val loaded = NativeApp.loadStateFromSlot(0)
        Log.i(TAG, "Auto-load result=$loaded slot=0 serial=$serial")
        return loaded
    }

    fun pageSizeBytes(): Long =
        runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(4096L)

    private fun selectedCoreLibrary(): String =
        if (pageSizeBytes() >= 16L * 1024L) "libemucore_16k.so" else "libemucore_4k.so"

    private fun loadLibraries() {
        // Load dependencies before the core to make DT_NEEDED resolution deterministic.
        System.loadLibrary("c++_shared")
        System.loadLibrary("librashader_capi")
        System.loadLibrary(if (pageSizeBytes() >= 16L * 1024L) "emucore_16k" else "emucore_4k")
    }

    private fun ensureDataDirectories(root: File) {
        listOf("cache", "cache/achievement_images", "resources", "inis", "sstates", "memcards", "bios").forEach { child ->
            val directory = File(root, child)
            check(directory.isDirectory || directory.mkdirs()) {
                "Unable to create EmuCoreX data directory: ${directory.absolutePath}"
            }
        }
    }

    private fun copyBiosFiles(source: File, destination: File) {
        if (!source.isDirectory) return
        source.walkTopDown()
            .filter { it.isFile }
            .forEach { sourceFile ->
                val relativePath = sourceFile.relativeTo(source).path
                val targetFile = File(destination, relativePath)
                if (!targetFile.isFile || targetFile.length() != sourceFile.length()) {
                    targetFile.parentFile?.mkdirs()
                    sourceFile.inputStream().use { input ->
                        targetFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
    }

    private fun copyAssetTree(context: Context, assetPath: String, target: File) {
        val children = context.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            }
            return
        }
        if (!target.exists()) check(target.mkdirs()) { "Unable to create ${target.absolutePath}" }
        children.forEach { child ->
            copyAssetTree(context, "$assetPath/$child", File(target, child))
        }
    }

    private fun writeSystemCaBundle(target: File) {
        runCatching {
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            factory.init(null as java.security.KeyStore?)
            val trustManager = factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
                ?: return
            val pem = trustManager.acceptedIssuers
                .distinctBy { certificateFingerprint(it) }
                .joinToString("\n") { it.toPemBlock() }
            if (pem.isNotBlank() && (!target.isFile || target.readText() != pem)) {
                target.writeText(pem)
            }
        }
    }

    private fun certificateFingerprint(certificate: X509Certificate): String =
        runCatching { certificate.encoded.joinToString("") { "%02x".format(it) } }
            .getOrDefault(certificate.subjectX500Principal.name)

    private fun X509Certificate.toPemBlock(): String {
        val encoded = Base64.encodeToString(this.encoded, Base64.NO_WRAP)
        return buildString {
            appendLine("-----BEGIN CERTIFICATE-----")
            encoded.chunked(64).forEach(::appendLine)
            append("-----END CERTIFICATE-----")
        }
    }
}
