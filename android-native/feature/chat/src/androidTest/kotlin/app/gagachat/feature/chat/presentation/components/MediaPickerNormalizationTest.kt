package app.gagachat.feature.chat.presentation.components

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaPickerNormalizationTest {
    @Test fun removesDuplicateUrisWithoutChangingSelectionOrder() {
        val first = Uri.parse("content://media/photo/1")
        val second = Uri.parse("content://media/photo/2")
        val third = Uri.parse("content://media/photo/3")

        assertEquals(
            listOf(first, second, third),
            normalizePickedImageUris(listOf(first, second, first, third, second)),
        )
    }

    @Test fun limitsSelectionToTenUniquePhotos() {
        val selected = (1..12).map { Uri.parse("content://media/photo/$it") }

        assertEquals(10, normalizePickedImageUris(selected).size)
        assertEquals(selected.take(10), normalizePickedImageUris(selected))
    }

    @Test fun emptySelectionRemainsEmpty() {
        assertEquals(emptyList<Uri>(), normalizePickedImageUris(emptyList()))
    }
}
