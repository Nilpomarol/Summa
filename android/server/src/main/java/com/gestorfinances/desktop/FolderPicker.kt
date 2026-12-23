package com.gestorfinances.desktop

import java.io.File
import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.windows.User32
import org.lwjgl.util.nfd.NFDPickFolderArgs
import org.lwjgl.util.nfd.NativeFileDialog.*

/**
 * Windows' own window to pick a folder, opened at [current]; null when it is closed without one. It
 * belongs to the window it was asked from, which has the focus: so it opens over it, and that one waits.
 */
fun pickFolder(current: File?): File? = MemoryStack.stackPush().use { stack ->
    check(NFD_Init() == NFD_OKAY) { "The folder window could not start: ${NFD_GetError()}" }
    try {
        val path = stack.mallocPointer(1)
        val asked = NFDPickFolderArgs.calloc(stack)
        current?.takeIf { it.isDirectory }?.let { asked.defaultPath(stack.UTF8(it.path)) }
        val owner = JNI.callP(User32.getLibrary().getFunctionAddress("GetForegroundWindow"))
        if (owner != 0L) asked.parentWindow { it.set(NFD_WINDOW_HANDLE_TYPE_WINDOWS.toLong(), owner) }
        when (NFD_PickFolder_With(path, asked)) {
            NFD_OKAY -> File(path.getStringUTF8(0)).also { NFD_FreePath(path[0]) }
            NFD_CANCEL -> null
            else -> error("The folder window failed: ${NFD_GetError()}")
        }
    } finally {
        NFD_Quit()
    }
}
