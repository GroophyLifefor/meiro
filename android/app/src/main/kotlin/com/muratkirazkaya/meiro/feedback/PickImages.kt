package com.muratkirazkaya.meiro.feedback

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia

/** Android's photo picker for up to as many pictures as are asked for (no storage permission). The multiple picker refuses a limit of one. */
class PickImages : ActivityResultContract<Int, List<Uri>>() {
    private val images = PickVisualMediaRequest(PickVisualMedia.ImageOnly)

    override fun createIntent(context: Context, input: Int): Intent =
        if (input > 1) PickMultipleVisualMedia(input).createIntent(context, images) else PickVisualMedia().createIntent(context, images)

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> = PickMultipleVisualMedia(2).parseResult(resultCode, intent)
}
