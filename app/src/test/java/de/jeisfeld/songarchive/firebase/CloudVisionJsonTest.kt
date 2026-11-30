package de.jeisfeld.songarchive.firebase

import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test

class CloudVisionJsonTest {
    private val gson = Gson()

    @Test
    fun requestUsesCloudVisionFieldNames() {
        val request = CloudVisionRequest(listOf(AnnotateImageRequest(
            image = CloudVisionImage("fixture"),
            features = listOf(CloudVisionFeature("DOCUMENT_TEXT_DETECTION", maxResults = 1)),
            imageContext = CloudVisionImageContext(listOf("en"))
        )))

        val expected = JsonParser.parseString("""
            {"requests":[{"image":{"content":"fixture"},"features":[
                {"type":"DOCUMENT_TEXT_DETECTION","maxResults":1}
            ],"imageContext":{"languageHints":["en"]}}]}
        """.trimIndent())
        assertEquals(expected, gson.toJsonTree(request))
    }

    @Test
    fun responseReadsRecognizedText() {
        val response = gson.fromJson(
            """{"responses":[{"fullTextAnnotation":{"text":"Fixture transcription"}}]}""",
            CloudVisionResponse::class.java
        )

        assertEquals("Fixture transcription", response.responses.single().fullTextAnnotation?.text)
    }
}
