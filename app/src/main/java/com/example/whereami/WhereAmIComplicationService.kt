package com.example.whereami

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.*
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationRequest

class WhereAmIComplicationService : ComplicationDataSourceService() {

    private fun createTapAction(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        val icon = Icon.createWithResource(this, android.R.drawable.ic_menu_mylocation)
        val monoImage = MonochromaticImage.Builder(icon).build()
        val smallImage = SmallImage.Builder(icon, SmallImageType.ICON).build()

        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder("Where").build(),
                contentDescription = PlainComplicationText.Builder("Where Am I").build()
            ).setMonochromaticImage(monoImage).build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder("Where Am I").build(),
                contentDescription = PlainComplicationText.Builder("Where Am I").build()
            ).setMonochromaticImage(monoImage).build()

            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(
                monochromaticImage = monoImage,
                contentDescription = PlainComplicationText.Builder("Where Am I").build()
            ).build()

            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                smallImage = smallImage,
                contentDescription = PlainComplicationText.Builder("Where Am I").build()
            ).build()

            else -> null
        }
    }

    override fun onComplicationRequest(
        request: ComplicationRequest,
        listener: ComplicationRequestListener
    ) {
        val tapAction = createTapAction()
        val icon = Icon.createWithResource(this, android.R.drawable.ic_menu_mylocation)
        val monoImage = MonochromaticImage.Builder(icon).build()
        val smallImage = SmallImage.Builder(icon, SmallImageType.ICON).build()

        val data: ComplicationData? = when (request.complicationType) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder("Where").build(),
                contentDescription = PlainComplicationText.Builder("Where Am I").build()
            ).setMonochromaticImage(monoImage).setTapAction(tapAction).build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder("Where Am I").build(),
                contentDescription = PlainComplicationText.Builder("Where Am I").build()
            ).setMonochromaticImage(monoImage).setTapAction(tapAction).build()

            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(
                monochromaticImage = monoImage,
                contentDescription = PlainComplicationText.Builder("Where Am I").build()
            ).setTapAction(tapAction).build()

            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                smallImage = smallImage,
                contentDescription = PlainComplicationText.Builder("Where Am I").build()
            ).setTapAction(tapAction).build()

            else -> null
        }

        listener.onComplicationData(data)
    }
}
