package com.scancade.scanner

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File

/** The real FileProvider only understands paths with "/", so it can't run on a Windows computer. */
@Implements(FileProvider::class)
class PlainFileProvider {
    companion object {
        @JvmStatic
        @Implementation
        fun getUriForFile(context: Context, authority: String, file: File): Uri = Uri.fromFile(file)
    }
}
