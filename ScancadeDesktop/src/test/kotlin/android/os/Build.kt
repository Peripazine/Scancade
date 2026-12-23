package android.os

/**
 * Stand-in for Android's Build class, so the phone's own TransferClient.kt (copied unchanged into
 * these tests) compiles on the computer and can play the phone.
 */
object Build {
    const val MANUFACTURER = "Sample"
    const val MODEL = "Test Phone"
}
