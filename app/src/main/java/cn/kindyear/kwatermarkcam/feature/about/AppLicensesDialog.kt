package cn.kindyear.kwatermarkcam.feature.about

import android.util.Log
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalResources
import cn.kindyear.kwatermarkcam.R
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Local license text remains readable without a browser or network. */
@Composable
fun LicenseText() {

    val resources = LocalResources.current

    val body by
        produceState("", resources) {
            value =
                withContext(Dispatchers.IO) {
                    try {
                        val gpl =
                            resources.openRawResource(R.raw.gpl_3).bufferedReader().use {
                                it.readText()
                            }
                        val exception =
                            resources
                                .openRawResource(R.raw.license_exception)
                                .bufferedReader()
                                .use { it.readText() }
                        val icons =
                            resources.openRawResource(R.raw.lucide_license).bufferedReader().use {
                                it.readText()
                            }
                        "$gpl\n\n$exception\n\n$icons"
                    } catch (e: IOException) {
                        Log.e("AppLicensesDialog", "Unable to read packaged license", e)
                        resources.getString(R.string.license_read_failed)
                    }
                }
        }
    Text(body, style = MaterialTheme.typography.bodySmall)
}
