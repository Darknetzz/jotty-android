package com.jotty.android.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jotty.android.R
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApiErrorHelperUserMessageTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun httpError(
        code: Int,
        json: String,
    ) = HttpException(Response.error<Any>(code, json.toResponseBody("application/json".toMediaTypeOrNull())))

    @Test
    fun unauthorized_namesTheApiKey_notTheServerBody() {
        val message = ApiErrorHelper.userMessage(context, httpError(401, """{"error":"Unauthorized"}"""))

        assertEquals(context.getString(R.string.error_invalid_api_key), message)
    }

    @Test
    fun otherHttpErrors_keepTheServerMessage() {
        val message = ApiErrorHelper.userMessage(context, httpError(400, """{"error":"Title is required"}"""))

        assertEquals("Title is required", message)
    }
}
