@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.heapy.kinetica.terminal

import platform.Foundation.*
import kotlin.io.encoding.Base64
import kotlin.test.*
import kotlin.time.TimeSource

class MacOsTerminalVersionTest {
    @Test fun graphicsCapableShellAdvertisesAndDisplaysCodexPngPreviews() {
        val session = TerminalSession().apply {
            resize(columns, rows, TerminalCellSize(8, 16))
            setGraphicsStorageLimit(1024 * 1024)
            terminalVersion = "9.8.7"
        }
        val preview = terminalGraphicsPngFixtures().single { it.name == "png_c6_d8_i0_9x7" }
        val command = """
            printf '%s/%s/%s\n' "${'$'}TERM" "${'$'}TERM_PROGRAM" "${'$'}TERM_PROGRAM_VERSION"
            printf '\033_Ga=T,t=d,f=100,c=6,r=3,q=2,i=49408,m=1,C=1;${preview.png.take(64)}\033\\'
            printf '\033_Gm=0,q=2;${preview.png.drop(64)}\033\\'
        """.trimIndent()
        val viewport = TerminalViewport(session, {})
        try {
            val text = runShell(session, command)
            assertContains(text, "xterm-256color/Kinetica-KittyGraphics/9.8.7")
            val placement = viewport.graphicsFrame().single()
            assertEquals(TerminalGraphicsSize(6, 3), placement.geometry.grid)
            assertEquals(49408L, placement.image.id)
            assertContentEquals(Base64.decode(preview.rgba), placement.image.pixels.data)
        } finally { viewport.dispose() }
    }

    @Test fun explicitProgramOverrideWinsWithGraphicsEnabled() {
        val session = TerminalSession().apply { setGraphicsStorageLimit(1024) }
        val text = runShell(session, "echo \"\$TERM_PROGRAM\"", mapOf("TERM_PROGRAM" to "CustomHost"))
        assertContains(text, "CustomHost")
    }

    @Test fun realShellEnvironmentAndVersionReplyAgree() {
        val session = TerminalSession().apply { terminalVersion = "9.8.7" }
        val expected = "\u001bP>|Kinetica 9.8.7\u001b\\"
        val command = """
            stty -echo -icanon min 1 time 0
            printf '\033[>q'
            reply=${'$'}(dd bs=1 count=${expected.length} 2>/dev/null)
            expected=${'$'}(printf '\033P>|%s %s\033\\' "${'$'}TERM_PROGRAM" "${'$'}TERM_PROGRAM_VERSION")
            printf 'ENV=%s/%s\n' "${'$'}TERM_PROGRAM" "${'$'}TERM_PROGRAM_VERSION"
            if [ "${'$'}reply" = "${'$'}expected" ]; then printf 'VERSION_MATCH\n'; else exit 7; fi
        """.trimIndent()
        val text = runShell(session, command)
        assertContains(text, "ENV=Kinetica/9.8.7")
        assertContains(text, "VERSION_MATCH")
    }

    private fun runShell(session: TerminalSession, command: String, environment: Map<String, String> = emptyMap()): String {
        var exitCode: Int? = null
        val pty = MacOsPty(session, "/bin/sh", listOf("-c", command), environment, onExit = { exitCode = it })
        try {
            val start = TimeSource.Monotonic.markNow()
            while (exitCode == null && start.elapsedNow().inWholeSeconds < 10) {
                NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.01))
            }
            assertEquals(0, exitCode, "Shell probe must exit successfully")
            return (0 until session.rows).joinToString("\n") { session.screenLine(it).text() }
        } finally { pty.dispose() }
    }
}
