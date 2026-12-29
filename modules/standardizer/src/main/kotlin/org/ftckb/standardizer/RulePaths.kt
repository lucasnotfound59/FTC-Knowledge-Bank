package org.ftckb.standardizer

import java.nio.file.FileSystems
import java.nio.file.Path
import java.nio.file.PathMatcher

/** One cache per evaluation, shared by hard checks and review triggers. */
internal class RulePaths {
    private val compiled=mutableMapOf<String,PathMatcher>()

    fun matches(glob:String,path:String):Boolean {
        val matcher=compiled.getOrPut(glob) {
            FileSystems.getDefault().getPathMatcher("glob:"+optionalDirectories(glob))
        }
        return matcher.matches(Path.of(path))
    }

    // Java's globstar spans separators but still requires the slash after it. Express
    // standalone directory globstars as optional using Java's own brace alternatives.
    // Do not nest braces, rewrite escapes or change the meaning of embedded stars.
    private fun optionalDirectories(glob:String):String {
        if ("**/" !in glob) return glob
        return buildString {
            var group=false
            var characterClass=false
            var index=0
            while (index<glob.length) {
                if (!group && !characterClass && (index==0 || glob[index-1]=='/') && glob.startsWith("**/",index)) {
                    append("{**/,}")
                    do { index+=3 } while (glob.startsWith("**/",index))
                    continue
                }
                val c=glob[index++]
                append(c)
                when (c) {
                    '\\' -> if (index<glob.length) append(glob[index++])
                    '[' -> characterClass=true
                    ']' -> characterClass=false
                    '{' -> if (!characterClass) group=true
                    '}' -> if (!characterClass) group=false
                }
            }
        }
    }
}
