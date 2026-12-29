package org.ftckb.intellij

import java.io.IOException
import java.io.InputStream
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.security.MessageDigest
import java.util.HexFormat

/** A changed bundle always gets a different cache directory, even with the same file names. */
object KnowledgeResources {
    fun extractOrDefault():Path {
        val home=Path.of(System.getProperty("user.home")).toRealPath()
        val cache=home.resolve(".ftckb/cache/android-studio")
        return extract(cache) { KnowledgeResources::class.java.getResourceAsStream("/$it") }
    }

    internal fun extract(cache:Path,resource:(String)->InputStream?):Path {
        val entries=resource("knowledge-file-list.txt")?.bufferedReader()?.use { it.readLines() }
            ?: error("缺少插件内置知识清单")
        require(entries.any { it.endsWith(".yaml") || it.endsWith(".yml") }) { "插件内置知识清单未包含规则" }
        require(entries.distinct().size==entries.size) { "插件内置知识清单含重复路径" }
        val digest=MessageDigest.getInstance("SHA-256")
        val files=entries.sorted().associateWith { entry ->
            require(entry.isNotBlank() && '\\' !in entry && ':' !in entry &&
                entry.split('/').none { it.isBlank() || it==".." || it=="." }) { "插件内置知识路径无效" }
            val bytes=resource(entry)?.use { it.readBytes() } ?: error("插件缺少内置知识文件 $entry")
            digest.update(entry.toByteArray())
            digest.update(0)
            digest.update(MessageDigest.getInstance("SHA-256").digest(bytes))
            bytes
        }
        val key=HexFormat.of().formatHex(digest.digest())
        Files.createDirectories(cache)
        // A damaged, incomplete or locally edited cache is never used or overwritten.
        // Only a fully populated directory can be shared between IDEs.
        var index=0
        while (true) {
            val target=cache.resolve(if (index==0) key else "$key-$index")
            if (Files.exists(target,NOFOLLOW_LINKS)) {
                if (matches(target,files)) return target.toRealPath()
                index++
                continue
            }
            val staging=Files.createTempDirectory(cache,".extract-")
            try {
                for ((name,bytes) in files) {
                    val path=staging.resolve(name)
                    Files.createDirectories(path.parent)
                    Files.write(path,bytes,CREATE_NEW)
                }
                try {
                    Files.move(staging,target)
                } catch (race:FileSystemException) {
                    // On macOS a concurrent directory rename can return ENOTEMPTY
                    // instead of EEXIST. Accept only an exact copy of this bundle.
                    if (!matches(target,files)) throw race
                }
                return target.toRealPath()
            } finally {
                if (Files.exists(staging,NOFOLLOW_LINKS)) Files.walk(staging).use { paths ->
                    paths.sorted(Comparator.reverseOrder()).forEach(Files::delete)
                }
            }
        }
    }

    private fun matches(directory:Path,files:Map<String,ByteArray>):Boolean {
        if (!Files.isDirectory(directory,NOFOLLOW_LINKS)) return false
        return try {
            var count=0
            Files.walk(directory).use { paths ->
                paths.allMatch { path ->
                    if (Files.isDirectory(path,NOFOLLOW_LINKS)) return@allMatch true
                    if (!Files.isRegularFile(path,NOFOLLOW_LINKS)) return@allMatch false
                    val key=directory.relativize(path).toString().replace('\\','/')
                    val bytes=files[key] ?: return@allMatch false
                    count++
                    Files.size(path)==bytes.size.toLong() && Files.readAllBytes(path).contentEquals(bytes)
                }
            } && count==files.size
        } catch (failure:IOException) {
            throw IOException("无法核对插件内置知识缓存",failure)
        }
    }
}
